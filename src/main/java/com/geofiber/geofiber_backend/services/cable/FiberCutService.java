package com.geofiber.geofiber_backend.services.cable;

import com.geofiber.geofiber_backend.dto.cable.FiberCutResponse;
import com.geofiber.geofiber_backend.entities.box.BoxAssetEntity;
import com.geofiber.geofiber_backend.entities.cable.CableAttachmentEntity;
import com.geofiber.geofiber_backend.entities.cable.FiberEntity;
import com.geofiber.geofiber_backend.entities.termination.FiberTerminationEntity;
import com.geofiber.geofiber_backend.enums.FiberEndEnum;
import com.geofiber.geofiber_backend.enums.FiberStatusEnum;
import com.geofiber.geofiber_backend.enums.TerminationStatusEnum;
import com.geofiber.geofiber_backend.enums.cable.CableAttachmentRoleEnum;
import com.geofiber.geofiber_backend.repositories.box.BoxRepository;
import com.geofiber.geofiber_backend.repositories.cable.CableAttachmentRepository;
import com.geofiber.geofiber_backend.repositories.cable.FiberRepository;
import com.geofiber.geofiber_backend.repositories.connection.OpticalConnectionRepository;
import com.geofiber.geofiber_backend.repositories.termination.FiberTerminationRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

import static com.geofiber.geofiber_backend.services.common.ServiceErrors.conflict;
import static com.geofiber.geofiber_backend.services.common.ServiceErrors.notFound;

/**
 * Sangria (RN-46): cortar uma fibra numa caixa de passagem do cabo e desfazer o corte.
 *
 * <p>A fibra cortada vira dois registros ("pedaços") do mesmo cabo, tubo, número e cor, cada um com as
 * suas pontas A e B. {@code startBox}/{@code endBox} dizem de onde a onde vai o pedaço (nulo = início
 * ou fim do cabo). Assim tudo o que liga "fibra + ponta" continua igual.
 */
@Service
@Transactional
public class FiberCutService {
    private final FiberRepository fibers;
    private final FiberTerminationRepository terminations;
    private final OpticalConnectionRepository connections;
    private final CableAttachmentRepository attachments;
    private final BoxRepository boxes;

    public FiberCutService(FiberRepository fibers, FiberTerminationRepository terminations,
                           OpticalConnectionRepository connections, CableAttachmentRepository attachments,
                           BoxRepository boxes) {
        this.fibers = fibers;
        this.terminations = terminations;
        this.connections = connections;
        this.attachments = attachments;
        this.boxes = boxes;
    }

    /**
     * Índices, na lista ordenada de elementos do cabo, de onde o pedaço começa e termina. A caixa de
     * um limite que não está mais na lista conta como fora (-1).
     */
    public static int[] pieceRange(FiberEntity fiber, List<CableAttachmentEntity> ordered) {
        int start = fiber.getStartBox() == null ? 0 : indexOf(ordered, fiber.getStartBox().getId());
        int end = fiber.getEndBox() == null ? ordered.size() - 1 : indexOf(ordered, fiber.getEndBox().getId());
        return new int[] {start, end};
    }

    public static int indexOf(List<CableAttachmentEntity> ordered, UUID boxId) {
        for (int i = 0; i < ordered.size(); i++) {
            BoxAssetEntity box = ordered.get(i).getBox();
            if (box != null && box.getId().equals(boxId)) {
                return i;
            }
        }
        return -1;
    }

    public FiberCutResponse cut(UUID fiberId, UUID boxId) {
        FiberEntity fiber = fibers.findById(fiberId).orElseThrow(notFound("Fiber"));
        requireCuttable(fiber);
        BoxAssetEntity box = boxes.findById(boxId).orElseThrow(notFound("Box"));
        List<CableAttachmentEntity> ordered =
            attachments.findAllByCable_IdOrderBySequenceNumberAsc(fiber.getCable().getId());
        int at = indexOf(ordered, boxId);
        int[] range = pieceRange(fiber, ordered);
        if (at < 0 || ordered.get(at).getRole() != CableAttachmentRoleEnum.PASS_THROUGH
            || at <= range[0] || at >= range[1]) {
            throw conflict("Fiber can only be cut at a pass-through box inside its piece");
        }

        FiberEntity after = new FiberEntity();
        after.setCable(fiber.getCable());
        after.setTube(fiber.getTube());
        after.setNumberInTube(fiber.getNumberInTube());
        after.setAbsoluteNumber(fiber.getAbsoluteNumber());
        after.setColor(fiber.getColor());
        after.setStatus(fiber.getStatus());
        after.setStartBox(box);
        after.setEndBox(fiber.getEndBox());
        fiber.setEndBox(box);
        fibers.saveAndFlush(after);

        FiberTerminationEntity endB = end(fiber, FiberEndEnum.B);
        if (boxId.equals(linkBoxId(endB))) {
            // Jeito antigo de "sangrar": a ponta B já está ligada nesta caixa e fica com o pedaço 1.
            newEnd(after, FiberEndEnum.B);
        } else {
            // A ponta do fim do cabo segue com o pedaço que chega lá. Gravada antes da nova (único fibra+ponta).
            endB.setFiber(after);
            terminations.saveAndFlush(endB);
            newEnd(fiber, FiberEndEnum.B);
        }
        newEnd(after, FiberEndEnum.A);
        terminations.flush();
        refreshStatus(fiber);
        refreshStatus(after);
        fibers.flush();
        return new FiberCutResponse(FiberService.toResponse(fiber), FiberService.toResponse(after));
    }

