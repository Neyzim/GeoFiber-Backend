package com.geofiber.geofiber_backend.services.cable;

import com.geofiber.geofiber_backend.security.CurrentUserProvider;

import com.geofiber.geofiber_backend.dto.cable.CableRequest;
import com.geofiber.geofiber_backend.dto.cable.CableResponse;
import com.geofiber.geofiber_backend.entities.cable.CableAssetEntity;
import com.geofiber.geofiber_backend.entities.cable.FiberEntity;
import com.geofiber.geofiber_backend.enums.FiberStatusEnum;
import com.geofiber.geofiber_backend.enums.InfrastructureStatusEnum;
import com.geofiber.geofiber_backend.enums.TerminationStatusEnum;
import com.geofiber.geofiber_backend.repositories.cable.CableRepository;
import com.geofiber.geofiber_backend.repositories.cable.FiberRepository;
import com.geofiber.geofiber_backend.repositories.cable.LooseTubeRepository;
import com.geofiber.geofiber_backend.repositories.termination.FiberTerminationRepository;
import com.geofiber.geofiber_backend.services.geo.GeometryMapper;
import jakarta.persistence.EntityManager;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.UUID;

import static com.geofiber.geofiber_backend.services.common.ServiceErrors.conflict;

@Service
@Transactional
public class CableService {
    private final CableRepository cableRepository;
    private final EntityManager entityManager;
    private final LooseTubeRepository looseTubeRepository;
    private final FiberRepository fiberRepository;
    private final FiberTerminationRepository terminationRepository;

    private final CurrentUserProvider currentUser;

    public CableService(
        CableRepository cableRepository, EntityManager entityManager, LooseTubeRepository looseTubeRepository,
        FiberRepository fiberRepository, FiberTerminationRepository terminationRepository,
        CurrentUserProvider currentUser
    ) {
        this.fiberRepository = fiberRepository;
        this.terminationRepository = terminationRepository;
        this.currentUser = currentUser;
        this.looseTubeRepository = looseTubeRepository;
        this.cableRepository = cableRepository;
        this.entityManager = entityManager;
    }

    public CableResponse create(CableRequest request) {
        CableAssetEntity cable = new CableAssetEntity();
        cable.setCreatedBy(currentUser.current().id());
        apply(cable, request);
        cableRepository.saveAndFlush(cable);
        entityManager.refresh(cable);
        return toResponse(cable);
    }

    @Transactional(readOnly = true)
    public List<CableResponse> findAll() {
        return cableRepository.findAll().stream().map(this::toResponse).toList();
    }

    @Transactional(readOnly = true)
    public CableResponse findById(UUID id) {
        return toResponse(getCable(id));
    }

    public CableResponse update(UUID id, CableRequest request) {
        CableAssetEntity cable = getCable(id);
        if (request.fiberCapacity() < looseTubeRepository.sumCapacityByCable(id)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                "Cable fiber capacity is below the total capacity of its tubes");
        }
        apply(cable, request);
        cableRepository.saveAndFlush(cable);
        entityManager.refresh(cable);
        return toResponse(cable);
    }

    /**
     * Exclui o cabo com seus tubos, fibras e pontas (as ligações às caixas e à OLT saem por cascata no banco).
     * Bloqueado se alguma fibra estiver ligada (ponta conectada, porta ou conexão) ou reservada.
     */
    public void delete(UUID id) {
        CableAssetEntity cable = getCable(id);
        List<FiberEntity> fibers = fiberRepository.findAllByCable_IdOrderByAbsoluteNumberAsc(id);
        boolean connected = terminationRepository.existsConnectedFiberInCable(id)
            || (!fibers.isEmpty() && terminationRepository
                .findAllByFiber_IdIn(fibers.stream().map(FiberEntity::getId).toList()).stream()
                .anyMatch(end -> end.getStatus() == TerminationStatusEnum.CONNECTED));
        if (connected) {
            throw conflict("Cable has connected fibers");
        }
        if (fibers.stream().anyMatch(fiber -> fiber.getStatus() == FiberStatusEnum.RESERVED)) {
            throw conflict("Cable has reserved fibers");
        }
        if (!fibers.isEmpty()) {
            terminationRepository.deleteAll(
                terminationRepository.findAllByFiber_IdIn(fibers.stream().map(FiberEntity::getId).toList()));
            fiberRepository.deleteAll(fibers);
            fiberRepository.flush();
        }
        looseTubeRepository.deleteAll(looseTubeRepository.findAllByCable_IdOrderByTubeNumberAsc(id));
        looseTubeRepository.flush();
        cableRepository.delete(cable);
    }

    private CableAssetEntity getCable(UUID id) {
        return cableRepository.findById(id)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Cable not found"));
    }

    private void apply(CableAssetEntity cable, CableRequest request) {
        cable.setName(request.name());
        cable.setDescription(request.description());
        cable.setRole(request.role());
        cable.setUsageStatus(request.usageStatus() == null
            ? InfrastructureStatusEnum.PLANNED : request.usageStatus());
        cable.setManufacturer(request.manufacturer());
        cable.setModel(request.model());
        cable.setFiberCapacity(request.fiberCapacity());
        cable.setLocation(GeometryMapper.toLineString(request.coordinates()));
    }

    private CableResponse toResponse(CableAssetEntity cable) {
        return new CableResponse(
            cable.getId(), cable.getName(), cable.getDescription(), cable.getRole(),
            cable.getUsageStatus(), cable.getManufacturer(), cable.getModel(),
            cable.getFiberCapacity(), cable.getLengthMeters(),
            GeometryMapper.fromLineString(cable.getLocation())
        );
    }
}
