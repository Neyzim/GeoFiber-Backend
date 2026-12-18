package com.geofiber.geofiber_backend.controllers.olt;

import com.geofiber.geofiber_backend.dto.olt.PonModuleRequest;
import com.geofiber.geofiber_backend.dto.olt.PonModuleResponse;
import com.geofiber.geofiber_backend.services.olt.PonModuleService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@Tag(name = "Módulos da porta PON", description = "Catálogo de módulos (SFP) do provedor (RN-49).")
@RequestMapping("/api/v1/pon-modules")
public class PonModuleController {
    private final PonModuleService service;

    public PonModuleController(PonModuleService service) {
        this.service = service;
    }

    @GetMapping
    @Operation(summary = "Lista o catálogo do provedor",
        description = "Na primeira leitura, o catálogo nasce com as classes genéricas (GPON B+, C+, C++; XGS-PON N1, N2, E1).")
    public List<PonModuleResponse> list() {
        return service.list();
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Cadastra um módulo (só administrador)")
    public PonModuleResponse create(@Valid @RequestBody PonModuleRequest request) {
        return service.create(request);
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Altera um módulo (só administrador)")
    public PonModuleResponse update(@PathVariable UUID id, @Valid @RequestBody PonModuleRequest request) {
        return service.update(id, request);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Exclui um módulo que nenhuma porta usa (só administrador)")
    public void delete(@PathVariable UUID id) {
        service.delete(id);
    }
}
