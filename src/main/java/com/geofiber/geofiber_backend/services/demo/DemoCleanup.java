package com.geofiber.geofiber_backend.services.demo;

import com.geofiber.geofiber_backend.entities.tenant.TenantEntity;
import com.geofiber.geofiber_backend.entities.tenant.TenantMembershipEntity;
import com.geofiber.geofiber_backend.entities.user.AppUserEntity;
import com.geofiber.geofiber_backend.enums.tenant.TenantKindEnum;
import com.geofiber.geofiber_backend.repositories.tenant.TenantMembershipRepository;
import com.geofiber.geofiber_backend.repositories.tenant.TenantRepository;
import com.geofiber.geofiber_backend.repositories.user.AppUserRepository;
import com.geofiber.geofiber_backend.services.audit.AuditSwitch;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Lazy;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Apaga provedores de demonstração. A rede, os vínculos e os refresh tokens saem pelo
 * {@code ON DELETE CASCADE} do banco; os usuários que só estavam neste provedor saem em seguida.
 */
@Component
public class DemoCleanup {
    private static final Logger log = LoggerFactory.getLogger(DemoCleanup.class);

    private final TenantRepository tenants;
    private final TenantMembershipRepository memberships;
    private final AppUserRepository users;
    private final DemoCleanup self;
    private final AuditSwitch audit;

    public DemoCleanup(TenantRepository tenants, TenantMembershipRepository memberships, AppUserRepository users,
                       AuditSwitch audit, @Lazy DemoCleanup self) {
        this.self = self;
        this.audit = audit;
        this.tenants = tenants;
        this.memberships = memberships;
        this.users = users;
    }

    /**
     * Apaga todos os sandboxes vencidos, um por transação (pelo proxy). Uma falha é registrada e não
     * impede os outros; devolve quantos foram apagados. Sem {@code @Transactional} de propósito.
     */
    @Scheduled(fixedDelayString = "PT1H", initialDelayString = "PT5M")
    public int purgeExpired() {
        int removed = 0;
        for (TenantEntity tenant : tenants.findByKindAndExpiresAtLessThanEqual(TenantKindEnum.SANDBOX, Instant.now())) {
            try {
                self.remove(tenant.getId());
                removed++;
            } catch (RuntimeException failure) {
                log.warn("Não foi possível apagar a demonstração {}", tenant.getId(), failure);
            }
        }
        return removed;
    }

    /**
     * Apaga o sandbox e os usuários sem vínculo com nenhum outro provedor (dono da plataforma nunca).
     * Provedor inexistente: nada a fazer. Provedor que não é sandbox: {@link IllegalStateException}.
     * Fora do histórico de alterações: o provedor some junto com ele.
     */
    @Transactional
    public void remove(UUID tenantId) {
        audit.offForCurrentTransaction();
        TenantEntity tenant = tenants.findById(tenantId).orElse(null);
        if (tenant == null) {
            return;
        }
        if (tenant.getKind() != TenantKindEnum.SANDBOX) {
            throw new IllegalStateException("Só provedor de demonstração pode ser apagado: " + tenantId);
        }
        List<UUID> onlyHere = memberships.findByTenantIdOrderByUserNameAsc(tenantId).stream()
            .map(TenantMembershipEntity::getUser)
            .filter(user -> !user.isPlatformAdmin())
            .filter(user -> memberships.countByUserIdAndTenantIdNot(user.getId(), tenantId) == 0)
            .map(AppUserEntity::getId)
            .toList();
        tenants.deleteAllByIdInBatch(List.of(tenantId));
        if (!onlyHere.isEmpty()) {
            users.deleteAllByIdInBatch(onlyHere);
        }
    }
}
