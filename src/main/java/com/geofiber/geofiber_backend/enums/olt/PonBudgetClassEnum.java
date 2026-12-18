package com.geofiber.geofiber_backend.enums.olt;

/** Classe de orçamento óptico do módulo, de uma tecnologia só (RN-49). */
public enum PonBudgetClassEnum {
    B_PLUS(PonTechnologyEnum.GPON),
    C_PLUS(PonTechnologyEnum.GPON),
    C_PLUS_PLUS(PonTechnologyEnum.GPON),
    N1(PonTechnologyEnum.XGS_PON),
    N2(PonTechnologyEnum.XGS_PON),
    E1(PonTechnologyEnum.XGS_PON);

    private final PonTechnologyEnum technology;

    PonBudgetClassEnum(PonTechnologyEnum technology) {
        this.technology = technology;
    }

    public PonTechnologyEnum getTechnology() {
        return technology;
    }
}
