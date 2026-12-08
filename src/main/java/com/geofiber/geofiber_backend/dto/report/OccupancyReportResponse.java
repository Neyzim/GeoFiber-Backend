package com.geofiber.geofiber_backend.dto.report;

import com.geofiber.geofiber_backend.dto.geo.CoordinateDto;
import com.geofiber.geofiber_backend.enums.PortStatusEnum;

import java.util.List;
import java.util.UUID;

/**
 * Ocupação da rede para o relatório em planilha (RT-21): cada porta PON com os clientes que ela
 * atende e cada CTO com as portas de atendimento livres e ocupadas. A posição de OLT e CTO vem junto
 * para o front filtrar pela área do mapa.
 */
public record OccupancyReportResponse(List<OltPortRow> oltPorts, List<CtoRow> ctos) {
    public record OltPortRow(UUID oltId, String oltName, CoordinateDto location, int slotNumber, int portNumber,
                             PortStatusEnum status, int customers) {
    }

    /** {@code unavailable}: reservadas ou com defeito, sem cliente. */
    public record CtoRow(UUID boxId, String boxName, CoordinateDto location, int ports, int occupied, int free,
                         int unavailable) {
    }
}
