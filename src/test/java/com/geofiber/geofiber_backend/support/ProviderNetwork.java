package com.geofiber.geofiber_backend.support;

import org.springframework.jdbc.core.JdbcTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static com.geofiber.geofiber_backend.support.NetworkWiring.API;
import static com.geofiber.geofiber_backend.support.NetworkWiring.boxJson;
import static com.geofiber.geofiber_backend.support.NetworkWiring.inputPort;
import static com.geofiber.geofiber_backend.support.NetworkWiring.outputPort;
import static com.geofiber.geofiber_backend.support.NetworkWiring.splitterId;

/**
 * Rede em cascata como a de um provedor: cada OLT tem um cabo FEED com uma fibra por porta PON; cada
 * fibra vai a uma CEO com splitter primário; cada saída segue por um cabo DIST até uma CTO com
 * splitter secundário com portas de atendimento; cada porta tem um cliente ativo.
 */
public class ProviderNetwork {
    public final List<UUID> feederCables = new ArrayList<>();
    public final List<UUID> oltPorts = new ArrayList<>();
    public final List<UUID> ceos = new ArrayList<>();
    public final List<UUID> ctos = new ArrayList<>();

    private final NetworkFixtures fx;
    private final JdbcTemplate jdbc;
    private final NetworkWiring wiring;

    public ProviderNetwork(NetworkFixtures fx, JdbcTemplate jdbc) {
        this.fx = fx;
        this.jdbc = jdbc;
        this.wiring = new NetworkWiring(fx, jdbc);
    }

    /**
     * @param olts quantas OLTs
     * @param ports portas PON por OLT (todas na placa 1)
     * @param primary razão do splitter da CEO (ex.: "RATIO_1_8")
     * @param split número de saídas do primário (= CTOs por porta)
     * @param secondary razão do splitter da CTO
     */
    public ProviderNetwork build(int olts, int ports, String primary, int split, String secondary) {
        for (int o = 1; o <= olts; o++) {
            UUID olt = fx.olt();
            UUID feed = wiring.cable("FEED-" + o, ports);
            feederCables.add(feed);
            List<String> feedStops = new ArrayList<>(List.of(NetworkWiring.oltJson(olt)));
            List<UUID> portCeos = new ArrayList<>();
            List<UUID> dists = new ArrayList<>();
            List<List<UUID>> portCtos = new ArrayList<>();
            for (int p = 1; p <= ports; p++) {
                UUID ceo = wiring.box("CEO-" + o + "-" + p, "CEO");
                portCeos.add(ceo);
                feedStops.add(boxJson(ceo));
                UUID dist = wiring.cable("DIST-" + o + "-" + p, split);
                dists.add(dist);
                List<String> distStops = new ArrayList<>(List.of(boxJson(ceo)));
                List<UUID> boxes = new ArrayList<>();
                for (int s = 1; s <= split; s++) {
                    UUID cto = wiring.box("CTO-" + o + "-" + p + "-" + s, "CTO");
                    boxes.add(cto);
                    distStops.add(boxJson(cto));
                }
                portCtos.add(boxes);
                ctos.addAll(boxes);
                wiring.attachChain(dist, distStops.toArray(String[]::new));
            }
            wiring.attachChain(feed, feedStops.toArray(String[]::new));
            ceos.addAll(portCeos);
            for (int p = 1; p <= ports; p++) {
                UUID ceo = portCeos.get(p - 1);
                UUID oltPort = fx.oltPort(olt, 1, p);
                oltPorts.add(oltPort);
                UUID feedFiber = wiring.fiberIn(feed, p);
                wiring.linkOltPort(feedFiber, "A", oltPort);
                String first = wiring.createSplitter(ceo, primary, false);
                wiring.linkSplitterInput(ceo, splitterId(first), inputPort(first), feedFiber);
                for (int s = 1; s <= split; s++) {
                    UUID distFiber = wiring.fiberIn(dists.get(p - 1), s);
                    fx.putJson(API + "/splitters/" + splitterId(first) + "/ports/" + outputPort(first, s + 1),
                        "{\"fiberId\":\"" + distFiber + "\",\"fiberEnd\":\"A\"}", 200);
                    UUID cto = portCtos.get(p - 1).get(s - 1);
                    String second = wiring.createSplitter(cto, secondary, true);
                    wiring.linkSplitterInput(cto, splitterId(second), inputPort(second), distFiber);
                }
            }
        }
        jdbc.update("""
            INSERT INTO customer (id, name, contract_code, geom, status, service_port_id, tenant_id)
            SELECT gen_random_uuid(), 'Cliente ' || rn, 'C-' || rn, ST_SetSRID(ST_MakePoint(-46.6, -23.5), 4326), 'ACTIVE', id,
                   tenant_id
            FROM (SELECT id, tenant_id, row_number() OVER (ORDER BY id) AS rn FROM service_port
                  WHERE splitter_port_id IS NOT NULL) sp
            """);
        return this;
    }
}
