package com.geofiber.geofiber_backend.tenant;

import com.geofiber.geofiber_backend.enums.user.UserRoleEnum;
import com.geofiber.geofiber_backend.support.IntegrationTest;
import com.geofiber.geofiber_backend.support.NetworkFixtures;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;

/** Um provedor não enxerga nem altera nada da rede de outro: item de outro provedor responde 404. */
class TenantIsolationIT extends IntegrationTest {
    private static final String API = "/api/v1";

    /** Provedor B e um usuário administrador dele; a rede de A é montada por {@code fx}. */
    private UUID tenantB;
    private String tokenB;
    private NetworkFixtures fxB;

    @BeforeEach
    void otherTenant() {
        tenantB = newTenant("Provedor B");
        UUID adminB = newUser("admin-b@teste.com", tenantB, UserRoleEnum.ADMIN);
        tokenB = tokenFor(adminB, tenantB, UserRoleEnum.ADMIN);
        fxB = new NetworkFixtures(mvc, tokenB);
    }

    @Test
    void listsDoNotShowOtherTenant() {
        fx.olt();
        fx.box("CTO", 8, null);
        fx.cable(12);
        customer(fx, "C-A");

        assertEquals("[]", fxB.getJson(API + "/olts", 200));
        assertEquals("[]", fxB.getJson(API + "/boxes", 200));
        assertEquals("[]", fxB.getJson(API + "/cables", 200));
        assertEquals("[]", fxB.getJson(API + "/customers", 200));
    }

    @Test
    void getByIdOfOtherTenantIs404() {
        UUID olt = fx.olt();
        UUID box = fx.box("CTO", 8, null);
        UUID cable = fx.cable(12);
        UUID customer = NetworkFixtures.id(customer(fx, "C-A"));

        fxB.getJson(API + "/olts/" + olt, 404);
        fxB.getJson(API + "/boxes/" + box, 404);
        fxB.getJson(API + "/cables/" + cable, 404);
        fxB.getJson(API + "/customers/" + customer, 404);
    }

    @Test
    void createdRowsGetTenantFromToken() {
        UUID olt = fxB.olt();

        assertEquals(tenantB, jdbc.queryForObject("SELECT tenant_id FROM network_olt WHERE id = ?", UUID.class, olt));
    }

    @Test
    void sameContractCodeAllowedInDifferentTenants() {
        customer(fx, "CT-1");
        customer(fxB, "CT-1");

        fx.postJson(API + "/customers", customerBody("CT-1"), 409);
    }

    /** Rede completa do provedor A: OLT com porta, CEO com fusão, CTO com splitter, porta e cliente. */
    private record NetworkA(UUID olt, UUID oltPort, UUID ceo, UUID tray, UUID cable, UUID tube, UUID fiber1,
                            UUID fiber2, UUID splice, UUID connection, UUID cto, UUID splitter, UUID splitterPort,
                            UUID servicePort, UUID customer) {
    }

    private NetworkA networkA() {
        UUID olt = fx.olt();
        UUID ceo = fx.box("CEO", null, 2);
        UUID tray = fx.tray(ceo, 1, 12);
        UUID cable = fx.cable(12);
        fx.putJson(API + "/cables/" + cable + "/attachments", """
            [{"role":"START","oltId":"%s"},{"role":"END","boxId":"%s"}]""".formatted(olt, ceo), 200);
        UUID tube = fx.tube(cable, 1, 12);
        UUID fiber1 = fx.fiber(tube, 1, 1);
        UUID fiber2 = fx.fiber(tube, 2, 2);
        UUID fiber3 = fx.fiber(tube, 3, 3);
        UUID oltPort = NetworkFixtures.id(fx.postJson(API + "/olts/" + olt + "/ports",
            "{\"slotNumber\":1,\"portNumber\":1,\"fiberId\":\"" + fiber3 + "\"}", 201));
        UUID splice = NetworkFixtures.id(fx.postJson(API + "/boxes/" + ceo + "/splices",
            "{\"trayNumber\":1,\"inputFiberId\":\"%s\",\"outputFiberId\":\"%s\"}".formatted(fiber1, fiber2), 201));
        UUID connection = jdbc.queryForObject("SELECT connection_id FROM splice WHERE id = ?", UUID.class, splice);
        UUID cto = fx.box("CTO", 8, null);
        UUID splitter = NetworkFixtures.id(fx.postJson(API + "/boxes/" + cto + "/splitters",
            "{\"ratio\":\"RATIO_1_2\",\"balanced\":true}", 201));
        UUID splitterPort = jdbc.queryForObject(
            "SELECT id FROM splitter_port WHERE splitter_id = ? AND port_direction = 'OUTPUT' ORDER BY port_number LIMIT 1",
            UUID.class, splitter);
        UUID servicePort = jdbc.queryForObject(
            "SELECT id FROM service_port WHERE box_id = ? ORDER BY port_number LIMIT 1", UUID.class, cto);
        UUID customer = NetworkFixtures.id(fx.postJson(API + "/customers", """
            {"name":"Cliente A","contractCode":"C-A","location":{"longitude":-46.62,"latitude":-23.54},
             "servicePortId":"%s"}""".formatted(servicePort), 201));
        return new NetworkA(olt, oltPort, ceo, tray, cable, tube, fiber1, fiber2, splice, connection, cto, splitter,
            splitterPort, servicePort, customer);
    }

