package com.geofiber.geofiber_backend.olt;

import com.geofiber.geofiber_backend.enums.user.UserRoleEnum;
import com.geofiber.geofiber_backend.support.IntegrationTest;
import com.geofiber.geofiber_backend.support.NetworkFixtures;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/** Módulo da porta PON: catálogo por provedor e o módulo de cada porta (RN-49). */
class PonModuleIT extends IntegrationTest {
    private static final String API = "/api/v1";
    private static final String MODULES = API + "/pon-modules";

    @Test
    void theCatalogStartsWithTheGenericClassesOnce() {
        String json = fx.getJson(MODULES, 200);

        assertEquals(List.of("GPON B+", "GPON C+", "GPON C++", "XGS-PON N1", "XGS-PON N2", "XGS-PON E1"),
            JsonPath.read(json, "$[*].name"));
        assertEquals(3.0, ((Number) JsonPath.<List<Object>>read(json, "$[?(@.name=='GPON C+')].txPowerDbm").get(0)).doubleValue());
        assertEquals(-30.0, ((Number) JsonPath.<List<Object>>read(json, "$[?(@.name=='GPON C+')].onuSensitivityDbm").get(0)).doubleValue());
        assertEquals("C_PLUS", JsonPath.<List<String>>read(json, "$[?(@.name=='GPON C+')].budgetClass").get(0));
        assertEquals(0, JsonPath.<List<Integer>>read(json, "$[?(@.name=='GPON C+')].portCount").get(0));

        UUID bPlus = moduleId(json, "GPON B+");
        fx.delete(MODULES + "/" + bPlus, 204);
        assertEquals(5, JsonPath.<List<Object>>read(fx.getJson(MODULES, 200), "$").size());
    }

    @Test
    void eachProviderHasItsOwnCatalog() {
        UUID other = newTenant("Outro provedor");
        UUID otherAdmin = newUser("admin@outro.com", other, UserRoleEnum.ADMIN);
        NetworkFixtures otherFx = fixturesFor(otherAdmin, other);
        otherFx.postJson(MODULES, module("Huawei C++ 7 dBm", "GPON", "C_PLUS_PLUS", 7, -30), 201);

        assertEquals(7, JsonPath.<List<Object>>read(otherFx.getJson(MODULES, 200), "$").size());
        assertEquals(6, JsonPath.<List<Object>>read(fx.getJson(MODULES, 200), "$").size());
    }

    @Test
    void adminCreatesEditsAndDeletesModels() {
        String created = fx.postJson(MODULES, module("Huawei C+ 4 dBm", "GPON", "C_PLUS", 4, -30), 201);
        UUID id = NetworkFixtures.id(created);

        String updated = fx.putJson(MODULES + "/" + id, module("Huawei C+ 4,5 dBm", "GPON", "C_PLUS", 4.5, -30), 200);
        assertEquals("Huawei C+ 4,5 dBm", JsonPath.read(updated, "$.name"));
        assertEquals(4.5, ((Number) JsonPath.read(updated, "$.txPowerDbm")).doubleValue());

        fx.delete(MODULES + "/" + id, 204);
    }

    @Test
    void refusals() {
        fx.getJson(MODULES, 200);
        assertEquals("A PON module with this name already exists",
            detail(fx.postJson(MODULES, module("GPON C+", "GPON", "C_PLUS", 3, -30), 409)));
        assertEquals("The class does not belong to the technology",
            detail(fx.postJson(MODULES, module("Errado", "XGS_PON", "C_PLUS", 3, -30), 400)));
        fx.postJson(MODULES, module("Potência alta", "GPON", "C_PLUS", 20, -30), 400);
        fx.postJson(MODULES, module("Sensibilidade boa demais", "GPON", "C_PLUS", 3, -5), 400);
    }

    @Test
    void onlyTheAdminWritesTheCatalog() {
        UUID viewer = newUser("leitor@teste.com", tenantId, UserRoleEnum.VIEWER);
        UUID member = newUser("tecnico@teste.com", tenantId, UserRoleEnum.MEMBER);
        new NetworkFixtures(mvc, tokenFor(viewer, tenantId, UserRoleEnum.VIEWER)).getJson(MODULES, 200);
        new NetworkFixtures(mvc, tokenFor(member, tenantId, UserRoleEnum.MEMBER))
            .postJson(MODULES, module("Do técnico", "GPON", "C_PLUS", 3, -30), 403);
    }

