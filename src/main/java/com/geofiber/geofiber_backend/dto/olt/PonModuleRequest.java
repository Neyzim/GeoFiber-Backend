package com.geofiber.geofiber_backend.dto.olt;

import com.geofiber.geofiber_backend.enums.olt.PonBudgetClassEnum;
import com.geofiber.geofiber_backend.enums.olt.PonTechnologyEnum;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record PonModuleRequest(
    @Schema(example = "Huawei C+ 4 dBm") @NotBlank @Size(max = 80) String name,
    @NotNull PonTechnologyEnum technology,
    @Schema(description = "Classe da tecnologia: GPON B_PLUS, C_PLUS, C_PLUS_PLUS; XGS_PON N1, N2, E1")
    @NotNull PonBudgetClassEnum budgetClass,
    @Schema(description = "Potência de saída (a mínima da classe ou a do fabricante), em dBm", example = "3")
    @NotNull @DecimalMin("-10") @DecimalMax("15") Double txPowerDbm,
    @Schema(description = "Sensibilidade da ONU da mesma classe, em dBm", example = "-30")
    @NotNull @DecimalMin("-40") @DecimalMax("-10") Double onuSensitivityDbm
) {
}
