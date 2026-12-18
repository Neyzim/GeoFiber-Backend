package com.geofiber.geofiber_backend.services.report;

import com.geofiber.geofiber_backend.dto.report.OccupancyReportResponse;
import com.geofiber.geofiber_backend.dto.report.OccupancyReportResponse.CtoRow;
import com.geofiber.geofiber_backend.dto.report.OccupancyReportResponse.OltPortRow;
import com.geofiber.geofiber_backend.entities.box.BoxAssetEntity;
import com.geofiber.geofiber_backend.entities.customer.CustomerEntity;
import com.geofiber.geofiber_backend.entities.olt.OltPortEntity;
import com.geofiber.geofiber_backend.entities.serviceport.ServicePortEntity;
import com.geofiber.geofiber_backend.enums.PortStatusEnum;
import com.geofiber.geofiber_backend.enums.box.BoxTypeEnum;
import com.geofiber.geofiber_backend.enums.customer.CustomerStatusEnum;
import com.geofiber.geofiber_backend.repositories.customer.CustomerRepository;
import com.geofiber.geofiber_backend.repositories.olt.OltPortRepository;
import com.geofiber.geofiber_backend.repositories.serviceport.ServicePortRepository;
import com.geofiber.geofiber_backend.services.geo.GeometryMapper;
import com.geofiber.geofiber_backend.services.impact.ImpactService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/** Relatórios para planilha. Só leitura; a ocupação refaz o caminho de cada cliente (como o impacto). */
@Service
@Transactional(readOnly = true)
public class ReportService {
    private static final Comparator<OltPortEntity> BY_PORT =
        Comparator.comparing((OltPortEntity port) -> port.getOlt().getName())
            .thenComparing(port -> port.getOlt().getId())
            .thenComparing(OltPortEntity::getSlotNumber)
            .thenComparing(OltPortEntity::getPortNumber);

    private final OltPortRepository oltPorts;
    private final ServicePortRepository servicePorts;
    private final CustomerRepository customers;
    private final ImpactService impact;

    public ReportService(OltPortRepository oltPorts, ServicePortRepository servicePorts,
                         CustomerRepository customers, ImpactService impact) {
        this.oltPorts = oltPorts;
        this.servicePorts = servicePorts;
        this.customers = customers;
        this.impact = impact;
    }

    public OccupancyReportResponse occupancy() {
        Map<UUID, Long> perPort = impact.customersPerOltPort();
        List<OltPortRow> portRows = oltPorts.findAll().stream()
            .sorted(BY_PORT)
            .map(port -> new OltPortRow(port.getOlt().getId(), port.getOlt().getName(),
                GeometryMapper.fromPoint(port.getOlt().getLocation()), port.getSlotNumber(), port.getPortNumber(),
                port.getStatus(), perPort.getOrDefault(port.getId(), 0L).intValue()))
            .toList();

        Set<UUID> withCustomer = customers.findAllByStatusNotAndServicePortIsNotNull(CustomerStatusEnum.CANCELLED)
            .stream()
            .map(CustomerEntity::getServicePort)
            .map(ServicePortEntity::getId)
            .collect(Collectors.toSet());
        Map<UUID, List<ServicePortEntity>> byBox = servicePorts.findAll().stream()
            .filter(port -> port.getBox().getType() == BoxTypeEnum.CTO)
            .collect(Collectors.groupingBy(port -> port.getBox().getId()));
        List<CtoRow> ctoRows = byBox.values().stream()
            .map(ports -> ctoRow(ports.get(0).getBox(), ports, withCustomer))
            .sorted(Comparator.comparing(CtoRow::boxName).thenComparing(CtoRow::boxId))
            .toList();
        return new OccupancyReportResponse(portRows, ctoRows);
    }

    private static CtoRow ctoRow(BoxAssetEntity box, List<ServicePortEntity> ports, Set<UUID> withCustomer) {
        int occupied = 0;
        int unavailable = 0;
        for (ServicePortEntity port : ports) {
            if (withCustomer.contains(port.getId()) || port.getStatus() == PortStatusEnum.OCCUPIED) {
                occupied++;
            } else if (port.getStatus() == PortStatusEnum.RESERVED || port.getStatus() == PortStatusEnum.FAULTY) {
                unavailable++;
            }
        }
        return new CtoRow(box.getId(), box.getName(), GeometryMapper.fromPoint(box.getLocation()), ports.size(),
            occupied, ports.size() - occupied - unavailable, unavailable);
    }
}