    @Test
    void portGetsAModuleOneByOneOrAllAtOnce() {
        UUID olt = fx.olt();
        UUID p1 = fx.oltPort(olt, 1, 1);
        UUID p2 = fx.oltPort(olt, 1, 2);
        UUID p3 = fx.oltPort(olt, 2, 1);
        String catalog = fx.getJson(MODULES, 200);
        UUID cPlus = moduleId(catalog, "GPON C+");
        UUID cPlusPlus = moduleId(catalog, "GPON C++");

        String port = fx.putJson(portModule(olt, p1), "{\"ponModuleId\":\"" + cPlus + "\"}", 200);
        assertEquals(cPlus.toString(), JsonPath.read(port, "$.ponModuleId"));
        assertEquals("GPON C+", JsonPath.read(port, "$.ponModuleName"));

        String slot = fx.putJson(API + "/olts/" + olt + "/ports/module",
            "{\"ponModuleId\":\"" + cPlusPlus + "\",\"slotNumber\":1}", 200);
        assertEquals(List.of(p1.toString(), p2.toString()), JsonPath.read(slot, "$[*].id"));
        assertEquals(cPlusPlus.toString(), portField(olt, p1, "ponModuleId"));
        assertNull(portField(olt, p3, "ponModuleId"));

        fx.putJson(API + "/olts/" + olt + "/ports/module", "{\"ponModuleId\":\"" + cPlus + "\"}", 200);
        assertEquals(cPlus.toString(), portField(olt, p3, "ponModuleId"));
        assertEquals(3, JsonPath.<List<Integer>>read(fx.getJson(MODULES, 200), "$[?(@.name=='GPON C+')].portCount").get(0));

        fx.putJson(portModule(olt, p3), "{\"ponModuleId\":null}", 200);
        assertNull(portField(olt, p3, "ponModuleId"));
    }

    @Test
    void linkingAFiberKeepsTheModule() {
        UUID olt = fx.olt();
        UUID p1 = fx.oltPort(olt, 1, 1);
        UUID cPlus = moduleId(fx.getJson(MODULES, 200), "GPON C+");
        fx.putJson(portModule(olt, p1), "{\"ponModuleId\":\"" + cPlus + "\"}", 200);

        fx.putJson(API + "/olts/" + olt + "/ports/" + p1, "{\"slotNumber\":1,\"portNumber\":1,\"status\":\"RESERVED\"}", 200);

        assertEquals(cPlus.toString(), portField(olt, p1, "ponModuleId"));
    }

    @Test
    void aModuleInUseIsNotDeletedAndOtherProvidersModulesAreNotFound() {
        UUID olt = fx.olt();
        UUID p1 = fx.oltPort(olt, 1, 1);
        UUID cPlus = moduleId(fx.getJson(MODULES, 200), "GPON C+");
        fx.putJson(portModule(olt, p1), "{\"ponModuleId\":\"" + cPlus + "\"}", 200);
        assertEquals("PON module is in use", detail(fx.delete(MODULES + "/" + cPlus, 409)));

        UUID other = newTenant("Outro provedor");
        UUID otherAdmin = newUser("admin@outro.com", other, UserRoleEnum.ADMIN);
        UUID foreign = moduleId(fixturesFor(otherAdmin, other).getJson(MODULES, 200), "GPON C+");
        fx.putJson(portModule(olt, p1), "{\"ponModuleId\":\"" + foreign + "\"}", 404);
    }

    private static String module(String name, String technology, String budgetClass, double tx, double sensitivity) {
        return "{\"name\":\"%s\",\"technology\":\"%s\",\"budgetClass\":\"%s\",\"txPowerDbm\":%s,\"onuSensitivityDbm\":%s}"
            .formatted(name, technology, budgetClass, tx, sensitivity);
    }

    private static String portModule(UUID olt, UUID port) {
        return API + "/olts/" + olt + "/ports/" + port + "/module";
    }

    private <T> T portField(UUID olt, UUID port, String field) {
        List<T> values = JsonPath.read(fx.getJson(API + "/olts/" + olt + "/ports", 200),
            "$[?(@.id=='" + port + "')]." + field);
        return values.get(0);
    }

    private static UUID moduleId(String catalog, String name) {
        return UUID.fromString(JsonPath.<List<String>>read(catalog, "$[?(@.name=='" + name + "')].id").get(0));
    }

    private static String detail(String problem) {
        return JsonPath.read(problem, "$.detail");
    }
}
