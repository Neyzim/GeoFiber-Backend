package com.geofiber.geofiber_backend.controllers.report;

import com.geofiber.geofiber_backend.dto.report.OccupancyReportResponse;
import com.geofiber.geofiber_backend.services.report.ReportService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Tag(name = "Relatórios", description = "Dados para os relatórios em planilha.")
public class ReportController {
    private final ReportService reportService;

    public ReportController(ReportService reportService) {
        this.reportService = reportService;
    }

    @GetMapping("/api/v1/reports/occupancy")
    @Operation(summary = "Ocupação da rede",
        description = "Cada porta PON com os clientes que atende e cada CTO com as portas livres, ocupadas e indisponíveis.")
    public OccupancyReportResponse occupancy() {
        return reportService.occupancy();
    }
}
