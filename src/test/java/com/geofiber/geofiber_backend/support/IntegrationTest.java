package com.geofiber.geofiber_backend.support;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import com.geofiber.geofiber_backend.enums.user.UserRoleEnum;
import com.geofiber.geofiber_backend.security.JwtService;
import com.geofiber.geofiber_backend.security.LoginAttemptLimiter;
import com.geofiber.geofiber_backend.services.auth.UserService;
import com.geofiber.geofiber_backend.services.demo.DemoSessionLimiter;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;
import java.util.UUID;

/** Base dos testes de integração: PostGIS real em container, MockMvc e banco limpo a cada teste. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(PostgisContainerConfig.class)
@TestPropertySource(properties = {
    "geofiber.bootstrap.admin.email=admin@teste.com",
    "geofiber.bootstrap.admin.password=senha-de-teste-123",
    "geofiber.security.jwt-secret=segredo-de-teste-com-mais-de-trinta-e-dois-bytes",
    "API_DOCS_ENABLED=true",
    "geofiber.demo.enabled=true"
})
public abstract class IntegrationTest {
    @Autowired
    protected MockMvc mvc;

    @Autowired
    protected JdbcTemplate jdbc;

    @Autowired
    private UserService userService;

    @Autowired
    private JwtService jwtService;

    @Autowired
    private LoginAttemptLimiter loginAttemptLimiter;

    @Autowired
    private DemoSessionLimiter demoSessionLimiter;

    /** Token de um administrador criado para cada teste; o banco é limpo depois, então recriamos sempre. */
    protected String token;

    protected NetworkFixtures fx;

    /** Provedor do usuário {@link #token}. */
    protected UUID tenantId;

    /** Usuário administrador do {@link #token}. */
    protected UUID adminId;

    @BeforeEach
    void createFixtures() {
        // O limite de tentativas de login vive no contexto compartilhado entre os testes.
        loginAttemptLimiter.clear();
        demoSessionLimiter.clear();
        tenantId = newTenant("Provedor de teste");
        adminId = newUser("Administradora de teste", "admin-teste@teste.com",
            "senha-admin-teste-123", tenantId, UserRoleEnum.ADMIN);
        token = tokenFor(adminId, tenantId, UserRoleEnum.ADMIN);
        fx = new NetworkFixtures(mvc, token);
    }

    /** Cria um provedor STANDARD ativo e devolve o id. */
    protected UUID newTenant(String name) {
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO tenant (id, name, kind, active) VALUES (?, ?, 'STANDARD', true)", id, name);
        return id;
    }

    /** Cria um usuário com vínculo ativo no provedor e devolve o id. */
    protected UUID newUser(String name, String email, String password, UUID tenant, UserRoleEnum role) {
        UUID userId = userService.create(name, email, password).getId();
        addMembership(userId, tenant, role);
        return userId;
    }

    protected UUID newUser(String email, UUID tenant, UserRoleEnum role) {
        return newUser("Usuário " + email, email, "senha-de-teste-123", tenant, role);
    }

    protected void addMembership(UUID userId, UUID tenant, UserRoleEnum role) {
        jdbc.update("INSERT INTO tenant_membership (id, user_id, tenant_id, role, active) VALUES (?, ?, ?, ?, true)",
            UUID.randomUUID(), userId, tenant, role.name());
    }

    /** Atalhos de rede agindo como o usuário no provedor indicado. */
    protected NetworkFixtures fixturesFor(UUID userId, UUID tenant) {
        return new NetworkFixtures(mvc, tokenFor(userId, tenant, UserRoleEnum.ADMIN));
    }

    /** Access token do usuário no provedor (sem ser dono da plataforma). */
    protected String tokenFor(UUID userId, UUID tenant, UserRoleEnum role) {
        return jwtService.issue(userId, tenant, role, false);
    }

    @AfterEach
    void cleanDatabase() {
        List<String> tables = jdbc.queryForList(
            "SELECT tablename FROM pg_tables WHERE schemaname = 'public' "
                + "AND tablename NOT IN ('flyway_schema_history', 'spatial_ref_sys')",
            String.class);
        if (!tables.isEmpty()) {
            jdbc.execute("TRUNCATE TABLE " + String.join(", ", tables) + " CASCADE");
        }
    }
}
