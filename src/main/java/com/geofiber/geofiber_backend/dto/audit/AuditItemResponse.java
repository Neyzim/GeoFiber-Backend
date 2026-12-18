package com.geofiber.geofiber_backend.dto.audit;

import com.geofiber.geofiber_backend.enums.audit.AuditActionEnum;
import com.geofiber.geofiber_backend.enums.audit.AuditKindEnum;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.Map;
import java.util.UUID;

/** Um item alterado numa entrada do histórico, com o estado antes e depois. */
public record AuditItemResponse(
    AuditKindEnum kind,
    UUID id,
    String label,
    AuditActionEnum action,
    @Schema(description = "Pai do item (tubo → cabo, fibra → tubo, ponta → fibra, porta → OLT/caixa/splitter…); nulo se não tem")
    UUID parentId,
    @Schema(description = "Campos do item antes da alteração, com o nome do campo na API do recurso (type, role, direction, end…); "
        + "campos sem equivalente na API, com o nome da coluna em camelCase. Sem provedor, autor, carimbo nem "
        + "geometria. Nulo na criação")
    Map<String, Object> before,
    @Schema(description = "Campos do item depois da alteração, no mesmo formato de before; nulo na exclusão")
    Map<String, Object> after,
    @Schema(description = "Geometria GeoJSON (antes, na exclusão; depois, nos outros casos); nulo se o item não tem")
    Map<String, Object> geometry,
    @Schema(description = "Geometria GeoJSON de antes da alteração, só quando a posição ou o traçado mudou numa "
        + "edição; nulo nos outros casos")
    Map<String, Object> geometryBefore
) {
}
