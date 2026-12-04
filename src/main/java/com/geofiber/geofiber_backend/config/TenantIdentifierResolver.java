package com.geofiber.geofiber_backend.config;

import com.geofiber.geofiber_backend.security.TenantContext;
import org.hibernate.context.spi.CurrentTenantIdentifierResolver;

import java.util.UUID;

/**
 * Provedor da sessão do Hibernate = provedor da requisição. Sem provedor, devolve {@link #NONE}: as
 * consultas não acham nada e as gravações falham (nunca "todos os provedores").
 */
public class TenantIdentifierResolver implements CurrentTenantIdentifierResolver<UUID> {
    public static final UUID NONE = new UUID(0L, 0L);

    @Override
    public UUID resolveCurrentTenantIdentifier() {
        return TenantContext.current().orElse(NONE);
    }

    @Override
    public boolean validateExistingCurrentSessions() {
        return true;
    }
}
