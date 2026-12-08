package com.geofiber.geofiber_backend.trace;

import com.geofiber.geofiber_backend.support.IntegrationTest;
import com.geofiber.geofiber_backend.support.NetworkFixtures;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TraceIT extends IntegrationTest {
    private static final String API = "/api/v1";
    private static final String LOC = "{\"longitude\":-46.62,\"latitude\":-23.54}";
    private static final String LINE = "[{\"longitude\":-46.63,\"latitude\":-23.55},{\"longitude\":-46.62,\"latitude\":-23.54}]";

    // ---------- 1. Caminho de fibra da caixa até a OLT, atravessando conector ----------

    @Test
    void upstreamFromBoxFollowsSplitterInputThroughConnectorToOltPort() {
        Scenario s = upstreamScenario(false);

        String json = fx.getJson(trace("BOX", s.cto, "UPSTREAM"), 200);

        assertEquals("BOX", JsonPath.read(json, "$.start.kind"));
        assertEquals("CTO-001", JsonPath.read(json, "$.start.label"));
        assertEquals("UPSTREAM", JsonPath.read(json, "$.direction"));
        assertEquals("REACHED_OLT", JsonPath.read(json, "$.status"));
        assertEquals(List.of("CABLE", "BOX", "CABLE", "OLT_PORT"), JsonPath.read(json, "$.steps[*].kind"));
        assertEquals("CABO-DIST-01", JsonPath.read(json, "$.steps[0].label"));
        assertEquals(2, JsonPath.<Integer>read(json, "$.steps[0].fiber.number"));
        // CTO e CEO no mesmo ponto: o pedaço percorrido é vazio, então o passo vai sem traçado.
        assertFalse(JsonPath.<java.util.Map<String, Object>>read(json, "$.steps[0]").containsKey("coordinates"));
        assertEquals("CEO-01", JsonPath.read(json, "$.steps[1].label"));
        assertEquals("OLT-1 · placa 1 · porta 3", JsonPath.read(json, "$.steps[3].label"));
        assertEquals(List.of(), JsonPath.read(json, "$.breaks"));
        assertEquals(List.of(), JsonPath.read(json, "$.branches"));
        assertEquals(List.of("0", "1", "2", "3"), JsonPath.read(json, "$.steps[*].stepId"));
        assertFalse(JsonPath.<java.util.Map<String, Object>>read(json, "$.steps[0]").containsKey("parentStepId"));
        assertEquals("0", JsonPath.read(json, "$.steps[1].parentStepId"));
        assertEquals("2", JsonPath.read(json, "$.steps[3].parentStepId"));
    }

    // ---------- 2. Fusão dentro da caixa não para o caminho ----------

    @Test
    void fusionInsideBoxIsCrossedAndReportsTrayPosition() {
        Scenario s = upstreamScenario(true);

        String json = fx.getJson(trace("BOX", s.cto, "UPSTREAM"), 200);

        assertEquals("REACHED_OLT", JsonPath.read(json, "$.status"));
        assertEquals(4, JsonPath.<List<?>>read(json, "$.steps").size());
        assertEquals(1, JsonPath.<Integer>read(json, "$.steps[1].position.tray"));
        assertEquals(4, JsonPath.<Integer>read(json, "$.steps[1].position.number"));
        assertEquals("0", JsonPath.read(json, "$.steps[1].parentStepId"));
        assertFalse(JsonPath.<java.util.Map<String, Object>>read(json, "$.steps[1]").containsKey("attenuationDb"));
    }

    // ---------- 3. Splitter descendo: resumo das saídas ----------

    @Test
    void splitterDownstreamSummarisesEachOutput() {
        Splitted s = splitterScenario();

        String json = fx.getJson(trace("SPLITTER", s.splitter, "DOWNSTREAM"), 200);

        assertEquals("REACHED_CUSTOMERS", JsonPath.read(json, "$.status"));
        assertEquals(List.of("SERVICE_PORT", "SERVICE_PORT", "SERVICE_PORT", "SERVICE_PORT"),
            JsonPath.read(json, "$.steps[*].kind"));
        assertEquals(List.of(1, 2, 3, 4), JsonPath.read(json, "$.steps[*].outputNumber"));
        assertEquals(List.of(), JsonPath.read(json, "$.steps[*].parentStepId"));
        assertEquals(List.of(1, 2, 3, 4), JsonPath.read(json, "$.branches[*].outputNumber"));
        assertEquals(List.of("CUSTOMERS", "CUSTOMERS", "FREE", "FREE"), JsonPath.read(json, "$.branches[*].status"));
        assertEquals(List.of(1, 1, 0, 0), JsonPath.read(json, "$.branches[*].customerCount"));
        assertEquals(s.outputPort2.toString(), JsonPath.read(json, "$.branches[0].traceRef"));
        assertEquals(List.of("Cliente 1", "Cliente 2"), JsonPath.read(json, "$.customers[*].name"));
    }

    // ---------- 3b. Fibra descendo percorre a árvore inteira ----------

    @Test
    void fiberDownstreamWalksEveryBranchOfTwoLevelTree() {
        Tree tree = twoLevelTree(true);

        String json = fx.getJson(trace("FIBER", tree.feedFiber, "DOWNSTREAM"), 200);

        assertEquals("REACHED_CUSTOMERS", JsonPath.read(json, "$.status"));
        assertEquals(List.of("CABLE", "SPLITTER", "CABLE", "SPLITTER",
                "SERVICE_PORT", "SERVICE_PORT", "SERVICE_PORT", "SERVICE_PORT",
                "CABLE", "SPLITTER", "SERVICE_PORT", "SERVICE_PORT", "SERVICE_PORT", "SERVICE_PORT"),
            JsonPath.read(json, "$.steps[*].kind"));
        List<String> ids = JsonPath.read(json, "$.steps[*].stepId");
        assertEquals(14, ids.size());
        assertEquals("0", ids.get(0));
        assertEquals("13", ids.get(13));
        assertEquals("3", JsonPath.read(json, "$.steps[4].parentStepId"));
        assertEquals("1", JsonPath.read(json, "$.steps[2].parentStepId"));
        assertEquals("1", JsonPath.read(json, "$.steps[8].parentStepId"));
        assertEquals(1, JsonPath.<Integer>read(json, "$.steps[2].outputNumber"));
        assertEquals(2, JsonPath.<Integer>read(json, "$.steps[8].outputNumber"));
        assertEquals(List.of("CUSTOMERS", "CONNECTED", "FREE", "FREE"), JsonPath.read(json, "$.branches[*].status"));
        assertEquals(List.of("Cliente B"), JsonPath.read(json, "$.customers[*].name"));
    }

    @Test
    void breaksInsideOutputsCarryTheOutputOfTheFirstSplitter() {
        Tree tree = twoLevelTree(true);

        String json = fx.getJson(trace("FIBER", tree.feedFiber, "DOWNSTREAM"), 200);

        // CTO-B: 3 portas vazias (saída 1); CTO-C: 4 portas vazias (saída 2).
        assertEquals(List.of(1, 1, 1, 2, 2, 2, 2), JsonPath.read(json, "$.breaks[*].branchOutput"));
    }

    @Test
    void branchEndingInUnlinkedFiberIsBroken() {
        Tree tree = twoLevelTree(false);

        String json = fx.getJson(trace("FIBER", tree.feedFiber, "DOWNSTREAM"), 200);

        assertEquals("BROKEN", JsonPath.<List<String>>read(json, "$.branches[*].status").get(0));
    }

    // ---------- 4. Abrir uma saída leva aos clientes ----------

    @Test
    void splitterPortDownstreamOpensOutputAndReachesCustomer() {
        Splitted s = splitterScenario();

        String json = fx.getJson(trace("SPLITTER_PORT", s.outputPort2, "DOWNSTREAM"), 200);

        assertEquals("REACHED_CUSTOMERS", JsonPath.read(json, "$.status"));
        assertEquals(List.of("SERVICE_PORT"), JsonPath.read(json, "$.steps[*].kind"));
        assertEquals("CTO-002 · porta 1", JsonPath.read(json, "$.steps[0].label"));
        assertEquals(List.of("Cliente 1"), JsonPath.read(json, "$.customers[*].name"));
    }

    // ---------- 5. Ponta sem ligação ----------

    @Test
    void fiberEndWithoutConnectionBreaksWithBoxPosition() {
        Scenario s = upstreamScenario(false);
        UUID looseCable = cable("CABO-SOLTO-01", 12);
        UUID loose = fiberIn(looseCable, 1);
        attachChain(looseCable, boxJson(s.ceo), boxJson(s.cto));

        String json = fx.getJson(traceEnd(endOf(loose, "B"), "UPSTREAM"), 200);

        assertEquals("BROKEN", JsonPath.read(json, "$.status"));
        assertEquals(List.of("CABLE"), JsonPath.read(json, "$.steps[*].kind"));
        assertEquals("NO_CONNECTION", JsonPath.read(json, "$.breaks[0].reason"));
        assertEquals("FIBER_END", JsonPath.read(json, "$.breaks[0].at.kind"));
        assertEquals(endOf(loose, "A").toString(), JsonPath.read(json, "$.breaks[0].at.id"));
        assertEquals("CABO-SOLTO-01 · fibra 1 · ponta A", JsonPath.read(json, "$.breaks[0].at.label"));
        // A ponta A fica no elemento de início do cabo (a CEO); sem posição própria, usa a da caixa.
        assertEquals(-46.62, JsonPath.<Double>read(json, "$.breaks[0].at.coordinates[0].longitude"));
        assertEquals(-23.54, JsonPath.<Double>read(json, "$.breaks[0].at.coordinates[0].latitude"));
    }

    // ---------- 6. Laço ----------

    @Test
    void loopIsDetectedInsteadOfHanging() {
        UUID box = box("CEO-LACO", "CEO");
        UUID cable1 = cable("CABO-L1", 12);
        UUID cable2 = cable("CABO-L2", 12);
        UUID f1 = fiberIn(cable1, 1);
        UUID f2 = fiberIn(cable2, 1);
        attachChain(cable1, boxJson(box), boxJson(box(("CTO-L1"), "CTO")));
        attachChain(cable2, boxJson(box), boxJson(box(("CTO-L2"), "CTO")));
        connector(box, f1, "A", f2, "A");
        connector(box, f2, "B", f1, "B");

        String json = fx.getJson(traceEnd(endOf(f1, "A"), "UPSTREAM"), 200);

        assertEquals("BROKEN", JsonPath.read(json, "$.status"));
        assertEquals("LOOP", JsonPath.read(json, "$.breaks[0].reason"));
    }

    // ---------- 7. Limite de profundidade ----------

    // ---------- 8. Erros ----------

    @Test
    void unknownStartIsNotFoundAndBadKindOrDirectionIsBadRequest() {
        UUID missing = UUID.randomUUID();
        String notFound = fx.getJson(API + "/trace/FIBER/" + missing + "?direction=UPSTREAM", 404);
        assertEquals("Fiber not found", JsonPath.read(notFound, "$.detail"));

        fx.getJson(API + "/trace/XYZ/" + missing + "?direction=UPSTREAM", 400);
        fx.getJson(API + "/trace/BOX/" + missing + "?direction=SIDEWAYS", 400);
    }

    // ---------- 9. Nada ligado ----------

    @Test
    void boxWithNothingLinkedIsEmpty() {
        UUID box = box("CTO-VAZIA", "CTO");

        String json = fx.getJson(trace("BOX", box, "UPSTREAM"), 200);

        assertEquals("EMPTY", JsonPath.read(json, "$.status"));
        assertEquals(List.of(), JsonPath.read(json, "$.steps"));
        assertEquals(List.of(), JsonPath.read(json, "$.breaks"));
    }

    // ---------- 10. Pedaço do cabo e perda registrada ----------

    @Test
    void cableStepCoversOnlyTheWalkedPiece() {
        Route r = route();
        String splitter = createSplitter(r.cto1, "RATIO_1_2", false);
        linkSplitterInput(r.cto1, UUID.fromString(JsonPath.read(splitter, "$.id")), r.fiber, portId(splitter, 1));

        String json = fx.getJson(trace("FIBER", r.fiber, "DOWNSTREAM"), 200);

        assertEquals("CABLE", JsonPath.read(json, "$.steps[0].kind"));
        assertEquals(List.of(-46.63, -46.62), JsonPath.read(json, "$.steps[0].coordinates[*].longitude"));
        long length = JsonPath.<Number>read(json, "$.steps[0].lengthMeters").longValue();
        assertTrue(length >= 1500 && length <= 1600, "length " + length);
    }

    @Test
    void unlinkedEndDrawsToTheCableEnd() {
        Route r = route();

        String json = fx.getJson(trace("FIBER", r.fiber, "DOWNSTREAM"), 200);

        assertFalse(JsonPath.<java.util.Map<String, Object>>read(json, "$.breaks[0]").containsKey("branchOutput"));
        assertEquals(List.of(-46.63, -46.62, -46.61), JsonPath.read(json, "$.steps[0].coordinates[*].longitude"));
        assertEquals("NO_CONNECTION", JsonPath.read(json, "$.breaks[0].reason"));
    }

    @Test
    void stepsCarryRegisteredAttenuation() {
        Route r = route();
        UUID c2 = NetworkFixtures.id(fx.postJson(API + "/cables", """
            {"name":"CABO-TRECHO-2","role":"DISTRIBUTION","fiberCapacity":12,"coordinates":[%s,%s]}
            """.formatted(V2, V3), 201));
        UUID g = fiberIn(c2, 1);
        attachChain(c2, boxJson(r.cto1), boxJson(r.cto2));
        fx.postJson(API + "/boxes/" + r.cto1 + "/connections", """
            {"fiberAId":"%s","fiberAEnd":"B","fiberBId":"%s","fiberBEnd":"A","attenuationDb":0.3}
            """.formatted(r.fiber, g), 201);
        String splitter = createSplitter(r.cto2, "RATIO_1_2", true);
        UUID splitterId = UUID.fromString(JsonPath.read(splitter, "$.id"));
        linkSplitterInput(r.cto2, splitterId, g, portId(splitter, 1));
        fx.putJson(API + "/splitters/" + splitterId + "/ports/" + portId(splitter, 2), "{\"attenuationDb\":10.5}", 200);

        String json = fx.getJson(trace("FIBER", r.fiber, "DOWNSTREAM"), 200);

        assertEquals(List.of("CABLE", "BOX", "CABLE", "SPLITTER", "SERVICE_PORT", "SERVICE_PORT"),
            JsonPath.read(json, "$.steps[*].kind"));
        assertEquals(0.3, JsonPath.<Double>read(json, "$.steps[1].attenuationDb"));
        assertEquals(10.5, JsonPath.<Double>read(json, "$.steps[4].attenuationDb"));
        assertFalse(JsonPath.<java.util.Map<String, Object>>read(json, "$.steps[5]").containsKey("attenuationDb"));
    }

    // ================= montagem da rede =================

    private static final String V1 = "{\"longitude\":-46.63,\"latitude\":-23.55}";
    private static final String V2 = "{\"longitude\":-46.62,\"latitude\":-23.54}";
    private static final String V3 = "{\"longitude\":-46.61,\"latitude\":-23.53}";

    private record Route(UUID ceo, UUID cto1, UUID cto2, UUID fiber) {
    }

    /** Cabo de 3 vértices: CEO no 1º, CTO-1 no 2º (passagem), CTO-2 no 3º; uma fibra sem ligação. */
    private Route route() {
        UUID ceo = boxAt("CEO-ROTA", "CEO", V1);
        UUID cto1 = boxAt("CTO-ROTA-1", "CTO", V2);
        UUID cto2 = boxAt("CTO-ROTA-2", "CTO", V3);
        UUID cable = NetworkFixtures.id(fx.postJson(API + "/cables", """
            {"name":"CABO-ROTA","role":"DISTRIBUTION","fiberCapacity":12,"coordinates":[%s,%s,%s]}
            """.formatted(V1, V2, V3), 201));
        UUID fiber = fiberIn(cable, 1);
        attachChain(cable, boxJson(ceo), boxJson(cto1), boxJson(cto2));
        return new Route(ceo, cto1, cto2, fiber);
    }

    private UUID boxAt(String name, String type, String location) {
        return NetworkFixtures.id(fx.postJson(API + "/boxes", """
            {"name":"%s","type":"%s","location":%s}
            """.formatted(name, type, location), 201));
    }

    private record Scenario(UUID cto, UUID ceo, UUID olt) {
    }

    private record Splitted(UUID splitter, UUID outputPort2) {
    }

    private record Tree(UUID feedFiber) {
    }

    /**
     * Cascata: fibra F1 (cabo C1) entra num 1:4 não conectorizado na CTO-A. Saída 1 vai pela fibra F2
     * (cabo C2) até a CTO-B (1:4 conectorizado, 1 cliente); saída 2 vai pela F3 até a CTO-C (1:4
     * conectorizado, sem cliente). Com {@code wired = false}, a F2 não liga em nada na CTO-B.
     */
    private Tree twoLevelTree(boolean wired) {
        UUID ceo = box("CEO-ARV", "CEO");
        UUID ctoA = box("CTO-A", "CTO");
        UUID ctoB = box("CTO-B", "CTO");
        UUID ctoC = box("CTO-C", "CTO");
        UUID c1 = cable("CABO-ARV-1", 12);
        UUID f1 = fiberIn(c1, 1);
        attachChain(c1, boxJson(ceo), boxJson(ctoA));
        UUID c2 = cable("CABO-ARV-2", 12);
        UUID f2 = fiberIn(c2, 1);
        UUID f3 = fiberIn(c2, 2);
        attachChain(c2, boxJson(ctoA), boxJson(ctoB), boxJson(ctoC));

        String first = createSplitter(ctoA, "RATIO_1_4", false);
        UUID sa = UUID.fromString(JsonPath.read(first, "$.id"));
        linkSplitterInput(ctoA, sa, f1, portId(first, 1));
        linkSplitterOutput(sa, portId(first, 2), f2);
        linkSplitterOutput(sa, portId(first, 3), f3);

        if (wired) {
            String second = createSplitter(ctoB, "RATIO_1_4", true);
            UUID sb = UUID.fromString(JsonPath.read(second, "$.id"));
            linkSplitterInput(ctoB, sb, f2, portId(second, 1));
            customer("Cliente B", servicePortOf(portId(second, 2)));
        }
        String third = createSplitter(ctoC, "RATIO_1_4", true);
        UUID sc = UUID.fromString(JsonPath.read(third, "$.id"));
        linkSplitterInput(ctoC, sc, f3, portId(third, 1));
        return new Tree(f1);
    }

    private static UUID portId(String splitterJson, int portNumber) {
        return UUID.fromString(JsonPath.<List<String>>read(splitterJson,
            "$.ports[?(@.portNumber==" + portNumber + ")].id").get(0));
    }

    /** Liga uma saída do splitter à fibra pela ponta A (convenção: saídas na ponta A). */
    private void linkSplitterOutput(UUID splitter, UUID output, UUID fiber) {
        fx.putJson(API + "/splitters/" + splitter + "/ports/" + output,
            "{\"fiberId\":\"" + fiber + "\",\"fiberEnd\":\"A\"}", 200);
    }

    /**
     * OLT --(G)-- CEO-01 --(F)-- CTO-001 (splitter). F.A conecta a G.B na CEO. G.A vai para a porta
     * da OLT (placa 1, porta 3). F.B vai para a entrada do splitter da CTO.
     */
    private Scenario upstreamScenario(boolean fusion) {
        UUID olt = fx.olt();
        UUID oltPort = fx.oltPort(olt, 1, 3);
        UUID ceo = box("CEO-01", "CEO");
        UUID cto = box("CTO-001", "CTO");

        UUID feed = cable("CABO-FEED-01", 12);
        UUID g = fiberIn(feed, 1);
        UUID dist = cable("CABO-DIST-01", 12);
        UUID f = fiberIn(dist, 2);

        attachChain(feed, oltJson(olt), boxJson(ceo));
        attachChain(dist, boxJson(ceo), boxJson(cto));

        jdbc.update("UPDATE fiber_termination SET olt_port_id = ?, status = 'CONNECTED' WHERE fiber_id = ? AND end_code = 'A'",
            oltPort, g);

        if (fusion) {
            UUID tray = fx.tray(ceo, 1, 8);
            // Emenda: entrada = G (vem da OLT, ponta B), saída = F (ponta A). F.B segue para o splitter.
            fusion(ceo, tray, 4, g, f);
        } else {
            connector(ceo, f, "A", g, "B");
        }

        String splitterJson = createSplitter(cto, "RATIO_1_2", false);
        UUID splitter = UUID.fromString(JsonPath.read(splitterJson, "$.id"));
        UUID input = UUID.fromString(JsonPath.<List<String>>read(splitterJson, "$.ports[?(@.direction=='INPUT')].id").get(0));
        linkSplitterInput(cto, splitter, f, input);
        return new Scenario(cto, ceo, olt);
    }

    /** CTO-002 com splitter 1:4 e atendimento. Saídas 1 e 2 têm cliente; 3 e 4 ficam livres. */
    private Splitted splitterScenario() {
        UUID ceo = box("CEO-02", "CEO");
        UUID cto = box("CTO-002", "CTO");
        UUID dist = cable("CABO-DIST-02", 12);
        UUID f = fiberIn(dist, 3);
        attachChain(dist, boxJson(ceo), boxJson(cto));

        String splitterJson = createSplitter(cto, "RATIO_1_4", true);
        UUID splitter = UUID.fromString(JsonPath.read(splitterJson, "$.id"));
        UUID input = UUID.fromString(JsonPath.<List<String>>read(splitterJson, "$.ports[?(@.direction=='INPUT')].id").get(0));
        UUID output2 = UUID.fromString(JsonPath.<List<String>>read(splitterJson, "$.ports[?(@.portNumber==2)].id").get(0));
        UUID output3 = UUID.fromString(JsonPath.<List<String>>read(splitterJson, "$.ports[?(@.portNumber==3)].id").get(0));
        linkSplitterInput(cto, splitter, f, input);

        customer("Cliente 1", servicePortOf(output2));
        customer("Cliente 2", servicePortOf(output3));
        return new Splitted(splitter, output2);
    }

    private UUID cable(String name, int fiberCapacity) {
        return NetworkFixtures.id(fx.postJson(API + "/cables", """
            {"name":"%s","role":"FEEDER","fiberCapacity":%d,"coordinates":%s}
            """.formatted(name, fiberCapacity, LINE), 201));
    }

    private UUID box(String name, String type) {
        return NetworkFixtures.id(fx.postJson(API + "/boxes", """
            {"name":"%s","type":"%s","location":%s}
            """.formatted(name, type, LOC), 201));
    }

    /** Cria um tubo próprio com a fibra {@code number} (abs = number). */
    private UUID fiberIn(UUID cable, int number) {
        UUID tube = fx.tube(cable, number, 1);
        return fx.fiber(tube, 1, number);
    }

    private UUID endOf(UUID fiber, String end) {
        return jdbc.queryForObject(
            "SELECT id FROM fiber_termination WHERE fiber_id = ? AND end_code = ?", UUID.class, fiber, end);
    }

    private void attachChain(UUID cable, String... elementJson) {
        StringBuilder body = new StringBuilder("[");
        for (int i = 0; i < elementJson.length; i++) {
            String role = i == 0 ? "START" : i == elementJson.length - 1 ? "END" : "PASS_THROUGH";
            if (i > 0) {
                body.append(',');
            }
            body.append("{\"role\":\"").append(role).append("\",").append(elementJson[i].substring(1));
        }
        body.append(']');
        fx.putJson(API + "/cables/" + cable + "/attachments", body.toString(), 200);
    }

    private static String boxJson(UUID box) {
        return "{\"boxId\":\"" + box + "\"}";
    }

    private static String oltJson(UUID olt) {
        return "{\"oltId\":\"" + olt + "\"}";
    }

    private void connector(UUID box, UUID fiberA, String endA, UUID fiberB, String endB) {
        fx.postJson(API + "/boxes/" + box + "/connections", """
            {"fiberAId":"%s","fiberAEnd":"%s","fiberBId":"%s","fiberBEnd":"%s"}
            """.formatted(fiberA, endA, fiberB, endB), 201);
    }

    /** Fusão de duas fibras numa bandeja: entrada B, saída A (convenção da emenda). */
    private void fusion(UUID box, UUID tray, int position, UUID inputFiber, UUID outputFiber) {
        UUID first = endOf(inputFiber, "B");
        UUID second = endOf(outputFiber, "A");
        UUID connection = UUID.randomUUID();
        // Linhas inseridas direto levam o provedor da caixa.
        jdbc.update("INSERT INTO optical_connection (id, connection_type, box_id, termination_a_id, termination_b_id, tenant_id)"
                + " SELECT ?, 'FUSION', b.id, LEAST(?::uuid, ?::uuid), GREATEST(?::uuid, ?::uuid), b.tenant_id"
                + " FROM network_box b WHERE b.id = ?",
            connection, first, second, first, second, box);
        jdbc.update("INSERT INTO splice (id, position_number, box_id, input_fiber_id, output_fiber_id, connection_id, tray_id, tenant_id)"
                + " SELECT gen_random_uuid(), ?, b.id, ?, ?, ?, ?, b.tenant_id FROM network_box b WHERE b.id = ?",
            position, inputFiber, outputFiber, connection, tray, box);
    }

    private String createSplitter(UUID box, String ratio, boolean servicePorts) {
        return fx.postJson(API + "/boxes/" + box + "/splitters", """
            {"ratio":"%s","balanced":true,"createServicePorts":%s}
            """.formatted(ratio, servicePorts), 201);
    }

    /** Liga a entrada do splitter (porta INPUT) à fibra pela ponta B. */
    private void linkSplitterInput(UUID box, UUID splitter, UUID fiber, UUID input) {
        fx.putJson(API + "/splitters/" + splitter + "/ports/" + input,
            "{\"fiberId\":\"" + fiber + "\",\"fiberEnd\":\"B\"}", 200);
    }

    private UUID servicePortOf(UUID splitterPort) {
        return jdbc.queryForObject("SELECT id FROM service_port WHERE splitter_port_id = ?", UUID.class, splitterPort);
    }

    private void customer(String name, UUID servicePort) {
        fx.postJson(API + "/customers", """
            {"name":"%s","contractCode":"%s","location":%s,"servicePortId":"%s"}
            """.formatted(name, name.replace(" ", "-"), LOC, servicePort), 201);
    }

    private static String trace(String kind, UUID id, String direction) {
        return API + "/trace/" + kind + "/" + id + "?direction=" + direction;
    }

    private static String traceEnd(UUID terminationId, String direction) {
        return trace("FIBER_END", terminationId, direction);
    }
}
