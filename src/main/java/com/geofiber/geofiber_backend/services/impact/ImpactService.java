package com.geofiber.geofiber_backend.services.impact;

import com.geofiber.geofiber_backend.dto.geo.CoordinateDto;
import com.geofiber.geofiber_backend.dto.impact.ImpactResponse;
import com.geofiber.geofiber_backend.dto.impact.ImpactResponse.ImpactBox;
import com.geofiber.geofiber_backend.dto.impact.ImpactResponse.ImpactCable;
import com.geofiber.geofiber_backend.dto.impact.ImpactResponse.ImpactCustomer;
import com.geofiber.geofiber_backend.dto.impact.ImpactResponse.ImpactOlt;
import com.geofiber.geofiber_backend.dto.impact.ImpactResponse.ImpactTarget;
import com.geofiber.geofiber_backend.dto.impact.ImpactResponse.ImpactTotals;
import com.geofiber.geofiber_backend.entities.box.BoxAssetEntity;
import com.geofiber.geofiber_backend.entities.cable.CableAssetEntity;
import com.geofiber.geofiber_backend.entities.customer.CustomerEntity;
import com.geofiber.geofiber_backend.entities.olt.OltAssetEntity;
import com.geofiber.geofiber_backend.entities.olt.OltPortEntity;
import com.geofiber.geofiber_backend.enums.customer.CustomerStatusEnum;
import com.geofiber.geofiber_backend.enums.impact.ImpactTargetKindEnum;
import com.geofiber.geofiber_backend.repositories.box.BoxRepository;
import com.geofiber.geofiber_backend.repositories.cable.CableRepository;
import com.geofiber.geofiber_backend.repositories.customer.CustomerRepository;
import com.geofiber.geofiber_backend.repositories.olt.OltPortRepository;
import com.geofiber.geofiber_backend.repositories.olt.OltRepository;
import com.geofiber.geofiber_backend.services.geo.GeometryMapper;
import com.geofiber.geofiber_backend.services.trace.TraceService;
import com.geofiber.geofiber_backend.services.trace.UpstreamPath;
import org.locationtech.jts.geom.Point;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.IntStream;
import java.util.function.Function;

import static com.geofiber.geofiber_backend.services.common.ServiceErrors.notFound;

/**
 * Impacto de manutenção: quais clientes dependem de um cabo, caixa, OLT ou porta PON, pelo caminho
 * UPSTREAM que o sinal faz até a OLT. Só leitura, sem cache.
 */
@Service
@Transactional(readOnly = true)
public class ImpactService {
    static final int MAX_LISTED_CUSTOMERS = 2000;

    private static final Comparator<CustomerPath> BY_CUSTOMER =
        Comparator.comparing((CustomerPath path) -> path.customer().getName())
            .thenComparing(path -> path.customer().getId());
    private static final Comparator<BoxAssetEntity> BY_BOX =
        Comparator.comparing(BoxAssetEntity::getName).thenComparing(BoxAssetEntity::getId);
    private static final Comparator<OltAssetEntity> BY_OLT =
        Comparator.comparing(OltAssetEntity::getName).thenComparing(OltAssetEntity::getId);
    private static final Comparator<CableAssetEntity> BY_CABLE =
        Comparator.comparing(CableAssetEntity::getName).thenComparing(CableAssetEntity::getId);

    private final CableRepository cables;
    private final BoxRepository boxes;
    private final OltRepository olts;
    private final OltPortRepository oltPorts;
    private final CustomerRepository customers;
    private final TraceService trace;

    public ImpactService(CableRepository cables, BoxRepository boxes, OltRepository olts,
                         OltPortRepository oltPorts, CustomerRepository customers, TraceService trace) {
        this.cables = cables;
        this.boxes = boxes;
        this.olts = olts;
        this.oltPorts = oltPorts;
        this.customers = customers;
        this.trace = trace;
    }

    public ImpactResponse cable(UUID id) {
        CableAssetEntity cable = cables.findById(id).orElseThrow(notFound("Cable"));
        ImpactTarget target = new ImpactTarget(ImpactTargetKindEnum.CABLE, cable.getId(), cable.getName(),
            GeometryMapper.fromLineString(cable.getLocation()));
        List<CustomerPath> affected = loadPaths().stream()
            .filter(path -> path.upstream().cableIds().contains(id))
            .toList();
        return assemble(target, affected, null, null, path -> cablesBelow(path, id));
    }

    public ImpactResponse box(UUID id) {
        BoxAssetEntity box = boxes.findById(id).orElseThrow(notFound("Box"));
        ImpactTarget target = new ImpactTarget(ImpactTargetKindEnum.BOX, box.getId(), box.getName(),
            point(box.getLocation()));
        List<CustomerPath> affected = loadPaths().stream()
            .filter(path -> boxesOf(path).contains(id))
            .toList();
        return assemble(target, affected, id, null, path -> cablesBelow(path, id));
    }

    public ImpactResponse olt(UUID id) {
        OltAssetEntity olt = olts.findById(id).orElseThrow(notFound("OLT"));
        ImpactTarget target = new ImpactTarget(ImpactTargetKindEnum.OLT, olt.getId(), olt.getName(),
            point(olt.getLocation()));
        List<CustomerPath> affected = loadPaths().stream()
            .filter(path -> path.upstream().oltIds().contains(id))
            .toList();
        return assemble(target, affected, null, id, path -> path.upstream().cableIds());
    }

