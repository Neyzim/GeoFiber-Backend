package com.geofiber.geofiber_backend.tenant;

import com.geofiber.geofiber_backend.support.IntegrationTest;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Atualizar um banco que já tem rede (V10 → atual). Os outros testes migram um banco vazio, onde
 * os UPDATEs da V11 não tocam linha nenhuma e os triggers adiados de fibra nunca disparam.
 */
class TenantMigrationUpgradeIT extends IntegrationTest {
    private static final String INITIAL_TENANT = "7e9a4c1e-0d6b-4c7f-9a51-3f2a1b000001";

    @Autowired
    private PostgreSQLContainer container;

    private final String database = "upgrade_" + UUID.randomUUID().toString().replace("-", "");

    @Test
    void upgradesNetworkWithFibersToInitialTenant() throws Exception {
        jdbc.execute("CREATE DATABASE " + database);
        String url = container.getJdbcUrl().replaceFirst("/[^/?]+(\\?|$)", "/" + database + "$1");

        flyway(url, "10").migrate();
        try (Connection connection = open(url); Statement sql = connection.createStatement()) {
            connection.setAutoCommit(false);
            sql.execute("INSERT INTO network_cable (id, name, usage_status, cable_role, fiber_capacity, geom) VALUES "
                + "('00000000-0000-0000-0000-00000000c001', 'CABO-01', 'PLANNED', 'DISTRIBUTION', 1, "
                + "ST_GeomFromText('LINESTRING(-38.5 -3.7, -38.6 -3.8)', 4326))");
            sql.execute("INSERT INTO loose_tube (id, cable_id, tube_number, capacity, color) VALUES "
                + "('00000000-0000-0000-0000-00000000a001', '00000000-0000-0000-0000-00000000c001', 1, 1, 'GREEN')");
            sql.execute("INSERT INTO fiber (id, cable_id, tube_id, number_in_tube, absolute_number, color) VALUES "
                + "('00000000-0000-0000-0000-00000000f001', '00000000-0000-0000-0000-00000000c001', "
                + "'00000000-0000-0000-0000-00000000a001', 1, 1, 'GREEN')");
            sql.execute("INSERT INTO fiber_termination (id, fiber_id, end_code) VALUES "
                + "(gen_random_uuid(), '00000000-0000-0000-0000-00000000f001', 'A'), "
                + "(gen_random_uuid(), '00000000-0000-0000-0000-00000000f001', 'B')");
            connection.commit();
        }

        flyway(url, "latest").migrate();

        try (Connection connection = open(url); Statement sql = connection.createStatement();
             ResultSet rows = sql.executeQuery("SELECT tenant_id::text FROM fiber")) {
            rows.next();
            assertEquals(INITIAL_TENANT, rows.getString(1));
        }
    }

    @AfterEach
    void dropDatabase() {
        jdbc.execute("DROP DATABASE IF EXISTS " + database + " WITH (FORCE)");
    }

    private Flyway flyway(String url, String target) {
        return Flyway.configure()
            .dataSource(url, container.getUsername(), container.getPassword())
            .locations("classpath:db/migration")
            .target(target)
            .load();
    }

    private Connection open(String url) throws Exception {
        return DriverManager.getConnection(url, container.getUsername(), container.getPassword());
    }
}
