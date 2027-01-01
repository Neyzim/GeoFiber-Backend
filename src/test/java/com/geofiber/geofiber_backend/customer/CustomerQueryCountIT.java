package com.geofiber.geofiber_backend.customer;

import com.geofiber.geofiber_backend.support.IntegrationTest;
import com.jayway.jsonpath.JsonPath;
import jakarta.persistence.EntityManagerFactory;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

@TestPropertySource(properties = "spring.jpa.properties.hibernate.generate_statistics=true")
class CustomerQueryCountIT extends IntegrationTest {
    private static final String API = "/api/v1";

    @Autowired
    private EntityManagerFactory emf;

    @Test
    void listingCustomersDoesNotQueryPerCustomer() {
        UUID cto = fx.box("CTO", 8, null);
        fx.postJson(API + "/boxes/" + cto + "/splitters", "{\"ratio\":\"RATIO_1_8\",\"balanced\":true}", 201);
        List<String> ports = JsonPath.read(
                fx.getJson(API + "/boxes/" + cto + "/service-ports", 200), "$[*].id");

        createCustomer(1, ports.get(0));
        long withOne = countListQueries();

        for (int i = 1; i < 8; i++) {
            createCustomer(i + 1, ports.get(i));
        }
        long withEight = countListQueries();

        System.out.printf("CONSULTAS | 1 cliente: %d | 8 clientes: %d%n", withOne, withEight);
        assertEquals(withOne, withEight, "o número de consultas cresceu com o número de clientes");
    }

    private long countListQueries() {
        Statistics stats = emf.unwrap(SessionFactory.class).getStatistics();
        stats.clear();
        fx.getJson(API + "/customers", 200);
        return stats.getPrepareStatementCount();
    }

    private void createCustomer(int number, String portId) {
        fx.postJson(API + "/customers", """
            {"name":"Cliente %d","contractCode":"N1-%d",
             "location":{"longitude":-46.62,"latitude":-23.54},"servicePortId":"%s"}"""
                .formatted(number, number, portId), 201);
    }
}