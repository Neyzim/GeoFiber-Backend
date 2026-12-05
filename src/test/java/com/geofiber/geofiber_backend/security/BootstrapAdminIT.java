package com.geofiber.geofiber_backend.security;

import com.geofiber.geofiber_backend.services.auth.BootstrapAdminRunner;
import com.geofiber.geofiber_backend.services.auth.UserService;
import com.geofiber.geofiber_backend.support.IntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BootstrapAdminIT extends IntegrationTest {
    private static final String ADMIN_EMAIL = "admin@teste.com";
    private static final String ADMIN_PASSWORD = "senha-de-teste-123";

    @Autowired
    private BootstrapAdminRunner runner;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private UserService userService;

    @Test
    void bootstrapCreatesAdminWhenNoUsersAndStoresHashedPassword() throws Exception {
        jdbc.execute("TRUNCATE app_user CASCADE");

        runner.run(null);

        assertEquals(Boolean.TRUE, jdbc.queryForObject("SELECT platform_admin FROM app_user WHERE email = ?", Boolean.class, ADMIN_EMAIL));
        assertEquals("ADMIN", jdbc.queryForObject("SELECT m.role FROM tenant_membership m JOIN app_user u ON u.id = m.user_id "
            + "WHERE u.email = ? AND m.tenant_id = '7e9a4c1e-0d6b-4c7f-9a51-3f2a1b000001'", String.class, ADMIN_EMAIL));
        String stored = jdbc.queryForObject("SELECT password_hash FROM app_user WHERE email = ?", String.class, ADMIN_EMAIL);
        assertNotEquals(ADMIN_PASSWORD, stored);
        assertTrue(passwordEncoder.matches(ADMIN_PASSWORD, stored));
    }

    @Test
    void legacyRowsAreAdoptedByBootstrapAdmin() {
        jdbc.execute("TRUNCATE app_user CASCADE");
        jdbc.update("INSERT INTO tenant (id, name) VALUES ('7e9a4c1e-0d6b-4c7f-9a51-3f2a1b000001', 'Provedor principal') ON CONFLICT DO NOTHING");
        jdbc.update("INSERT INTO network_olt (id, name, usage_status, geom, tenant_id) VALUES (?, 'OLT-antiga', 'PLANNED', "
            + "ST_SetSRID(ST_MakePoint(-46.6, -23.5), 4326), '7e9a4c1e-0d6b-4c7f-9a51-3f2a1b000001')", UUID.randomUUID());

        runner.run(null);

        UUID admin = jdbc.queryForObject("SELECT id FROM app_user WHERE email = ?", UUID.class, ADMIN_EMAIL);
        UUID owner = jdbc.queryForObject("SELECT created_by FROM network_olt WHERE name = 'OLT-antiga'", UUID.class);
        assertEquals(admin, owner);
    }

    @Test
    void missingBootstrapConfigFailsWhenThereAreNoUsers() {
        jdbc.execute("TRUNCATE app_user CASCADE");
        BootstrapAdminRunner unconfigured = new BootstrapAdminRunner(userService, "", "", "Administrador");

        IllegalStateException error = assertThrows(IllegalStateException.class, () -> unconfigured.run(null));
        assertTrue(error.getMessage().contains("ADMIN_EMAIL"));
    }
}
