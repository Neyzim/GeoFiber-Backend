package com.geofiber.geofiber_backend.security;

import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Provedor da requisição atual. Preenchido pelo filtro JWT a partir do token (nunca de algo que a
 * tela envie) e limpo no fim da requisição. Sem provedor, nada de rede é lido nem gravado.
 */
public final class TenantContext {
    private static final ThreadLocal<UUID> CURRENT = new ThreadLocal<>();

    private TenantContext() {
    }

    public static Optional<UUID> current() {
        return Optional.ofNullable(CURRENT.get());
    }

    public static void set(UUID tenantId) {
        CURRENT.set(tenantId);
    }

    public static void clear() {
        CURRENT.remove();
    }

    /** Roda {@code action} como o provedor indicado e restaura o anterior. */
    public static void runAs(UUID tenantId, Runnable action) {
        callAs(tenantId, () -> {
            action.run();
            return null;
        });
    }

    public static <T> T callAs(UUID tenantId, Supplier<T> action) {
        UUID previous = CURRENT.get();
        CURRENT.set(tenantId);
        try {
            return action.get();
        } finally {
            if (previous == null) {
                CURRENT.remove();
            } else {
                CURRENT.set(previous);
            }
        }
    }
}
