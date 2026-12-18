package com.geofiber.geofiber_backend.enums.trace;

/** Situação de uma saída de splitter no resumo da descida. */
public enum TraceBranchStatusEnum {
    CUSTOMERS,
    FREE,
    BROKEN,
    /** Ramo ligado (passa por cabo) que ainda não chega a nenhum cliente. */
    CONNECTED,
    /** O limite de passos foi atingido nesta saída (ou antes dela): a contagem não é final; abra a saída. */
    TRUNCATED
}
