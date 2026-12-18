package com.geofiber.geofiber_backend.services.splitter;

import com.geofiber.geofiber_backend.enums.SplitterRatioEnum;

import java.util.List;
import java.util.Map;

import static com.geofiber.geofiber_backend.services.common.ServiceErrors.badRequest;

/**
 * Porcentagem de cada saída do splitter desbalanceado e perda padrão de uma saída (RN-48). Os valores
 * são referências (PLC); a perda do fabricante, gravada na porta, sempre vence.
 */
final class SplitterShares {
    /** Excesso somado à perda ideal do desbalanceado, em dB. */
    static final double UNBALANCED_EXCESS_DB = 0.5;
    /** Diferença aceita entre a soma das porcentagens e 100. */
    static final double SUM_TOLERANCE = 0.5;

    private static final Map<SplitterRatioEnum, Double> BALANCED_LOSS_DB = Map.of(
        SplitterRatioEnum.RATIO_1_2, 3.7,
        SplitterRatioEnum.RATIO_1_4, 7.3,
        SplitterRatioEnum.RATIO_1_8, 10.5,
        SplitterRatioEnum.RATIO_1_16, 13.7,
        SplitterRatioEnum.RATIO_1_32, 17.1,
        SplitterRatioEnum.RATIO_1_64, 20.5);

    private SplitterShares() {
    }

    /**
     * Confere as porcentagens pedidas: o balanceado não aceita; o desbalanceado precisa de uma por saída,
     * cada uma entre 0 e 100 (exclusive), somando 100. {@code required}: ausência também é erro.
     */
    static void validate(SplitterRatioEnum ratio, boolean balanced, List<Double> shares, boolean required) {
        boolean present = shares != null && !shares.isEmpty();
        if (balanced) {
            if (present) {
                throw badRequest("Balanced splitters take no output shares");
            }
            return;
        }
        if (!present) {
            if (required) {
                throw badRequest("Unbalanced splitters need the share of each output");
            }
            return;
        }
        if (shares.size() != ratio.getOutputCount()) {
            throw badRequest("Output shares must have " + ratio.getOutputCount() + " values");
        }
        if (shares.stream().anyMatch(share -> share == null || share <= 0 || share >= 100)) {
            throw badRequest("Each output share must be between 0 and 100");
        }
        double sum = shares.stream().mapToDouble(Double::doubleValue).sum();
        if (Math.abs(sum - 100) > SUM_TOLERANCE) {
            throw badRequest("Output shares must add up to 100");
        }
    }

    /**
     * Perda padrão de uma saída, em dB, com duas casas: balanceado pela tabela da divisão; desbalanceado
     * por {@code 10·log10(100 / porcentagem) + excesso}; sem porcentagem (desbalanceado antigo), nula.
     */
    static Double defaultLossDb(SplitterRatioEnum ratio, boolean balanced, Double sharePercent) {
        if (balanced) {
            return BALANCED_LOSS_DB.get(ratio);
        }
        if (sharePercent == null) {
            return null;
        }
        double loss = 10 * Math.log10(100 / sharePercent) + UNBALANCED_EXCESS_DB;
        return Math.round(loss * 100) / 100.0;
    }
}