    @Test
    void everyGetOfOtherTenantIs404OrEmpty() throws Exception {
        NetworkA a = networkA();
        List<String> leaks = new ArrayList<>();
        for (String url : readUrls(a)) {
            MvcResult result = mvc.perform(get(API + url).header("Authorization", "Bearer " + tokenB)).andReturn();
            int status = result.getResponse().getStatus();
            String body = result.getResponse().getContentAsString();
            if (!(status == 404 || (status == 200 && body.equals("[]")))) {
                leaks.add(url + " -> " + status + " " + body.substring(0, Math.min(120, body.length())));
            }
        }
        assertEquals(List.of(), leaks);
    }

    /** Controle: as mesmas URLs funcionam para o dono (senão o 404 acima poderia ser rota inexistente). */
    @Test
    void sameReadUrlsWorkForOwnerTenant() throws Exception {
        NetworkA a = networkA();
        List<String> broken = new ArrayList<>();
        for (String url : readUrls(a)) {
            int status = mvc.perform(get(API + url).header("Authorization", "Bearer " + token)).andReturn()
                .getResponse().getStatus();
            if (status != 200) {
                broken.add(url + " -> " + status);
            }
        }
        assertEquals(List.of(), broken);
    }

    private static List<String> readUrls(NetworkA a) {
        return List.of(
            "/olts/" + a.olt(), "/olts/" + a.olt() + "/ports", "/olts/" + a.olt() + "/cables",
            "/boxes/" + a.ceo(), "/boxes/" + a.ceo() + "/overview", "/boxes/" + a.ceo() + "/trays",
            "/boxes/" + a.ceo() + "/splices", "/boxes/" + a.ceo() + "/connections", "/boxes/" + a.ceo() + "/cables",
            "/boxes/" + a.cto() + "/splitters", "/boxes/" + a.cto() + "/service-ports",
            "/cables/" + a.cable(), "/cables/" + a.cable() + "/attachments", "/cables/" + a.cable() + "/tubes",
            "/cables/" + a.cable() + "/fibers", "/tubes/" + a.tube() + "/fibers",
            "/customers/" + a.customer(), "/customers/" + a.customer() + "/history",
            "/trace/FIBER/" + a.fiber1() + "?direction=UPSTREAM", "/trace/BOX/" + a.ceo() + "?direction=DOWNSTREAM",
            "/trace/SPLITTER/" + a.splitter() + "?direction=DOWNSTREAM", "/trace/SPLICE/" + a.splice() + "?direction=UPSTREAM",
            "/trace/SPLITTER_PORT/" + a.splitterPort() + "?direction=UPSTREAM",
            "/impact/cables/" + a.cable(), "/impact/boxes/" + a.ceo(), "/impact/olts/" + a.olt());
    }

