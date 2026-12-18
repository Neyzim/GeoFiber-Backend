package com.geofiber.geofiber_backend.services.olt;

import com.geofiber.geofiber_backend.dto.olt.OltPortModuleRequest;
import com.geofiber.geofiber_backend.entities.olt.PonModuleEntity;
import com.geofiber.geofiber_backend.entities.olt.OltAssetEntity;
import com.geofiber.geofiber_backend.dto.olt.OltPortRequest;
import com.geofiber.geofiber_backend.dto.olt.OltPortResponse;
import com.geofiber.geofiber_backend.entities.olt.OltPortEntity;
import com.geofiber.geofiber_backend.entities.termination.FiberTerminationEntity;
import com.geofiber.geofiber_backend.enums.FiberEndEnum;
import com.geofiber.geofiber_backend.repositories.olt.OltPortRepository;
import com.geofiber.geofiber_backend.repositories.olt.OltRepository;
import com.geofiber.geofiber_backend.repositories.termination.FiberTerminationRepository;
import com.geofiber.geofiber_backend.services.cable.CableAttachmentService;
import com.geofiber.geofiber_backend.services.common.PortStatusResolver;
import com.geofiber.geofiber_backend.services.termination.FiberTerminationService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import static com.geofiber.geofiber_backend.services.common.ServiceErrors.conflict;
import static com.geofiber.geofiber_backend.services.common.ServiceErrors.notFound;

@Service
@Transactional
public class OltPortService {
    private final OltRepository oltRepository;
    private final OltPortRepository oltPortRepository;
    private final FiberTerminationRepository terminationRepository;
    private final FiberTerminationService terminationService;
    private final CableAttachmentService cableAttachmentService;
    private final PonModuleService ponModuleService;

    public OltPortService(
        OltRepository oltRepository,
        OltPortRepository oltPortRepository,
        FiberTerminationRepository terminationRepository,
        FiberTerminationService terminationService,
        CableAttachmentService cableAttachmentService,
        PonModuleService ponModuleService
    ) {
        this.oltRepository = oltRepository;
        this.oltPortRepository = oltPortRepository;
        this.terminationRepository = terminationRepository;
        this.terminationService = terminationService;
        this.cableAttachmentService = cableAttachmentService;
        this.ponModuleService = ponModuleService;
    }

    public OltPortResponse create(UUID oltId, OltPortRequest request) {
        OltPortEntity port = new OltPortEntity();
        OltAssetEntity olt = oltRepository.findById(oltId).orElseThrow(notFound("OLT"));
        port.setOlt(olt);
        return apply(port, null, request);
    }

    public OltPortResponse update(UUID oltId, UUID portId, OltPortRequest request) {
        OltPortEntity port = getPort(oltId, portId);
        return apply(port, terminationRepository.findByOltPort_Id(portId).orElse(null), request);
    }

    /** Põe (ou tira, com nulo) o módulo numa porta; a fibra e a situação não mudam (RN-49). */
    public OltPortResponse setModule(UUID oltId, UUID portId, OltPortModuleRequest request) {
        OltPortEntity port = getPort(oltId, portId);
        port.setPonModule(request.ponModuleId() == null ? null : ponModuleService.get(request.ponModuleId()));
        oltPortRepository.flush();
        return toResponse(port, terminationRepository.findByOltPort_Id(portId).orElse(null));
    }

    /** O mesmo módulo em todas as portas da OLT ou só nas da placa pedida; devolve as portas alteradas. */
    public List<OltPortResponse> setModuleInBulk(UUID oltId, OltPortModuleRequest request) {
        if (!oltRepository.existsById(oltId)) {
            throw notFound("OLT").get();
        }
        PonModuleEntity module = request.ponModuleId() == null ? null : ponModuleService.get(request.ponModuleId());
        List<OltPortEntity> chosen = oltPortRepository.findAllByOlt_IdOrderBySlotNumberAscPortNumberAsc(oltId).stream()
            .filter(port -> request.slotNumber() == null || request.slotNumber().equals(port.getSlotNumber()))
            .toList();
        chosen.forEach(port -> port.setPonModule(module));
        oltPortRepository.flush();
        Map<UUID, FiberTerminationEntity> terminations = terminationRepository
            .findAllByOltPort_IdIn(chosen.stream().map(OltPortEntity::getId).toList()).stream()
            .collect(Collectors.toMap(t -> t.getOltPort().getId(), Function.identity()));
        return chosen.stream().map(port -> toResponse(port, terminations.get(port.getId()))).toList();
    }

    public void delete(UUID oltId, UUID portId) {
        OltPortEntity port = getPort(oltId, portId);
        if (terminationRepository.findByOltPort_Id(portId).isPresent()) {
            throw conflict("OLT port is connected");
        }
        oltPortRepository.delete(port);
    }

    @Transactional(readOnly = true)
    public List<OltPortResponse> findByOlt(UUID oltId) {
        if (!oltRepository.existsById(oltId)) {
            throw notFound("OLT").get();
        }
        List<OltPortEntity> ports = oltPortRepository.findAllByOlt_IdOrderBySlotNumberAscPortNumberAsc(oltId);
        Map<UUID, FiberTerminationEntity> terminations = terminationRepository
            .findAllByOltPort_IdIn(ports.stream().map(OltPortEntity::getId).toList()).stream()
            .collect(Collectors.toMap(t -> t.getOltPort().getId(), Function.identity()));
        return ports.stream().map(port -> toResponse(port, terminations.get(port.getId()))).toList();
    }

    private OltPortResponse apply(OltPortEntity port, FiberTerminationEntity current, OltPortRequest request) {
        port.setSlotNumber(request.slotNumber());
        port.setPortNumber(request.portNumber());
        oltPortRepository.save(port);

        if (request.fiberId() != null) {
            cableAttachmentService.requireFiberAttachedToOlt(request.fiberId(), port.getOlt().getId());
        }
        FiberEndEnum end = request.fiberEnd() == null ? FiberEndEnum.A : request.fiberEnd();
        FiberTerminationEntity linked = terminationService.relink(
            current, request.fiberId(), end, termination -> termination.setOltPort(port));
        port.setStatus(PortStatusResolver.resolve(request.status(), linked != null));
        oltPortRepository.flush();
        return toResponse(port, linked);
    }

    private OltPortEntity getPort(UUID oltId, UUID portId) {
        OltPortEntity port = oltPortRepository.findById(portId).orElseThrow(notFound("OLT port"));
        if (!port.getOlt().getId().equals(oltId)) {
            throw notFound("OLT port").get();
        }
        return port;
    }

    private OltPortResponse toResponse(OltPortEntity port, FiberTerminationEntity termination) {
        return new OltPortResponse(
            port.getId(), port.getOlt().getId(), port.getSlotNumber(), port.getPortNumber(), port.getStatus(),
            termination == null ? null : termination.getFiber().getId(),
            termination == null ? null : termination.getFiberEnd(),
            port.getPonModule() == null ? null : port.getPonModule().getId(),
            port.getPonModule() == null ? null : port.getPonModule().getName()
        );
    }
}
