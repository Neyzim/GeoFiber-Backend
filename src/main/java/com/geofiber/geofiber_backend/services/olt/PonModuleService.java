package com.geofiber.geofiber_backend.services.olt;

import com.geofiber.geofiber_backend.dto.olt.PonModuleRequest;
import com.geofiber.geofiber_backend.dto.olt.PonModuleResponse;
import com.geofiber.geofiber_backend.entities.olt.PonModuleEntity;
import com.geofiber.geofiber_backend.entities.tenant.TenantEntity;
import com.geofiber.geofiber_backend.enums.olt.PonBudgetClassEnum;
import com.geofiber.geofiber_backend.enums.olt.PonTechnologyEnum;
import com.geofiber.geofiber_backend.repositories.olt.OltPortRepository;
import com.geofiber.geofiber_backend.repositories.olt.PonModuleRepository;
import com.geofiber.geofiber_backend.repositories.tenant.TenantRepository;
import com.geofiber.geofiber_backend.security.TenantContext;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

import static com.geofiber.geofiber_backend.services.common.ServiceErrors.badRequest;
import static com.geofiber.geofiber_backend.services.common.ServiceErrors.conflict;
import static com.geofiber.geofiber_backend.services.common.ServiceErrors.notFound;

/**
 * Catálogo de módulos da porta PON do provedor (RN-49). Na primeira leitura, nasce com as classes
 * genéricas (valores de referência: potência mínima da classe e sensibilidade da ONU da mesma classe).
 */
@Service
@Transactional
public class PonModuleService {
    /** Nome, tecnologia, classe, potência mínima (dBm) e sensibilidade da ONU (dBm). */
    private record Generic(String name, PonBudgetClassEnum budgetClass, double txPowerDbm, double onuSensitivityDbm) {
    }

    static final List<Generic> GENERIC = List.of(
        new Generic("GPON B+", PonBudgetClassEnum.B_PLUS, 1.5, -27),
        new Generic("GPON C+", PonBudgetClassEnum.C_PLUS, 3, -30),
        new Generic("GPON C++", PonBudgetClassEnum.C_PLUS_PLUS, 6, -30),
        new Generic("XGS-PON N1", PonBudgetClassEnum.N1, 2, -28),
        new Generic("XGS-PON N2", PonBudgetClassEnum.N2, 4, -28),
        new Generic("XGS-PON E1", PonBudgetClassEnum.E1, 6, -28));

    private final PonModuleRepository modules;
    private final OltPortRepository ports;
    private final TenantRepository tenants;

    public PonModuleService(PonModuleRepository modules, OltPortRepository ports, TenantRepository tenants) {
        this.modules = modules;
        this.ports = ports;
        this.tenants = tenants;
    }

    /** O catálogo, com quantas portas usam cada módulo; semeia as classes genéricas uma vez por provedor. */
    public List<PonModuleResponse> list() {
        seedOnce();
        Map<UUID, Long> usage = ports.countByPonModule().stream()
            .collect(Collectors.toMap(row -> (UUID) row[0], row -> (Long) row[1]));
        return modules.findAllByOrderByTechnologyAscTxPowerDbmAscNameAsc().stream()
            .map(module -> toResponse(module, usage.getOrDefault(module.getId(), 0L)))
            .toList();
    }

    public PonModuleResponse create(PonModuleRequest request) {
        seedOnce();
        if (modules.existsByNameIgnoreCase(request.name().trim())) {
            throw conflict("A PON module with this name already exists");
        }
        PonModuleEntity module = new PonModuleEntity();
        apply(module, request);
        modules.saveAndFlush(module);
        return toResponse(module, 0);
    }

    public PonModuleResponse update(UUID id, PonModuleRequest request) {
        PonModuleEntity module = get(id);
        if (modules.existsByNameIgnoreCaseAndIdNot(request.name().trim(), id)) {
            throw conflict("A PON module with this name already exists");
        }
        apply(module, request);
        modules.flush();
        return toResponse(module, ports.countByPonModule_Id(id));
    }

    public void delete(UUID id) {
        PonModuleEntity module = get(id);
        if (ports.countByPonModule_Id(id) > 0) {
            throw conflict("PON module is in use");
        }
        modules.delete(module);
    }

    /** Módulo do provedor da requisição; de outro provedor (ou inexistente), 404. */
    @Transactional(readOnly = true)
    public PonModuleEntity get(UUID id) {
        return modules.findById(id).orElseThrow(notFound("PON module"));
    }

    private void apply(PonModuleEntity module, PonModuleRequest request) {
        if (request.budgetClass().getTechnology() != request.technology()) {
            throw badRequest("The class does not belong to the technology");
        }
        module.setName(request.name().trim());
        module.setTechnology(request.technology());
        module.setBudgetClass(request.budgetClass());
        module.setTxPowerDbm(request.txPowerDbm());
        module.setOnuSensitivityDbm(request.onuSensitivityDbm());
    }

    /** Classes genéricas na primeira vez; trava o provedor para duas leituras simultâneas não semearem duas vezes. */
    private void seedOnce() {
        UUID tenantId = TenantContext.current().orElseThrow(notFound("Tenant"));
        TenantEntity tenant = tenants.findByIdForUpdate(tenantId).orElseThrow(notFound("Tenant"));
        if (tenant.isPonModulesSeeded()) {
            return;
        }
        for (Generic generic : GENERIC) {
            if (modules.existsByNameIgnoreCase(generic.name())) {
                continue;
            }
            PonModuleEntity module = new PonModuleEntity();
            module.setName(generic.name());
            module.setTechnology(generic.budgetClass().getTechnology());
            module.setBudgetClass(generic.budgetClass());
            module.setTxPowerDbm(generic.txPowerDbm());
            module.setOnuSensitivityDbm(generic.onuSensitivityDbm());
            modules.save(module);
        }
        tenant.setPonModulesSeeded(true);
        modules.flush();
    }

    private static PonModuleResponse toResponse(PonModuleEntity module, long portCount) {
        return new PonModuleResponse(module.getId(), module.getName(), module.getTechnology(), module.getBudgetClass(),
            module.getTxPowerDbm(), module.getOnuSensitivityDbm(), (int) portCount);
    }
}
