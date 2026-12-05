package com.geofiber.geofiber_backend.services.demo;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** Liga ou desliga a demonstração (propriedade {@code geofiber.demo.enabled}, variável {@code DEMO_ENABLED}). */
@Component
public class DemoSettings {
    private final boolean enabled;

    public DemoSettings(@Value("${geofiber.demo.enabled:false}") boolean enabled) {
        this.enabled = enabled;
    }

    public boolean enabled() {
        return enabled;
    }
}
