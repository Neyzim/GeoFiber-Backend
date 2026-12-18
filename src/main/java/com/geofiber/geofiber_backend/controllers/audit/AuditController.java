package com.geofiber.geofiber_backend.controllers.audit;

import com.geofiber.geofiber_backend.dto.audit.AuditDetailResponse;
import com.geofiber.geofiber_backend.dto.audit.AuditPageResponse;
import com.geofiber.geofiber_backend.enums.audit.AuditActionEnum;
import com.geofiber.geofiber_backend.enums.audit.AuditKindEnum;
import com.geofiber.geofiber_backend.security.CurrentUserProvider;
import com.geofiber.geofiber_backend.services.audit.AuditQuery;
import com.geofiber.geofiber_backend.services.audit.AuditService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.OffsetDateTime;
import java.util.UUID;

/** Histórico de alterações do provedor da sessão. Só administradores; entrada de outro provedor responde 404. */
@RestController
@RequestMapping("/api/v1/audit")
@PreAuthorize("hasRole('ADMIN')")
@Tag(name = "Histórico", description = "Quem mudou o quê na rede e quando. Uma entrada por ação. Só administradores.")
public class AuditController {
    private final AuditService auditService;
    private final CurrentUserProvider currentUser;

    public AuditController(AuditService auditService, CurrentUserProvider currentUser) {
        this.auditService = auditService;
        this.currentUser = currentUser;
    }

    @GetMapping
    @Operation(summary = "Lista as entradas do histórico",
        description = "Mais recentes primeiro, uma por ação, com o item principal (o de maior nível alterado) e "
            + "quantos itens desse tipo mudaram. Filtros opcionais; action e kind valem para o item principal.")
    public AuditPageResponse list(
        @Parameter(description = "Página, a partir de 0") @RequestParam(defaultValue = "0") @Min(0) int page,
        @Parameter(description = "Entradas por página, de 1 a 100") @RequestParam(defaultValue = "30") @Min(1) @Max(100) int size,
        @Parameter(description = "A partir deste instante (inclusive), ISO 8601")
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime from,
        @Parameter(description = "Antes deste instante (exclusive), ISO 8601")
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime to,
        @Parameter(description = "Só as ações deste usuário") @RequestParam(required = false) UUID userId,
        @Parameter(description = "Ação do item principal") @RequestParam(required = false) AuditActionEnum action,
        @Parameter(description = "Tipo do item principal") @RequestParam(required = false) AuditKindEnum kind,
        @Parameter(description = "Parte do nome de qualquer item da entrada, sem diferença de acento nem de maiúsculas")
        @RequestParam(required = false) String q,
        @Parameter(description = "Entradas que mexeram neste item ou em algo dentro dele (cabo: tubos, fibras e pontas)")
        @RequestParam(required = false) UUID itemId
    ) {
        return auditService.list(currentUser.current().tenantId(),
            new AuditQuery(page, size, from, to, userId, action, kind, q, itemId));
    }

    @GetMapping("/{id}")
    @Operation(summary = "Detalha uma entrada do histórico",
        description = "Todos os itens que a ação alterou, com o pai de cada um, os campos antes e depois e a geometria.")
    public AuditDetailResponse get(@PathVariable String id) {
        return auditService.get(currentUser.current().tenantId(), id);
    }
}
