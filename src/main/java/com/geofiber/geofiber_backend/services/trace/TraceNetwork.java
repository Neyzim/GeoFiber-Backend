package com.geofiber.geofiber_backend.services.trace;

import com.geofiber.geofiber_backend.dto.geo.CoordinateDto;
import com.geofiber.geofiber_backend.dto.trace.TraceResponse.FiberInfo;
import com.geofiber.geofiber_backend.dto.trace.TraceResponse.TraceItem;
import com.geofiber.geofiber_backend.dto.trace.TraceResponse.TracePosition;
import com.geofiber.geofiber_backend.dto.trace.TraceResponse.TraceStep;
import com.geofiber.geofiber_backend.entities.box.BoxAssetEntity;
import com.geofiber.geofiber_backend.entities.cable.CableAssetEntity;
import com.geofiber.geofiber_backend.entities.cable.CableAttachmentEntity;
import com.geofiber.geofiber_backend.entities.cable.FiberEntity;
import com.geofiber.geofiber_backend.entities.connection.OpticalConnectionEntity;
import com.geofiber.geofiber_backend.entities.customer.CustomerEntity;
import com.geofiber.geofiber_backend.entities.olt.OltPortEntity;
import com.geofiber.geofiber_backend.entities.serviceport.ServicePortEntity;
import com.geofiber.geofiber_backend.entities.splice.SpliceEntity;
import com.geofiber.geofiber_backend.entities.splitter.SplitterEntity;
import com.geofiber.geofiber_backend.entities.splitter.SplitterPortEntity;
import com.geofiber.geofiber_backend.entities.termination.FiberTerminationEntity;
import com.geofiber.geofiber_backend.enums.FiberEndEnum;
import com.geofiber.geofiber_backend.enums.PortDirectionEnum;
import com.geofiber.geofiber_backend.enums.trace.TraceItemKindEnum;
import com.geofiber.geofiber_backend.services.geo.CableSegments;
import com.geofiber.geofiber_backend.services.geo.GeometryMapper;
import org.locationtech.jts.geom.LineString;
import org.locationtech.jts.geom.Point;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.geofiber.geofiber_backend.services.common.ServiceErrors.notFound;

/**
 * A rede do provedor na memória, carregada de uma vez por {@link TraceNetworkLoader}, mais a montagem
 * de rótulos, posições e passos. Só leitura; vale dentro da transação que a carregou.
 */
final class TraceNetwork {
    private final Map<UUID, FiberEntity> fibers = new HashMap<>();
    private final Map<UUID, FiberTerminationEntity> terminations = new HashMap<>();
    private final Map<String, FiberTerminationEntity> terminationByFiberEnd = new HashMap<>();
    private final Map<UUID, FiberTerminationEntity> terminationBySplitterPort = new HashMap<>();
    private final Map<UUID, FiberTerminationEntity> terminationByServicePort = new HashMap<>();
    private final Map<UUID, OpticalConnectionEntity> connectionByTermination = new HashMap<>();
    private final Map<UUID, OpticalConnectionEntity> firstConnectionByBox = new HashMap<>();
    private final Map<UUID, SpliceEntity> splices = new HashMap<>();
    private final Map<UUID, SpliceEntity> spliceByConnection = new HashMap<>();
    private final Map<UUID, SplitterEntity> splitters = new HashMap<>();
    private final Map<UUID, List<SplitterEntity>> splittersByBox = new HashMap<>();
    private final Map<UUID, SplitterPortEntity> splitterPorts = new HashMap<>();
    private final Map<UUID, List<SplitterPortEntity>> portsBySplitter = new HashMap<>();
    /** Saída de splitter → entrada de outro splitter que ela alimenta (RN-47). */
    private final Map<UUID, SplitterPortEntity> inputFedByOutput = new HashMap<>();
    private final Map<UUID, ServicePortEntity> servicePortBySplitterPort = new HashMap<>();
    private final Map<UUID, CustomerEntity> customerByServicePort = new HashMap<>();
    private final Map<UUID, List<CableAttachmentEntity>> attachmentsByCable = new HashMap<>();

