package com.geofiber.geofiber_backend.entities.olt;

import com.geofiber.geofiber_backend.entities.tenant.TenantOwnedEntity;
import com.geofiber.geofiber_backend.enums.olt.PonBudgetClassEnum;
import com.geofiber.geofiber_backend.enums.olt.PonTechnologyEnum;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.util.UUID;

/** Módulo (SFP) que uma porta PON pode usar, do catálogo do provedor (RN-49). */
@Entity
@Table(name = "pon_module")
@Getter
@Setter
@NoArgsConstructor
public class PonModuleEntity extends TenantOwnedEntity {
    @Id
    private UUID id = UUID.randomUUID();

    @Column(nullable = false, length = 80)
    private String name;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private PonTechnologyEnum technology;

    @Enumerated(EnumType.STRING)
    @Column(name = "budget_class", nullable = false, length = 16)
    private PonBudgetClassEnum budgetClass;

    /** Potência de saída, a mínima da classe, em dBm. */
    @Column(name = "tx_power_dbm", nullable = false)
    private double txPowerDbm;

    /** Sensibilidade da ONU da mesma classe, em dBm: o limite do sinal que chega. */
    @Column(name = "onu_sensitivity_dbm", nullable = false)
    private double onuSensitivityDbm;
}
