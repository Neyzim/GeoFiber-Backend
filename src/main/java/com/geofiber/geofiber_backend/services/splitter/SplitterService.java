package com.geofiber.geofiber_backend.services.splitter;

import com.geofiber.geofiber_backend.dto.splitter.SplitterFeedRequest;
import com.geofiber.geofiber_backend.dto.splitter.SplitterPortResponse;
import com.geofiber.geofiber_backend.dto.splitter.SplitterPortUpdateRequest;
import com.geofiber.geofiber_backend.dto.splitter.SplitterRequest;
import com.geofiber.geofiber_backend.dto.splitter.SplitterResponse;
import com.geofiber.geofiber_backend.entities.box.BoxAssetEntity;
import com.geofiber.geofiber_backend.entities.serviceport.ServicePortEntity;
import com.geofiber.geofiber_backend.entities.splitter.SplitterEntity;
import com.geofiber.geofiber_backend.entities.splitter.SplitterPortEntity;
import com.geofiber.geofiber_backend.entities.termination.FiberTerminationEntity;
import com.geofiber.geofiber_backend.enums.FiberEndEnum;
import com.geofiber.geofiber_backend.enums.PortDirectionEnum;
import com.geofiber.geofiber_backend.enums.PortStatusEnum;
import com.geofiber.geofiber_backend.enums.box.BoxTypeEnum;
import com.geofiber.geofiber_backend.repositories.box.BoxRepository;
import com.geofiber.geofiber_backend.repositories.customer.CustomerRepository;
import com.geofiber.geofiber_backend.repositories.serviceport.ServicePortRepository;
import com.geofiber.geofiber_backend.repositories.splitter.SplitterPortRepository;
import com.geofiber.geofiber_backend.repositories.splitter.SplitterRepository;
import com.geofiber.geofiber_backend.repositories.termination.FiberTerminationRepository;
import com.geofiber.geofiber_backend.services.cable.CableAttachmentService;
import com.geofiber.geofiber_backend.services.common.PortStatusResolver;
import com.geofiber.geofiber_backend.services.serviceport.ServicePortService;
import com.geofiber.geofiber_backend.services.termination.FiberTerminationService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import static com.geofiber.geofiber_backend.services.common.ServiceErrors.badRequest;
import static com.geofiber.geofiber_backend.services.common.ServiceErrors.conflict;
import static com.geofiber.geofiber_backend.services.common.ServiceErrors.notFound;

@Service
@Transactional
public class SplitterService {
    private final BoxRepository boxRepository;
    private final SplitterRepository splitterRepository;
    private final SplitterPortRepository splitterPortRepository;
    private final ServicePortRepository servicePortRepository;
    private final FiberTerminationRepository terminationRepository;
    private final FiberTerminationService terminationService;
    private final CableAttachmentService cableAttachmentService;
    private final ServicePortService servicePortService;
    private final CustomerRepository customerRepository;

    public SplitterService(
        BoxRepository boxRepository,
        SplitterRepository splitterRepository,
        SplitterPortRepository splitterPortRepository,
        ServicePortRepository servicePortRepository,
        FiberTerminationRepository terminationRepository,
        FiberTerminationService terminationService,
        CableAttachmentService cableAttachmentService,
        ServicePortService servicePortService,
        CustomerRepository customerRepository
    ) {
        this.boxRepository = boxRepository;
        this.splitterRepository = splitterRepository;
        this.splitterPortRepository = splitterPortRepository;
        this.servicePortRepository = servicePortRepository;
        this.terminationRepository = terminationRepository;
        this.terminationService = terminationService;
        this.cableAttachmentService = cableAttachmentService;
        this.servicePortService = servicePortService;
        this.customerRepository = customerRepository;
    }

