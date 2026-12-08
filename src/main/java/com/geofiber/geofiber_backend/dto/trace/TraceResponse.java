package com.geofiber.geofiber_backend.dto.trace;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.geofiber.geofiber_backend.dto.geo.CoordinateDto;
import com.geofiber.geofiber_backend.enums.OpticalColorEnum;
import com.geofiber.geofiber_backend.enums.trace.TraceBranchStatusEnum;
import com.geofiber.geofiber_backend.enums.trace.TraceBreakReasonEnum;
import com.geofiber.geofiber_backend.enums.trace.TraceDirectionEnum;
import com.geofiber.geofiber_backend.enums.trace.TraceItemKindEnum;
import com.geofiber.geofiber_backend.enums.trace.TraceStatusEnum;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;
import java.util.UUID;

/** Caminho do sinal a partir de um ponto da rede. Campos sem valor saem ausentes do JSON. */
public record TraceResponse(
    TraceItem start,
    TraceDirectionEnum direction,
    TraceStatusEnum status,
    List<TraceStep> steps,
    List<TraceBreak> breaks,
    @Schema(description = "Só no rastreio de splitter (ou que desce até um): resumo de cada saída")
    List<TraceBranch> branches,
    @Schema(description = "Clientes alcançados pelo caminho (descida até porta de atendimento)")
    List<TraceCustomer> customers
) {
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record TraceItem(TraceItemKindEnum kind, UUID id, String label, List<CoordinateDto> coordinates) {
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record TraceStep(
        TraceItemKindEnum kind, UUID id, String label,
        FiberInfo fiber, TracePosition position, List<CoordinateDto> coordinates,
        @Schema(description = "Identificador do passo nesta resposta (índice na lista, em pré-ordem)") String stepId,
        @Schema(description = "stepId do passo de onde este vem; ausente no primeiro passo e nos ramos do splitter inicial") String parentStepId,
        @Schema(description = "Só no primeiro passo de um ramo: a saída do splitter pai (1..N)") Integer outputNumber,
        @Schema(description = "Só em passo de cabo: comprimento do pedaço percorrido, em metros") Long lengthMeters,
        @Schema(description = "Perda registrada: da fusão/conector no passo de caixa, da saída do splitter no primeiro passo do ramo") Double attenuationDb
    ) {
        public TraceStep(TraceItemKindEnum kind, UUID id, String label,
                         FiberInfo fiber, TracePosition position, List<CoordinateDto> coordinates) {
            this(kind, id, label, fiber, position, coordinates, null, null, null, null, null);
        }

        /** O mesmo passo, posto na árvore; a perda da saída do splitter, quando vem, vale para o passo. */
        public TraceStep inTree(String stepId, String parentStepId, Integer outputNumber, Double outputAttenuationDb) {
            return new TraceStep(kind, id, label, fiber, position, coordinates, stepId, parentStepId, outputNumber,
                lengthMeters, outputAttenuationDb != null ? outputAttenuationDb : attenuationDb);
        }
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record FiberInfo(OpticalColorEnum color, int number, OpticalColorEnum tube) {
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record TracePosition(int tray, int number) {
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record TraceBreak(
        TraceBreakReasonEnum reason, TraceItem at,
        @Schema(description = "Saída do primeiro splitter da descida em que a quebra aconteceu; ausente no tronco") Integer branchOutput
    ) {
        public TraceBreak(TraceBreakReasonEnum reason, TraceItem at) {
            this(reason, at, null);
        }
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record TraceBranch(int outputNumber, TraceBranchStatusEnum status, int customerCount, UUID traceRef) {
    }

    public record TraceCustomer(UUID id, String name) {
    }
}
