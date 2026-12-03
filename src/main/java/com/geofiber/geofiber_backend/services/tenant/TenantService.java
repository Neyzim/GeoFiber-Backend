package com.geofiber.geofiber_backend.services.tenant;

import com.geofiber.geofiber_backend.dto.platform.CreateTenantRequest;
import com.geofiber.geofiber_backend.dto.platform.TenantAdminResponse;
import com.geofiber.geofiber_backend.entities.tenant.TenantEntity;
import com.geofiber.geofiber_backend.enums.tenant.TenantKindEnum;
import com.geofiber.geofiber_backend.enums.user.UserRoleEnum;
import com.geofiber.geofiber_backend.repositories.box.BoxRepository;
import com.geofiber.geofiber_backend.repositories.cable.CableRepository;
import com.geofiber.geofiber_backend.repositories.customer.CustomerRepository;
import com.geofiber.geofiber_backend.repositories.olt.OltRepository;
import com.geofiber.geofiber_backend.repositories.tenant.TenantMembershipRepository;
import com.geofiber.geofiber_backend.repositories.tenant.TenantRepository;
import com.geofiber.geofiber_backend.security.TenantContext;
import com.geofiber.geofiber_backend.services.auth.UserService;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static com.geofiber.geofiber_backend.services.common.ServiceErrors.notFound;

/**
 * Provedores, do ponto de vista do dono da plataforma. As contagens de rede rodam como o próprio
 * provedor (cada uma na sua transação), então passam pelo mesmo isolamento de sempre.
 */
@Service
public class TenantService {
    private final TenantRepository tenants;
    private final TenantMembershipRepository memberships;
    private final UserService users;
    private final OltRepository olts;
    private final BoxRepository boxes;
    private final CableRepository cables;
    private final CustomerRepository customers;

    public TenantService(TenantRepository tenants, TenantMembershipRepository memberships, UserService users,
                         OltRepository olts, BoxRepository boxes, CableRepository cables, CustomerRepository customers) {
        this.tenants = tenants;
        this.memberships = memberships;
        this.users = users;
        this.olts = olts;
        this.boxes = boxes;
        this.cables = cables;
        this.customers = customers;
    }

    /** Cria o provedor e o primeiro administrador. Também usado pela demonstração (sandbox). */
    @Transactional
    public TenantEntity create(String name, TenantKindEnum kind, Instant expiresAt, CreateTenantRequest.NewAdmin admin) {
        TenantEntity tenant = new TenantEntity();
        tenant.setName(name.trim());
        tenant.setKind(kind);
        tenant.setExpiresAt(expiresAt);
        tenants.saveAndFlush(tenant);
        users.addMember(tenant.getId(), admin.name(), admin.email(), admin.password(), UserRoleEnum.ADMIN);
        return tenant;
    }

    /** Provedor pelo id; inexistente → 404. */
    @Transactional(readOnly = true)
    public TenantEntity get(UUID id) {
        return tenants.findById(id).orElseThrow(notFound("Tenant"));
    }

    public List<TenantAdminResponse> list() {
        return tenants.findAll(Sort.by("name")).stream().map(this::summary).toList();
    }

    @Transactional
    public TenantEntity update(UUID id, String name, Boolean active) {
        TenantEntity tenant = tenants.findById(id).orElseThrow(notFound("Tenant"));
        if (name != null && !name.isBlank()) {
            tenant.setName(name.trim());
        }
        if (active != null) {
            tenant.setActive(active);
        }
        return tenant;
    }

    public TenantAdminResponse summary(TenantEntity tenant) {
        long elements = TenantContext.callAs(tenant.getId(),
            () -> olts.count() + boxes.count() + cables.count() + customers.count());
        return new TenantAdminResponse(tenant.getId(), tenant.getName(), tenant.getKind(), tenant.isActive(),
            tenant.getCreatedAt(), memberships.countByTenantId(tenant.getId()), elements);
    }
}
