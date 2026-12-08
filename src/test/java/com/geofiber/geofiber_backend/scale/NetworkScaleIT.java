package com.geofiber.geofiber_backend.scale;

import com.geofiber.geofiber_backend.support.IntegrationTest;
import com.geofiber.geofiber_backend.support.ProviderNetwork;
import com.jayway.jsonpath.JsonPath;
import jakarta.persistence.EntityManagerFactory;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Medição numa rede do tamanho de um provedor real (2 OLTs com 16 portas PON, cascata 1:8 + 1:8,
 * 2.048 clientes). Demora alguns minutos para montar a rede: fica fora do {@code test} e roda com
 * {@code gradlew scaleTest}. Imprime o tempo (melhor de 3) e o número de consultas de cada pedido.
 */
@Tag("escala")
@TestPropertySource(properties = "spring.jpa.properties.hibernate.generate_statistics=true")
class NetworkScaleIT extends IntegrationTest {
    private static final String API = "/api/v1";

    @Autowired
    private EntityManagerFactory emf;

    @Test
    void measuresTraceAndImpactOnAProviderSizedNetwork() {
        ProviderNetwork network = new ProviderNetwork(fx, jdbc).build(2, 16, "RATIO_1_8", 8, "RATIO_1_8");
        Statistics stats = emf.unwrap(SessionFactory.class).getStatistics();

        String cable = API + "/impact/cables/" + network.feederCables.get(0);
        String port = API + "/impact/olt-ports/" + network.oltPorts.get(0);
        String trace = API + "/trace/BOX/" + network.ceos.get(0) + "?direction=DOWNSTREAM";
        String occupancy = API + "/reports/occupancy";

        assertEquals(1024, JsonPath.<Integer>read(fx.getJson(cable, 200), "$.totals.customers"));
        assertEquals(64, JsonPath.<Integer>read(fx.getJson(port, 200), "$.totals.customers"));
        measure(stats, "impacto do cabo (1.024 clientes)", cable);
        measure(stats, "impacto da porta PON (64 clientes)", port);
        measure(stats, "rastreio descendo da CEO (64 portas)", trace);
        measure(stats, "relatório de ocupação", occupancy);
    }

    private void measure(Statistics stats, String name, String url) {
        fx.getJson(url, 200);
        long best = Long.MAX_VALUE;
        long queries = 0;
        for (int i = 0; i < 3; i++) {
            stats.clear();
            long start = System.nanoTime();
            fx.getJson(url, 200);
            best = Math.min(best, (System.nanoTime() - start) / 1_000_000);
            queries = stats.getPrepareStatementCount();
        }
        System.out.printf("ESCALA | %-40s | %6d ms | %7d consultas%n", name, best, queries);
    }
}