    /**
     * Cria o splitter com a porta de entrada (número 1) e as portas de saída (2..N+1). Conectorizado
     * (padrão numa CTO; RN-24) gera uma porta de atendimento por saída. {@code connectorized} decide;
     * sem ele, vale o antigo {@code createServicePorts}.
     */
    public SplitterResponse create(UUID boxId, SplitterRequest request) {
        BoxAssetEntity box = boxRepository.findById(boxId).orElseThrow(notFound("Box"));
        SplitterShares.validate(request.ratio(), request.balanced(), request.outputShares(), true);
        Boolean requested = request.connectorized() != null ? request.connectorized() : request.createServicePorts();
        boolean connectorized = requested == null ? box.getType() == BoxTypeEnum.CTO : requested;
        if (connectorized) {
            ServicePortService.requireCto(box);
        }

        SplitterEntity splitter = new SplitterEntity();
        splitter.setBox(box);
        splitter.setRatio(request.ratio());
        splitter.setBalanced(request.balanced());
        splitter.setConnectorized(connectorized);
        splitterRepository.save(splitter);

        List<SplitterPortEntity> ports = new ArrayList<>();
        ports.add(newPort(splitter, 1, PortDirectionEnum.INPUT));
        for (int output = 1; output <= request.ratio().getOutputCount(); output++) {
            SplitterPortEntity port = newPort(splitter, output + 1, PortDirectionEnum.OUTPUT);
            port.setSharePercent(request.balanced() ? null : request.outputShares().get(output - 1));
            ports.add(port);
        }
        splitterPortRepository.saveAll(ports);
        if (connectorized) {
            servicePortService.createForSplitterOutputs(box, ports.subList(1, ports.size()));
        }
        splitterPortRepository.flush();
        return toResponse(splitter, ports);
    }

    @Transactional(readOnly = true)
    public List<SplitterResponse> findByBox(UUID boxId) {
        if (!boxRepository.existsById(boxId)) {
            throw notFound("Box").get();
        }
        return splitterRepository.findAllByBox_Id(boxId).stream()
            .map(splitter -> toResponse(splitter,
                splitterPortRepository.findAllBySplitter_IdOrderByPortNumberAsc(splitter.getId())))
            .toList();
    }

    public SplitterPortResponse updatePort(UUID splitterId, UUID portId, SplitterPortUpdateRequest request) {
        SplitterPortEntity port = getPort(splitterId, portId);
        SplitterPortEntity fedInput = splitterPortRepository.findByFedBy_Id(portId).orElse(null);
        boolean splitterLink = port.getFedBy() != null || fedInput != null;
        if (splitterLink && request.fiberId() != null) {
            throw conflict("Splitter port is linked to another splitter");
        }
        ServicePortEntity servicePort = servicePortRepository.findBySplitterPort_Id(portId).orElse(null);
        if (servicePort != null && request.fiberId() != null) {
            throw conflict("Splitter port already feeds a service port");
        }
        if (request.fiberId() != null && port.getDirection() == PortDirectionEnum.OUTPUT
            && port.getSplitter().isConnectorized()) {
            throw conflict("Connectorized splitter outputs do not take fibers");
        }

        if (request.fiberId() != null) {
            cableAttachmentService.requireFiberAttachedToBox(request.fiberId(), port.getSplitter().getBox().getId());
        }
        FiberEndEnum defaultEnd = port.getDirection() == PortDirectionEnum.INPUT ? FiberEndEnum.B : FiberEndEnum.A;
        FiberTerminationEntity linked = terminationService.relink(
            terminationRepository.findBySplitterPort_Id(portId).orElse(null),
            request.fiberId(),
            request.fiberEnd() == null ? defaultEnd : request.fiberEnd(),
            termination -> termination.setSplitterPort(port));

        port.setAttenuationDb(request.attenuationDb());
        port.setStatus(PortStatusResolver.resolve(request.status(), linked != null || servicePort != null || splitterLink));
        splitterPortRepository.flush();
        return toResponse(port, linked, servicePort, fedInput);
    }

