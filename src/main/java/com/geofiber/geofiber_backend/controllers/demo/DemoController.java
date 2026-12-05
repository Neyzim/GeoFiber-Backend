package com.geofiber.geofiber_backend.controllers.demo;

import com.geofiber.geofiber_backend.controllers.auth.AuthCookies;
import com.geofiber.geofiber_backend.dto.auth.TokenResponse;
import com.geofiber.geofiber_backend.dto.demo.DemoStatusResponse;
import com.geofiber.geofiber_backend.security.CurrentUserProvider;
import com.geofiber.geofiber_backend.services.demo.DemoService;
import com.geofiber.geofiber_backend.services.demo.DemoSettings;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1/demo")
@Tag(name = "Demonstração", description = "Rede de exemplo para visitantes, sem cadastro. Pública e desligada por padrão.")
public class DemoController {
    private final DemoSettings settings;
    private final DemoService demoService;
    private final CurrentUserProvider currentUser;

    public DemoController(DemoSettings settings, DemoService demoService, CurrentUserProvider currentUser) {
        this.settings = settings;
        this.demoService = demoService;
        this.currentUser = currentUser;
    }

    @GetMapping
    @Operation(summary = "Informa se a demonstração está ligada")
    public DemoStatusResponse status() {
        return new DemoStatusResponse(settings.enabled());
    }

    @PostMapping("/sessions")
    @Operation(summary = "Abre uma demonstração",
        description = "Cria um provedor de demonstração de 24 h com a rede de exemplo e um visitante administrador, "
            + "e responde como o login (access token + cookie de refresh). Desligada: 404. Mais de 5 por hora do mesmo "
            + "endereço: 429. 50 demonstrações ativas: 503. Pedido com o token de um visitante (\"Começar de novo\"): "
            + "a demonstração anterior é apagada depois que a nova abre.")
    public ResponseEntity<TokenResponse> start(HttpServletRequest request) {
        if (!settings.enabled()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, DemoService.UNAVAILABLE);
        }
        // Atrás de proxy reverso, getRemoteAddr só é o do cliente com server.forward-headers-strategy=native.
        return AuthCookies.withCookie(demoService.start(request.getRemoteAddr(), currentUser.find().orElse(null)));
    }
}
