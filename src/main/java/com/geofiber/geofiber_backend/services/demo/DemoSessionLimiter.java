package com.geofiber.geofiber_backend.services.demo;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/**
 * Limita as demonstrações abertas por endereço de origem: no máximo 5 por hora (janela deslizante).
 *
 * <p>Fica em memória: vale para uma instância do backend e zera ao reiniciar. Atrás de um proxy
 * reverso, o endereço só é o do cliente com {@code server.forward-headers-strategy=native}; sem isso,
 * todos os visitantes dividem a mesma contagem.
 */
@Component
public class DemoSessionLimiter {
    public static final int MAX_PER_HOUR = 5;
    public static final Duration WINDOW = Duration.ofHours(1);
    /** Acima disso, cada chamada varre as entradas vencidas (o mapa não cresce sem limite). */
    private static final int PRUNE_THRESHOLD = 10_000;

    private final Supplier<Instant> now;
    private final Map<String, Deque<Instant>> sessions = new ConcurrentHashMap<>();

    @Autowired
    public DemoSessionLimiter() {
        this(Instant::now);
    }

    DemoSessionLimiter(Supplier<Instant> now) {
        this.now = now;
    }

    /** Registra uma sessão do endereço e devolve {@code true} se ainda cabe na janela. */
    public boolean tryAcquire(String remoteAddress) {
        Instant current = now.get();
        Instant cutoff = current.minus(WINDOW);
        if (sessions.size() > PRUNE_THRESHOLD) {
            sessions.entrySet().removeIf(entry -> {
                synchronized (entry.getValue()) {
                    return entry.getValue().stream().noneMatch(at -> at.isAfter(cutoff));
                }
            });
        }
        boolean[] allowed = {false};
        sessions.compute(remoteAddress == null ? "" : remoteAddress, (ignored, times) -> {
            Deque<Instant> deque = times == null ? new ArrayDeque<>() : times;
            synchronized (deque) {
                while (!deque.isEmpty() && !deque.peekFirst().isAfter(cutoff)) {
                    deque.pollFirst();
                }
                if (deque.size() < MAX_PER_HOUR) {
                    deque.addLast(current);
                    allowed[0] = true;
                }
            }
            return deque;
        });
        return allowed[0];
    }

    /** Zera tudo (testes). */
    public void clear() {
        sessions.clear();
    }
}