    /**
     * Liga a saída de um splitter "para fusões" à entrada de outro splitter da mesma caixa (RN-47). A
     * ligação fica na entrada ({@code fedBy}); as duas portas ficam ocupadas. Recusa porta em uso e ciclo.
     */
    public SplitterPortResponse feed(UUID splitterId, UUID outputPortId, SplitterFeedRequest request) {
        SplitterPortEntity output = getPort(splitterId, outputPortId);
        SplitterPortEntity input = splitterPortRepository.findById(request.inputPortId())
            .orElseThrow(notFound("Splitter port"));
        if (output.getDirection() != PortDirectionEnum.OUTPUT) {
            throw conflict("Only an output can feed another splitter");
        }
        if (output.getSplitter().isConnectorized()) {
            throw conflict("Connectorized splitter outputs do not take fibers");
        }
        if (input.getDirection() != PortDirectionEnum.INPUT) {
            throw conflict("Only an input can be fed");
        }
        SplitterEntity upper = output.getSplitter();
        SplitterEntity lower = input.getSplitter();
        if (upper.getId().equals(lower.getId())) {
            throw conflict("A splitter cannot feed itself");
        }
        if (!upper.getBox().getId().equals(lower.getBox().getId())) {
            throw conflict("Splitters must be in the same box");
        }
        if (!isFreeToFeed(output) || !isFreeToFeed(input)) {
            throw conflict("Splitter port is not free");
        }
        if (isFedFrom(upper, lower)) {
            throw conflict("This link would make a loop");
        }
        input.setFedBy(output);
        input.setFeedAttenuationDb(request.attenuationDb());
        input.setStatus(PortStatusResolver.resolve(input.getStatus(), true));
        output.setStatus(PortStatusResolver.resolve(output.getStatus(), true));
        splitterPortRepository.flush();
        return toResponse(output, null, null, input);
    }

    /** Desfaz a ligação da saída com a entrada que ela alimenta; as duas portas ficam livres. */
    public void unfeed(UUID splitterId, UUID outputPortId) {
        SplitterPortEntity output = getPort(splitterId, outputPortId);
        SplitterPortEntity input = splitterPortRepository.findByFedBy_Id(outputPortId)
            .orElseThrow(notFound("Splitter feed"));
        clearFeed(input);
        output.setStatus(PortStatusResolver.resolve(output.getStatus(), false));
        splitterPortRepository.flush();
    }

    private void clearFeed(SplitterPortEntity input) {
        input.setFedBy(null);
        input.setFeedAttenuationDb(null);
        input.setStatus(PortStatusResolver.resolve(input.getStatus(), false));
    }

    /** Porta sem fibra, sem porta de atendimento e fora de outra ligação entre splitters. */
    private boolean isFreeToFeed(SplitterPortEntity port) {
        return port.getFedBy() == null
            && terminationRepository.findBySplitterPort_Id(port.getId()).isEmpty()
            && servicePortRepository.findBySplitterPort_Id(port.getId()).isEmpty()
            && splitterPortRepository.findByFedBy_Id(port.getId()).isEmpty();
    }

    /** Subindo de {@code fedBy} em {@code fedBy} a partir da entrada de {@code splitter}, chega-se a {@code target}? */
    private boolean isFedFrom(SplitterEntity splitter, SplitterEntity target) {
        Set<UUID> seen = new HashSet<>();
        SplitterEntity current = splitter;
        while (current != null && seen.add(current.getId())) {
            if (current.getId().equals(target.getId())) {
                return true;
            }
            SplitterPortEntity feeder = inputOf(current).map(SplitterPortEntity::getFedBy).orElse(null);
            current = feeder == null ? null : feeder.getSplitter();
        }
        return false;
    }

    private Optional<SplitterPortEntity> inputOf(SplitterEntity splitter) {
        return splitterPortRepository.findAllBySplitter_IdOrderByPortNumberAsc(splitter.getId()).stream()
            .filter(port -> port.getDirection() == PortDirectionEnum.INPUT)
            .findFirst();
    }

    private SplitterPortEntity getPort(UUID splitterId, UUID portId) {
        SplitterPortEntity port = splitterPortRepository.findById(portId).orElseThrow(notFound("Splitter port"));
        if (!port.getSplitter().getId().equals(splitterId)) {
            throw notFound("Splitter port").get();
        }
        return port;
    }