    TraceNetwork(List<FiberEntity> fibers, List<FiberTerminationEntity> terminations,
                 List<OpticalConnectionEntity> connections, List<SpliceEntity> splices,
                 List<SplitterEntity> splitters, List<SplitterPortEntity> splitterPorts,
                 List<ServicePortEntity> servicePorts, List<CustomerEntity> customers,
                 List<CableAttachmentEntity> attachments) {
        fibers.forEach(fiber -> this.fibers.put(fiber.getId(), fiber));
        for (FiberTerminationEntity termination : terminations) {
            this.terminations.put(termination.getId(), termination);
            terminationByFiberEnd.put(fiberEndKey(termination.getFiber().getId(), termination.getFiberEnd()), termination);
            if (termination.getSplitterPort() != null) {
                terminationBySplitterPort.put(termination.getSplitterPort().getId(), termination);
            }
            if (termination.getServicePort() != null) {
                terminationByServicePort.put(termination.getServicePort().getId(), termination);
            }
        }
        // Ordem por id: "a primeira" conexão é sempre a mesma, como nas consultas de antes.
        connections.stream().sorted(Comparator.comparing(OpticalConnectionEntity::getId)).forEach(connection -> {
            connectionByTermination.putIfAbsent(connection.getTerminationA().getId(), connection);
            connectionByTermination.putIfAbsent(connection.getTerminationB().getId(), connection);
            firstConnectionByBox.putIfAbsent(connection.getBox().getId(), connection);
        });
        for (SpliceEntity splice : splices) {
            this.splices.put(splice.getId(), splice);
            spliceByConnection.put(splice.getConnection().getId(), splice);
        }
        splitters.stream().sorted(Comparator.comparing(SplitterEntity::getId)).forEach(splitter -> {
            this.splitters.put(splitter.getId(), splitter);
            splittersByBox.computeIfAbsent(splitter.getBox().getId(), id -> new ArrayList<>()).add(splitter);
        });
        splitterPorts.stream().sorted(Comparator.comparing(SplitterPortEntity::getPortNumber)).forEach(port -> {
            this.splitterPorts.put(port.getId(), port);
            portsBySplitter.computeIfAbsent(port.getSplitter().getId(), id -> new ArrayList<>()).add(port);
            if (port.getFedBy() != null) {
                inputFedByOutput.put(port.getFedBy().getId(), port);
            }
        });
        for (ServicePortEntity port : servicePorts) {
            if (port.getSplitterPort() != null) {
                servicePortBySplitterPort.put(port.getSplitterPort().getId(), port);
            }
        }
        for (CustomerEntity customer : customers) {
            if (customer.getServicePort() != null) {
                customerByServicePort.put(customer.getServicePort().getId(), customer);
            }
        }
        attachments.stream().sorted(Comparator.comparing(CableAttachmentEntity::getSequenceNumber)).forEach(attachment ->
            attachmentsByCable.computeIfAbsent(attachment.getCable().getId(), id -> new ArrayList<>()).add(attachment));
    }

    private static String fiberEndKey(UUID fiberId, FiberEndEnum end) {
        return fiberId + ":" + end.name();
    }

    // ---------- consultas (na memória) ----------

    FiberEntity fiber(UUID id) {
        return found(fibers.get(id), "Fiber");
    }

    FiberTerminationEntity termination(UUID id) {
        return found(terminations.get(id), "Fiber end");
    }

    SpliceEntity splice(UUID id) {
        return found(splices.get(id), "Splice");
    }

    SplitterEntity splitter(UUID id) {
        return found(splitters.get(id), "Splitter");
    }

    SplitterPortEntity splitterPort(UUID id) {
        return found(splitterPorts.get(id), "Splitter port");
    }

    FiberTerminationEntity end(FiberEntity fiber, FiberEndEnum end) {
        return found(terminationByFiberEnd.get(fiberEndKey(fiber.getId(), end)), "Fiber end");
    }

    FiberTerminationEntity otherEnd(FiberTerminationEntity termination) {
        FiberEndEnum other = termination.getFiberEnd() == FiberEndEnum.A ? FiberEndEnum.B : FiberEndEnum.A;
        return end(termination.getFiber(), other);
    }

    /** Ponta de fibra ligada à porta de splitter, ou nulo. */
    FiberTerminationEntity terminationOf(SplitterPortEntity port) {
        return terminationBySplitterPort.get(port.getId());
    }

    /** Ponta de fibra que alimenta a porta de atendimento direto (sem splitter), ou nulo. */
    FiberTerminationEntity terminationOf(ServicePortEntity port) {
        return terminationByServicePort.get(port.getId());
    }

    /** Porta de atendimento alimentada pela saída de splitter, ou nulo. */
    ServicePortEntity servicePortOf(SplitterPortEntity port) {
        return servicePortBySplitterPort.get(port.getId());
    }

    /** Conexão óptica (fusão ou conector) que usa a ponta, ou nulo. */
    OpticalConnectionEntity connectionOf(FiberTerminationEntity termination) {
        return connectionByTermination.get(termination.getId());
    }

    OpticalConnectionEntity firstConnectionOf(BoxAssetEntity box) {
        return firstConnectionByBox.get(box.getId());
    }

    List<SplitterPortEntity> portsOf(SplitterEntity splitter) {
        return portsBySplitter.getOrDefault(splitter.getId(), List.of());
    }

