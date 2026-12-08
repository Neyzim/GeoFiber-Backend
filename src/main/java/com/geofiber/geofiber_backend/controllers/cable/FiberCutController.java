package com.geofiber.geofiber_backend.controllers.cable;

import com.geofiber.geofiber_backend.dto.cable.FiberCutRequest;
import com.geofiber.geofiber_backend.dto.cable.FiberCutResponse;
import com.geofiber.geofiber_backend.services.cable.FiberCutService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@Tag(name = "Tubos e fibras")
@RequestMapping("/api/v1/fibers/{fiberId}/cuts")
public class FiberCutController {
    private final FiberCutService cuts;

    public FiberCutController(FiberCutService cuts) {
        this.cuts = cuts;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Corta a fibra numa caixa de passagem do cabo (sangria): a fibra vira dois pedaços, com pontas livres na caixa")
    public FiberCutResponse cut(@PathVariable UUID fiberId, @Valid @RequestBody FiberCutRequest request) {
        return cuts.cut(fiberId, request.boxId());
    }

    @DeleteMapping("/{boxId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Desfaz o corte da fibra na caixa (as duas pontas do corte precisam estar livres)")
    public void uncut(@PathVariable UUID fiberId, @PathVariable UUID boxId) {
        cuts.uncut(fiberId, boxId);
    }
}