    public void uncut(UUID fiberId, UUID boxId) {
        FiberEntity fiber = fibers.findById(fiberId).orElseThrow(notFound("Fiber"));
        List<FiberEntity> pieces =
            fibers.findAllByCable_IdAndAbsoluteNumber(fiber.getCable().getId(), fiber.getAbsoluteNumber());
        FiberEntity before = pieces.stream()
            .filter(piece -> piece.getEndBox() != null && piece.getEndBox().getId().equals(boxId))
            .findFirst().orElse(null);
        FiberEntity after = pieces.stream()
            .filter(piece -> piece.getStartBox() != null && piece.getStartBox().getId().equals(boxId))
            .findFirst().orElse(null);
        if (before == null || after == null || !(before.getId().equals(fiberId) || after.getId().equals(fiberId))) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Fiber is not cut at this box");
        }
        requireCuttable(before);
        requireCuttable(after);
        FiberTerminationEntity beforeB = end(before, FiberEndEnum.B);
        FiberTerminationEntity afterA = end(after, FiberEndEnum.A);
        if (!isFree(beforeB) || !isFree(afterA)) {
            throw conflict("Cut fiber ends are in use");
        }

        FiberTerminationEntity afterB = end(after, FiberEndEnum.B);
        before.setEndBox(after.getEndBox());
        terminations.delete(beforeB);
        terminations.delete(afterA);
        terminations.flush();
        afterB.setFiber(before);
        terminations.saveAndFlush(afterB);
        fibers.delete(after);
        fibers.flush();
        refreshStatus(before);
        fibers.flush();
    }

    private static void requireCuttable(FiberEntity fiber) {
        if (fiber.getStatus() == FiberStatusEnum.BROKEN || fiber.getStatus() == FiberStatusEnum.RESERVED) {
            throw conflict("Fiber is " + fiber.getStatus() + " and cannot be cut");
        }
    }

    private FiberTerminationEntity end(FiberEntity fiber, FiberEndEnum end) {
        return terminations.findByFiber_IdAndFiberEnd(fiber.getId(), end).orElseThrow(notFound("Fiber end " + end));
    }

    private void newEnd(FiberEntity fiber, FiberEndEnum end) {
        FiberTerminationEntity termination = new FiberTerminationEntity();
        termination.setFiber(fiber);
        termination.setFiberEnd(end);
        terminations.save(termination);
    }

    /** Caixa onde a ponta está ligada (conexão, splitter ou porta de atendimento); nulo se livre ou na OLT. */
    private UUID linkBoxId(FiberTerminationEntity termination) {
        if (termination.getSplitterPort() != null) {
            return termination.getSplitterPort().getSplitter().getBox().getId();
        }
        if (termination.getServicePort() != null) {
            return termination.getServicePort().getBox().getId();
        }
        return connections.findFirstByTerminationA_IdOrTerminationB_Id(termination.getId(), termination.getId())
            .map(connection -> connection.getBox().getId())
            .orElse(null);
    }

    private boolean isFree(FiberTerminationEntity termination) {
        return termination.getStatus() == TerminationStatusEnum.AVAILABLE
            && termination.getOltPort() == null
            && termination.getSplitterPort() == null
            && termination.getServicePort() == null
            && !connections.existsByTerminationA_IdOrTerminationB_Id(termination.getId(), termination.getId());
    }

    /** Ocupada se alguma ponta do pedaço está ligada; rompida e reservada não mudam. */
    private void refreshStatus(FiberEntity fiber) {
        if (fiber.getStatus() == FiberStatusEnum.BROKEN || fiber.getStatus() == FiberStatusEnum.RESERVED) {
            return;
        }
        boolean connected = terminations.findAllByFiber_Id(fiber.getId()).stream()
            .anyMatch(item -> Objects.equals(item.getStatus(), TerminationStatusEnum.CONNECTED));
        fiber.setStatus(connected ? FiberStatusEnum.OCCUPIED : FiberStatusEnum.AVAILABLE);
    }
}