    SplitterPortEntity inputOf(SplitterEntity splitter) {
        return portsOf(splitter).stream()
            .filter(port -> port.getDirection() == PortDirectionEnum.INPUT)
            .findFirst().orElse(null);
    }

    List<SplitterPortEntity> outputsOf(SplitterEntity splitter) {
        return portsOf(splitter).stream()
            .filter(port -> port.getDirection() == PortDirectionEnum.OUTPUT)
            .toList();
    }

    /**
     * A entrada do splitter tem de onde receber sinal: uma fibra ligada ou a saída de outro splitter
     * (RN-47). Sem isso o splitter não recebe sinal.
     */
    boolean hasSignalSource(SplitterEntity splitter) {
        SplitterPortEntity input = inputOf(splitter);
        return input != null && (terminationOf(input) != null || feederOf(input) != null);
    }

    /** Entrada de outro splitter alimentada por esta saída, ou nulo. */
    SplitterPortEntity fedInputOf(SplitterPortEntity output) {
        return inputFedByOutput.get(output.getId());
    }

    /** Saída de outro splitter que alimenta esta entrada, ou nulo. */
    SplitterPortEntity feederOf(SplitterPortEntity input) {
        return input.getFedBy() == null ? null : splitterPorts.get(input.getFedBy().getId());
    }

    List<SplitterEntity> splittersOf(BoxAssetEntity box) {
        return splittersByBox.getOrDefault(box.getId(), List.of());
    }

    CustomerEntity customerOf(ServicePortEntity port) {
        return customerByServicePort.get(port.getId());
    }

    private static <T> T found(T value, String entity) {
        if (value == null) {
            throw notFound(entity).get();
        }
        return value;
    }

    // ---------- rótulos ----------

    String fiberEndLabel(FiberTerminationEntity termination) {
        FiberEntity fiber = termination.getFiber();
        return fiberLabel(fiber) + " · ponta " + termination.getFiberEnd().name();
    }

    String fiberLabel(FiberEntity fiber) {
        return fiber.getCable().getName() + " · fibra " + fiber.getAbsoluteNumber();
    }

    String splitterLabel(SplitterEntity splitter) {
        return splitter.getBox().getName() + " · splitter 1:" + splitter.getRatio().getOutputCount();
    }

    String splitterPortLabel(SplitterPortEntity port) {
        String side = port.getDirection() == PortDirectionEnum.INPUT
            ? "entrada" : "saída " + (port.getPortNumber() - 1);
        return splitterLabel(port.getSplitter()) + " · " + side;
    }

    String servicePortLabel(ServicePortEntity port) {
        return port.getLabel() != null ? port.getLabel()
            : port.getBox().getName() + " · porta " + port.getPortNumber();
    }

    String spliceLabel(SpliceEntity splice) {
        return splice.getBox().getName() + " · bandeja " + splice.getTray().getTrayNumber()
            + " · posição " + splice.getPositionNumber();
    }

    // ---------- posições ----------

    /**
     * Posição da ponta para o mapa: o equipamento onde ela está ligada. Ponta sem ligação usa a caixa
     * do corte, num pedaço de fibra cortada, ou o elemento de início (A) ou de fim (B) do cabo.
     */
    List<CoordinateDto> positionOf(FiberTerminationEntity termination) {
        if (termination.getSplitterPort() != null) {
            return single(boxLocation(termination.getSplitterPort().getSplitter().getBox()));
        }
        if (termination.getServicePort() != null) {
            return single(boxLocation(termination.getServicePort().getBox()));
        }
        if (termination.getOltPort() != null) {
            return single(oltLocation(termination.getOltPort()));
        }
        OpticalConnectionEntity connection = connectionOf(termination);
        if (connection != null) {
            return single(boxLocation(connection.getBox()));
        }
        return single(cableEndLocation(termination));
    }

    private CoordinateDto cableEndLocation(FiberTerminationEntity termination) {
        // Pedaço de fibra cortada (sangria): a ponta livre fica na caixa do corte.
        BoxAssetEntity cut = termination.getFiberEnd() == FiberEndEnum.A
            ? termination.getFiber().getStartBox() : termination.getFiber().getEndBox();
        if (cut != null) {
            return boxLocation(cut);
        }
        List<CableAttachmentEntity> elements =
            attachmentsByCable.getOrDefault(termination.getFiber().getCable().getId(), List.of());
        if (elements.isEmpty()) {
            return null;
        }
        CableAttachmentEntity element = termination.getFiberEnd() == FiberEndEnum.A
            ? elements.get(0) : elements.get(elements.size() - 1);
        if (element.getBox() != null) {
            return boxLocation(element.getBox());
        }
        return element.getOlt() == null ? null : GeometryMapper.fromPoint(element.getOlt().getLocation());
    }

