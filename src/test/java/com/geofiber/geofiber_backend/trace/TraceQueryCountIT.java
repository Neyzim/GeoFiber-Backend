package com.geofiber.geofiber_backend.trace;

import com.geofiber.geofiber_backend.support.IntegrationTest;
import com.geofiber.geofiber_backend.support.ProviderNetwork;
import com.jayway.jsonpath.JsonPath;
import jakarta.persistence.EntityManagerFactory;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * O rastreio e o impacto carregam a rede em poucas consultas e andam nela na memória: o número de
 * consultas não cresce com o tamanho da rede (roteiro §1.3, item 11).
 */
@TestPropertySource(properties = "spring.jpa.properties.hibernate.generate_statistics=true")
class TraceQueryCountIT extends IntegrationTest {
    private static final String API = "/api/v1";
    private static final long MAX_QUERIES = 30;

    @Autowired
    private EntityManagerFactory emf;

    private ProviderNetwork network;
    private Statistics stats;

    @BeforeEach
    void buildNetwork() {
        // 2 portas PON, 1:4 na CEO, 1:8 na CTO: 64 clientes.
        network = new ProviderNetwork(fx, jdbc).build(1, 2, "RATIO_1_4", 4, "RATIO_1_8");
        stats = emf.unwrap(SessionFactory.class).getStatistics();
    }

    @Test
    void cableImpactUsesAFixedNumberOfQueries() {
        String json = counted(API + "/impact/cables/" + network.feederCables.get(0));

        assertEquals(64, JsonPath.<Integer>read(json, "$.totals.customers"));
        assertQueries();
    }

    @Test
    void oltPortImpactUsesAFixedNumberOfQueries() {
        String json = counted(API + "/impact/olt-ports/" + network.oltPorts.get(1));

        assertEquals(32, JsonPath.<Integer>read(json, "$.totals.customers"));
        assertQueries();
    }

    @Test
    void downstreamTraceUsesAFixedNumberOfQueries() {
        String json = counted(API + "/trace/BOX/" + network.ceos.get(0) + "?direction=DOWNSTREAM");

        assertEquals(32, JsonPath.<List<?>>read(json, "$.customers").size());
        assertQueries();
    }

    @Test
    void occupancyReportUsesAFixedNumberOfQueries() {
        String json = counted(API + "/reports/occupancy");

        assertEquals(List.of(32, 32), JsonPath.read(json, "$.oltPorts[*].customers"));
        assertQueries();
    }

    private String counted(String url) {
        stats.clear();
        return fx.getJson(url, 200);
    }

    private void assertQueries() {
        long queries = stats.getPrepareStatementCount();
        assertTrue(queries <= MAX_QUERIES, "consultas: " + queries);
    }
}