    /**
     * Muda {@code balanced} e, quando vier, {@code connectorized} (RN-24): a razão define as portas e é
     * imutável. Trocar o tipo exige saídas sem fibra e sem cliente; para clientes cria uma porta de
     * atendimento por saída (só em CTO), para fusões apaga as portas de atendimento (vazias).
     */
    public SplitterResponse update(UUID boxId, UUID splitterId, SplitterRequest request) {
        SplitterEntity splitter = getSplitter(boxId, splitterId);
        if (request.ratio() != splitter.getRatio()) {
            throw badRequest("Splitter ratio cannot be changed");
        }
        SplitterShares.validate(request.ratio(), request.balanced(), request.outputShares(), splitter.isBalanced());
        List<SplitterPortEntity> ports = splitterPortRepository.findAllBySplitter_IdOrderByPortNumberAsc(splitterId);
        if (request.connectorized() != null && request.connectorized() != splitter.isConnectorized()) {
            switchType(splitter, ports, request.connectorized());
        }
        splitter.setBalanced(request.balanced());
        applyShares(ports, request);
        splitterRepository.flush();
        return toResponse(splitter, ports);
    }

    /** Balanceado apaga as porcentagens; desbalanceado grava as pedidas ou mantém as atuais (RN-48). */
    private void applyShares(List<SplitterPortEntity> ports, SplitterRequest request) {
        boolean newShares = request.outputShares() != null && !request.outputShares().isEmpty();
        if (!request.balanced() && !newShares) {
            return;
        }
        List<SplitterPortEntity> outputs = ports.stream()
            .filter(port -> port.getDirection() == PortDirectionEnum.OUTPUT).toList();
        for (int index = 0; index < outputs.size(); index++) {
            outputs.get(index).setSharePercent(request.balanced() ? null : request.outputShares().get(index));
        }
    }

    private void switchType(SplitterEntity splitter, List<SplitterPortEntity> ports, boolean connectorized) {
        if (connectorized) {
            ServicePortService.requireCto(splitter.getBox());
        }
        List<SplitterPortEntity> outputs = ports.stream()
            .filter(port -> port.getDirection() == PortDirectionEnum.OUTPUT).toList();
        List<UUID> outputIds = outputs.stream().map(SplitterPortEntity::getId).toList();
        List<ServicePortEntity> servicePorts = servicePortRepository.findAllBySplitterPort_IdIn(outputIds);
        boolean inUse = !terminationRepository.findAllBySplitterPort_IdIn(outputIds).isEmpty()
            || !splitterPortRepository.findAllByFedBy_IdIn(outputIds).isEmpty()
            || !customerRepository.findAllByServicePort_IdIn(
                servicePorts.stream().map(ServicePortEntity::getId).toList()).isEmpty();
        if (inUse) {
            throw conflict("Splitter outputs are in use");
        }
        splitter.setConnectorized(connectorized);
        if (connectorized) {
            servicePortService.createForSplitterOutputs(splitter.getBox(), outputs);
        } else {
            servicePortRepository.deleteAll(servicePorts);
            outputs.forEach(output -> output.setStatus(PortStatusEnum.FREE));
        }
    }

    /**
     * Exclui o splitter, suas portas e as portas de atendimento que ele alimenta. Bloqueado se
     * alguma porta tiver fibra ou alimentar uma porta de atendimento com cliente. Ligações com outros
     * splitters (RN-47) não bloqueiam: são desfeitas, e a porta do outro lado volta a ficar livre.
     */
    public void delete(UUID boxId, UUID splitterId) {
        SplitterEntity splitter = getSplitter(boxId, splitterId);
        List<SplitterPortEntity> ports = splitterPortRepository.findAllBySplitter_Id(splitterId);
        List<UUID> portIds = ports.stream().map(SplitterPortEntity::getId).toList();
        List<ServicePortEntity> servicePorts = servicePortRepository.findAllBySplitterPort_IdIn(portIds);
        boolean connected = !terminationRepository.findAllBySplitterPort_IdIn(portIds).isEmpty()
            || !customerRepository.findAllByServicePort_IdIn(
                servicePorts.stream().map(ServicePortEntity::getId).toList()).isEmpty();
        if (connected) {
            throw conflict("Splitter still has connections");
        }
        splitterPortRepository.findAllByFedBy_IdIn(portIds).forEach(this::clearFeed);
        ports.stream().filter(port -> port.getFedBy() != null).forEach(input -> {
            SplitterPortEntity feeder = input.getFedBy();
            feeder.setStatus(PortStatusResolver.resolve(feeder.getStatus(), false));
            input.setFedBy(null);
        });
        splitterPortRepository.flush();
        servicePortRepository.deleteAll(servicePorts);
        splitterPortRepository.deleteAll(ports);
        splitterRepository.delete(splitter);
    }