    public ImpactResponse oltPort(UUID id) {
        OltPortEntity port = oltPorts.findById(id).orElseThrow(notFound("OLT port"));
        OltAssetEntity olt = port.getOlt();
        String label = olt.getName() + " · placa " + port.getSlotNumber() + " · porta " + port.getPortNumber();
        ImpactTarget target = new ImpactTarget(ImpactTargetKindEnum.OLT_PORT, port.getId(), label,
            point(olt.getLocation()));
        List<CustomerPath> affected = loadPaths().stream()
            .filter(path -> path.upstream().oltPortIds().contains(id))
            .toList();
        return assemble(target, affected, null, olt.getId(), path -> path.upstream().cableIds());
    }

    /** Quantos clientes com sinal cada porta PON atende (relatório de ocupação). */
    public Map<UUID, Long> customersPerOltPort() {
        Map<UUID, Long> counts = new HashMap<>();
        for (CustomerPath path : loadPaths()) {
            for (UUID portId : path.upstream().oltPortIds()) {
                counts.merge(portId, 1L, Long::sum);
            }
        }
        return counts;
    }

    /**
     * Cabos entre o alvo e o cliente: os que o caminho atravessa antes de chegar ao alvo. Alvo fora da
     * ordem do caminho (a própria caixa do cliente, com a porta ligada direto a uma fibra) não tem nenhum.
     */
    private static Set<UUID> cablesBelow(CustomerPath path, UUID targetId) {
        List<UUID> order = path.upstream().order();
        int at = order.indexOf(targetId);
        Set<UUID> below = new HashSet<>();
        for (int i = 0; i < at; i++) {
            if (path.upstream().cableIds().contains(order.get(i))) {
                below.add(order.get(i));
            }
        }
        return below;
    }

    /** Caminho UPSTREAM de cada cliente com sinal. Um cliente aparece uma vez, mesmo com vários caminhos. */
    private List<CustomerPath> loadPaths() {
        List<CustomerEntity> active = customers.findAllByStatusNotAndServicePortIsNotNull(CustomerStatusEnum.CANCELLED);
        List<UpstreamPath> paths = trace.upstreamOf(active.stream().map(CustomerEntity::getServicePort).toList());
        return IntStream.range(0, active.size())
            .mapToObj(i -> new CustomerPath(active.get(i), paths.get(i), active.get(i).getServicePort().getBox().getId()))
            .sorted(BY_CUSTOMER)
            .toList();
    }

    /**
     * Monta a resposta. Totais usam todos os afetados; as listas usam só os primeiros
     * {@link #MAX_LISTED_CUSTOMERS} clientes, em ordem de nome.
     */
    private ImpactResponse assemble(ImpactTarget target, List<CustomerPath> affected,
                                    UUID excludedBoxId, UUID excludedOltId,
                                    Function<CustomerPath, Set<UUID>> affectedCables) {
        Set<UUID> boxIds = new HashSet<>();
        Set<UUID> oltIds = new HashSet<>();
        Set<UUID> cableIds = new HashSet<>();
        for (CustomerPath path : affected) {
            boxIds.addAll(boxesOf(path));
            oltIds.addAll(path.upstream().oltIds());
            cableIds.addAll(affectedCables.apply(path));
        }
        boxIds.remove(excludedBoxId);
        oltIds.remove(excludedOltId);

        List<CustomerPath> listed = affected.subList(0, Math.min(affected.size(), MAX_LISTED_CUSTOMERS));

        // Uma passada nos listados: cada cliente vai para as caixas do seu caminho, na ordem de nome.
        Map<UUID, List<ImpactCustomer>> customersByBox = new HashMap<>();
        for (CustomerPath path : listed) {
            ImpactCustomer customer = customerDto(path.customer());
            for (UUID boxId : boxesOf(path)) {
                customersByBox.computeIfAbsent(boxId, id -> new ArrayList<>()).add(customer);
            }
        }
        Map<UUID, BoxAssetEntity> boxById = new HashMap<>();
        boxes.findAllById(boxIds).forEach(box -> boxById.put(box.getId(), box));
        List<ImpactBox> boxList = boxIds.stream()
            .map(boxById::get)
            .sorted(BY_BOX)
            .map(box -> new ImpactBox(box.getId(), box.getName(), point(box.getLocation()),
                customersByBox.getOrDefault(box.getId(), List.of())))
            .filter(entry -> !entry.customers().isEmpty())
            .toList();

        List<ImpactOlt> oltList = olts.findAllById(oltIds).stream()
            .sorted(BY_OLT)
            .map(olt -> new ImpactOlt(olt.getId(), olt.getName(), point(olt.getLocation())))
            .toList();

        List<ImpactCable> cableList = cables.findAllById(cableIds).stream()
            .sorted(BY_CABLE)
            .map(cable -> new ImpactCable(cable.getId(), cable.getName(),
                GeometryMapper.fromLineString(cable.getLocation())))
            .toList();

        return new ImpactResponse(
            target,
            new ImpactTotals(affected.size(), boxIds.size(), oltIds.size(), cableIds.size()),
            boxList,
            oltList,
            cableList,
            affected.size() > MAX_LISTED_CUSTOMERS
        );
    }

    /** Caixas por onde o sinal do cliente passa: as do caminho e a da própria porta de atendimento. */
    private static Set<UUID> boxesOf(CustomerPath path) {
        Set<UUID> ids = new HashSet<>(path.upstream().boxIds());
        ids.add(path.ownBoxId());
        return ids;
    }

    private static ImpactCustomer customerDto(CustomerEntity customer) {
        return new ImpactCustomer(customer.getId(), customer.getName(), point(customer.getLocation()));
    }

    private static List<CoordinateDto> point(Point point) {
        return List.of(GeometryMapper.fromPoint(point));
    }

    private record CustomerPath(CustomerEntity customer, UpstreamPath upstream, UUID ownBoxId) {
    }
}