    @Test
    void everyWriteOfOtherTenantIs404() throws Exception {
        NetworkA a = networkA();
        String box = "{\"name\":\"CTO-B\",\"type\":\"CTO\",\"location\":{\"longitude\":-46.6,\"latitude\":-23.5}}";
        List<String> problems = new ArrayList<>();
        expect404(problems, HttpMethod.PUT, "/boxes/" + a.cto(), box);
        expect404(problems, HttpMethod.DELETE, "/boxes/" + a.cto(), null);
        expect404(problems, HttpMethod.DELETE, "/olts/" + a.olt(), null);
        expect404(problems, HttpMethod.DELETE, "/cables/" + a.cable(), null);
        expect404(problems, HttpMethod.PUT, "/cables/" + a.cable() + "/attachments", "[]");
        expect404(problems, HttpMethod.DELETE, "/boxes/" + a.ceo() + "/splices/" + a.splice(), null);
        expect404(problems, HttpMethod.DELETE, "/boxes/" + a.ceo() + "/trays/" + a.tray(), null);
        expect404(problems, HttpMethod.DELETE, "/olts/" + a.olt() + "/ports/" + a.oltPort(), null);
        expect404(problems, HttpMethod.PUT, "/tubes/" + a.tube() + "/fibers/" + a.fiber1() + "/status", "{\"status\":\"BROKEN\"}");
        expect404(problems, HttpMethod.DELETE, "/boxes/" + a.cto() + "/splitters/" + a.splitter(), null);
        expect404(problems, HttpMethod.DELETE, "/customers/" + a.customer(), null);
        assertEquals(List.of(), problems);

        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM network_box WHERE id = ?", Integer.class, a.cto()));
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM splice WHERE id = ?", Integer.class, a.splice()));
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM customer WHERE id = ?", Integer.class, a.customer()));
        assertNotEquals("BROKEN", jdbc.queryForObject("SELECT status FROM fiber WHERE id = ?", String.class, a.fiber1()));
    }

    @Test
    void linkingToOtherTenantIdIs404() throws Exception {
        NetworkA a = networkA();
        UUID boxB = fxB.box("CEO", null, 2);
        fxB.tray(boxB, 1, 12);
        UUID ctoB = fxB.box("CTO", 8, null);
        UUID cableB = fxB.cable(12);
        UUID oltB = fxB.olt();
        List<String> problems = new ArrayList<>();
        expect404(problems, HttpMethod.PUT, "/cables/" + cableB + "/attachments",
            "[{\"role\":\"START\",\"boxId\":\"" + a.ceo() + "\"},{\"role\":\"END\",\"boxId\":\"" + boxB + "\"}]");
        expect404(problems, HttpMethod.POST, "/boxes/" + boxB + "/splices",
            "{\"trayNumber\":1,\"inputFiberId\":\"" + a.fiber1() + "\",\"outputFiberId\":\"" + a.fiber2() + "\"}");
        expect404(problems, HttpMethod.POST, "/customers", """
            {"name":"Cliente B","contractCode":"C-B","location":{"longitude":-46.62,"latitude":-23.54},
             "servicePortId":"%s"}""".formatted(a.servicePort()));
        expect404(problems, HttpMethod.POST, "/olts/" + oltB + "/ports",
            "{\"slotNumber\":1,\"portNumber\":1,\"fiberId\":\"" + a.fiber1() + "\"}");
        expect404(problems, HttpMethod.POST, "/boxes/" + ctoB + "/service-ports",
            "{\"portNumber\":1,\"splitterPortId\":\"" + a.splitterPort() + "\"}");
        assertEquals(List.of(), problems);

        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM customer WHERE tenant_id = ?", Integer.class, tenantB));
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM splice", Integer.class));
    }

    @Test
    void importCannotMoveOtherTenantElement() {
        NetworkA a = networkA();
        Double before = jdbc.queryForObject("SELECT ST_X(geom) FROM network_box WHERE id = ?", Double.class, a.ceo());

        fxB.postJson(API + "/imports/network", """
            {"usageStatus":"PLANNED","elements":[
              {"ref":"p-1","action":"MOVE","kind":"BOX","id":"%s","location":{"longitude":-51.0,"latitude":-10.0}}]}
            """.formatted(a.ceo()), 404);

        assertEquals(before, jdbc.queryForObject("SELECT ST_X(geom) FROM network_box WHERE id = ?", Double.class, a.ceo()));
    }

    private void expect404(List<String> problems, HttpMethod method, String url, String body) throws Exception {
        var builder = request(method, API + url).header("Authorization", "Bearer " + tokenB);
        if (body != null) {
            builder.contentType(MediaType.APPLICATION_JSON).content(body);
        }
        MvcResult result = mvc.perform(builder).andReturn();
        if (result.getResponse().getStatus() != 404) {
            problems.add(method + " " + url + " -> " + result.getResponse().getStatus() + " "
                + result.getResponse().getContentAsString());
        }
    }

    private static String customer(NetworkFixtures fixtures, String code) {
        return fixtures.postJson(API + "/customers", customerBody(code), 201);
    }

    private static String customerBody(String code) {
        return """
            {"name":"Cliente","contractCode":"%s","location":{"longitude":-46.62,"latitude":-23.54},"servicePortId":null}
            """.formatted(code);
    }
}