    private SplitterEntity getSplitter(UUID boxId, UUID splitterId) {
        SplitterEntity splitter = splitterRepository.findById(splitterId).orElseThrow(notFound("Splitter"));
        if (!splitter.getBox().getId().equals(boxId)) {
            throw notFound("Splitter").get();
        }
        return splitter;
    }

    private SplitterPortEntity newPort(SplitterEntity splitter, int number, PortDirectionEnum direction) {
        SplitterPortEntity port = new SplitterPortEntity();
        port.setSplitter(splitter);
        port.setPortNumber(number);
        port.setDirection(direction);
        port.setStatus(PortStatusEnum.FREE);
        return port;
    }

    private SplitterResponse toResponse(SplitterEntity splitter, List<SplitterPortEntity> ports) {
        List<UUID> portIds = ports.stream().map(SplitterPortEntity::getId).toList();
        Map<UUID, FiberTerminationEntity> terminations = terminationRepository.findAllBySplitterPort_IdIn(portIds)
            .stream().collect(Collectors.toMap(t -> t.getSplitterPort().getId(), Function.identity()));
        Map<UUID, ServicePortEntity> servicePorts = servicePortRepository.findAllBySplitterPort_IdIn(portIds)
            .stream().collect(Collectors.toMap(p -> p.getSplitterPort().getId(), Function.identity()));
        Map<UUID, SplitterPortEntity> fedInputs = splitterPortRepository.findAllByFedBy_IdIn(portIds)
            .stream().collect(Collectors.toMap(input -> input.getFedBy().getId(), Function.identity()));
        List<SplitterPortResponse> portResponses = ports.stream()
            .map(port -> toResponse(port, terminations.get(port.getId()), servicePorts.get(port.getId()),
                fedInputs.get(port.getId())))
            .toList();
        return new SplitterResponse(
            splitter.getId(), splitter.getBox().getId(), splitter.getRatio(), splitter.isBalanced(),
            splitter.isConnectorized(), portResponses
        );
    }

    /** {@code fedInput}: a entrada que esta saída alimenta, se houver (RN-47). */
    private SplitterPortResponse toResponse(
        SplitterPortEntity port, FiberTerminationEntity termination, ServicePortEntity servicePort,
        SplitterPortEntity fedInput
    ) {
        SplitterPortEntity linkHolder = port.getFedBy() != null ? port : fedInput;
        SplitterEntity splitter = port.getSplitter();
        boolean output = port.getDirection() == PortDirectionEnum.OUTPUT;
        UUID linkedPortId = port.getFedBy() != null ? port.getFedBy().getId()
            : fedInput == null ? null : fedInput.getId();
        return new SplitterPortResponse(
            port.getId(), port.getSplitter().getId(), port.getPortNumber(), port.getAttenuationDb(),
            port.getStatus(), port.getDirection(),
            termination == null ? null : termination.getFiber().getId(),
            termination == null ? null : termination.getFiberEnd(),
            servicePort == null ? null : servicePort.getId(),
            linkedPortId,
            linkHolder == null ? null : linkHolder.getFeedAttenuationDb(),
            output ? port.getSharePercent() : null,
            output ? SplitterShares.defaultLossDb(splitter.getRatio(), splitter.isBalanced(), port.getSharePercent()) : null
        );
    }
}
