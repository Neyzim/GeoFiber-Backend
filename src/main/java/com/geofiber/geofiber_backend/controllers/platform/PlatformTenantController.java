package com.geofiber.geofiber_backend.controllers.platform;

import com.geofiber.geofiber_backend.dto.platform.CreateTenantRequest;
import com.geofiber.geofiber_backend.dto.platform.TenantAdminResponse;
import com.geofiber.geofiber_backend.dto.platform.UpdateTenantRequest;
import com.geofiber.geofiber_backend.enums.tenant.TenantKindEnum;
import com.geofiber.geofiber_backend.services.tenant.TenantService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/** Gestão de provedores. Só o dono da plataforma ({@code ROLE_PLATFORM}, ver SecurityConfig). */
@RestController
@RequestMapping("/api/v1/platform/tenants")
@Tag(name = "Plataforma", description = "Provedores: criar com o primeiro administrador, renomear, ativar e desativar. "
    + "Só o dono da plataforma; não dá acesso à rede dos provedores.")
public class PlatformTenantController {
    private final TenantService tenants;

    public PlatformTenantController(TenantService tenants) {
        this.tenants = tenants;
    }

    @GetMapping
    @Operation(summary = "Lista os provedores", description = "Por nome, com quantidade de membros e de elementos.")
    public List<TenantAdminResponse> list() {
        return tenants.list();
    }

    @PostMapping
    @Operation(summary = "Cria um provedor",
        description = "Com o primeiro administrador. E-mail que já tem conta só ganha o vínculo (senha não muda).")
    public ResponseEntity<TenantAdminResponse> create(@Valid @RequestBody CreateTenantRequest request) {
        var tenant = tenants.create(request.name(), TenantKindEnum.STANDARD, null, request.admin());
        return ResponseEntity.status(HttpStatus.CREATED).body(tenants.summary(tenant));
    }

    @GetMapping("/{id}")
    @Operation(summary = "Resumo de um provedor", description = "Nome, situação e contagens. Sem dados da rede.")
    public TenantAdminResponse get(@PathVariable UUID id) {
        return tenants.summary(tenants.get(id));
    }

    @PatchMapping("/{id}")
    @Operation(summary = "Renomeia, ativa ou desativa",
        description = "Provedor desativado: os membros perdem o acesso na próxima requisição e não entram mais nele.")
    public TenantAdminResponse update(@PathVariable UUID id, @Valid @RequestBody UpdateTenantRequest request) {
        return tenants.summary(tenants.update(id, request.name(), request.active()));
    }
}
