package com.geofiber.geofiber_backend.tenant;

import com.geofiber.geofiber_backend.enums.user.UserRoleEnum;
import com.geofiber.geofiber_backend.security.JwtService;
import com.geofiber.geofiber_backend.support.IntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.ResultActions;

import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** O provedor do token só vale enquanto o vínculo e o provedor estão ativos. */
class TenantTokenIT extends IntegrationTest {

    @Autowired
    private JwtService jwtService;

    private UUID member;
    private String memberToken;

    @BeforeEach
    void member() {
        member = newUser("membro-tenant@teste.com", tenantId, UserRoleEnum.MEMBER);
        memberToken = tokenFor(member, tenantId, UserRoleEnum.MEMBER);
    }

    @Test
    void activeMembershipAuthenticates() throws Exception {
        olts(memberToken).andExpect(status().isOk());
    }

    @Test
    void deactivatedMembershipIsRejectedImmediately() throws Exception {
        jdbc.update("UPDATE tenant_membership SET active = false WHERE user_id = ?", member);

        olts(memberToken).andExpect(status().isUnauthorized());
    }

    @Test
    void deactivatedTenantIsRejected() throws Exception {
        jdbc.update("UPDATE tenant SET active = false WHERE id = ?", tenantId);

        olts(memberToken).andExpect(status().isUnauthorized());
    }

    @Test
    void expiredSandboxIsRejected() throws Exception {
        UUID sandbox = UUID.randomUUID();
        jdbc.update("INSERT INTO tenant (id, name, kind, active, expires_at) "
            + "VALUES (?, 'Demonstração', 'SANDBOX', true, now() - interval '1 hour')", sandbox);
        addMembership(member, sandbox, UserRoleEnum.ADMIN);

        olts(tokenFor(member, sandbox, UserRoleEnum.ADMIN)).andExpect(status().isUnauthorized());
    }

    @Test
    void tokenForTenantWithoutMembershipIsRejected() throws Exception {
        UUID other = newTenant("Outro provedor");

        olts(tokenFor(member, other, UserRoleEnum.ADMIN)).andExpect(status().isUnauthorized());
    }

    @Test
    void platformTokenCannotReachNetwork() throws Exception {
        jdbc.update("UPDATE app_user SET platform_admin = true WHERE id = ?", member);

        olts(jwtService.issue(member, null, null, true)).andExpect(status().isForbidden());
    }

    private ResultActions olts(String token) throws Exception {
        return mvc.perform(get("/api/v1/olts").header("Authorization", "Bearer " + token));
    }
}
