package com.geofiber.geofiber_backend.services.trace;

import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Elementos que o sinal atravessa no caminho UPSTREAM até a OLT (ou até o ponto onde para).
 * {@code order} traz cabos e caixas na ordem em que o sinal passa, do cliente para a OLT; o impacto usa
 * a ordem para saber quais cabos ficam entre um alvo e os clientes.
 */
public record UpstreamPath(Set<UUID> cableIds, Set<UUID> boxIds, Set<UUID> oltIds, Set<UUID> oltPortIds,
                           List<UUID> order) {
}
