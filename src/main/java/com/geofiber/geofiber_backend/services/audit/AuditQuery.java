package com.geofiber.geofiber_backend.services.audit;

import com.geofiber.geofiber_backend.enums.audit.AuditActionEnum;
import com.geofiber.geofiber_backend.enums.audit.AuditKindEnum;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * Filtros e página da lista do histórico; todo filtro é opcional (nulo = sem filtro).
 * {@code from} inclui, {@code to} exclui; {@code action} e {@code kind} valem para o item principal.
 */
public record AuditQuery(int page, int size, OffsetDateTime from, OffsetDateTime to, UUID userId,
                         AuditActionEnum action, AuditKindEnum kind, String q, UUID itemId) {
}
