package com.geofiber.geofiber_backend.dto.impact;

import com.geofiber.geofiber_backend.dto.geo.CoordinateDto;
import com.geofiber.geofiber_backend.enums.impact.ImpactTargetKindEnum;

import java.util.List;
import java.util.UUID;

/**
 * Clientes que dependem de um cabo, caixa, OLT ou porta PON, com as caixas e OLTs do caminho deles e os
 * cabos que ficam entre o alvo e os clientes ({@code cables}, sem o próprio cabo alvo).
 * {@code totals} é exato mesmo quando {@code boxes} foi cortado em {@code MAX_LISTED_CUSTOMERS}.
 */
public record ImpactResponse(
    ImpactTarget target,
    ImpactTotals totals,
    List<ImpactBox> boxes,
    List<ImpactOlt> olts,
    List<ImpactCable> cables,
    boolean truncated
) {
    public record ImpactTarget(ImpactTargetKindEnum kind, UUID id, String label, List<CoordinateDto> coordinates) {
    }

    public record ImpactTotals(int customers, int boxes, int olts, int cables) {
    }

    public record ImpactBox(UUID id, String label, List<CoordinateDto> coordinates, List<ImpactCustomer> customers) {
    }

    public record ImpactCustomer(UUID id, String name, List<CoordinateDto> coordinates) {
    }

    public record ImpactOlt(UUID id, String label, List<CoordinateDto> coordinates) {
    }

    public record ImpactCable(UUID id, String label, List<CoordinateDto> coordinates) {
    }
}