    // ---------- passos ----------

    /**
     * Passo de cabo: só o pedaço do traçado entre o lugar onde o sinal entra na fibra ({@code entry})
     * e onde sai ({@code exit}), com o comprimento. Pedaço vazio (mesmo lugar, sem traçado): sem
     * traçado nem comprimento. Sem {@code geometry}, o passo vai sem os dois (nada é consultado).
     */
    TraceStep cableStep(FiberTerminationEntity entry, FiberTerminationEntity exit, boolean geometry) {
        FiberEntity fiber = entry.getFiber();
        CableAssetEntity cable = fiber.getCable();
        LineString line = cable.getLocation();
        var piece = geometry
            ? CableSegments.between(line, locationOf(entry, line), locationOf(exit, line))
            : java.util.Optional.<CableSegments.Segment>empty();
        return new TraceStep(TraceItemKindEnum.CABLE, cable.getId(), cable.getName(),
            new FiberInfo(fiber.getColor(), fiber.getAbsoluteNumber(), fiber.getTube().getColor()), null,
            piece.map(segment -> GeometryMapper.fromLineString(segment.path())).orElse(null),
            null, null, null, piece.map(CableSegments.Segment::lengthMeters).orElse(null), null);
    }

    /** Lugar da ponta ({@link #positionOf}); sem nenhum, a extremidade do traçado do lado da ponta. */
    private Point locationOf(FiberTerminationEntity termination, LineString line) {
        List<CoordinateDto> position = positionOf(termination);
        if (position != null && !position.isEmpty()) {
            return GeometryMapper.toPoint(position.get(0));
        }
        if (line == null || line.isEmpty()) {
            return null;
        }
        return termination.getFiberEnd() == FiberEndEnum.A ? line.getStartPoint() : line.getEndPoint();
    }

    TraceStep boxStep(OpticalConnectionEntity connection) {
        BoxAssetEntity box = connection.getBox();
        SpliceEntity splice = spliceByConnection.get(connection.getId());
        TracePosition position = splice == null ? null
            : new TracePosition(splice.getTray().getTrayNumber(), splice.getPositionNumber());
        return new TraceStep(TraceItemKindEnum.BOX, box.getId(), box.getName(), null, position,
            single(boxLocation(box)), null, null, null, null, connection.getAttenuationDb());
    }

    TraceStep oltPortStep(OltPortEntity port) {
        String label = port.getOlt().getName() + " · placa " + port.getSlotNumber() + " · porta " + port.getPortNumber();
        return new TraceStep(TraceItemKindEnum.OLT_PORT, port.getId(), label, null, null,
            single(oltLocation(port)));
    }

    TraceStep splitterStep(SplitterEntity splitter) {
        return new TraceStep(TraceItemKindEnum.SPLITTER, splitter.getId(), splitterLabel(splitter), null, null,
            single(boxLocation(splitter.getBox())));
    }

    TraceStep servicePortStep(ServicePortEntity port) {
        return new TraceStep(TraceItemKindEnum.SERVICE_PORT, port.getId(), servicePortLabel(port), null, null,
            single(boxLocation(port.getBox())));
    }

    /** Porta de splitter como item de quebra (posição da caixa, pois a porta não tem posição própria). */
    TraceItem portItem(SplitterPortEntity port) {
        return new TraceItem(TraceItemKindEnum.SPLITTER_PORT, port.getId(), splitterPortLabel(port),
            single(boxLocation(port.getSplitter().getBox())));
    }

    TraceItem splitterItem(SplitterEntity splitter) {
        return new TraceItem(TraceItemKindEnum.SPLITTER, splitter.getId(), splitterLabel(splitter),
            single(boxLocation(splitter.getBox())));
    }

    /** Ponta de fibra como item de quebra. */
    TraceItem endItem(FiberTerminationEntity termination) {
        return new TraceItem(TraceItemKindEnum.FIBER_END, termination.getId(), fiberEndLabel(termination),
            positionOf(termination));
    }

    static TraceItem itemOf(TraceStep step) {
        return new TraceItem(step.kind(), step.id(), step.label(), step.coordinates());
    }

    private static CoordinateDto boxLocation(BoxAssetEntity box) {
        return GeometryMapper.fromPoint(box.getLocation());
    }

    private static CoordinateDto oltLocation(OltPortEntity port) {
        return GeometryMapper.fromPoint(port.getOlt().getLocation());
    }

    private static List<CoordinateDto> single(CoordinateDto coordinate) {
        return coordinate == null ? null : List.of(coordinate);
    }
}
