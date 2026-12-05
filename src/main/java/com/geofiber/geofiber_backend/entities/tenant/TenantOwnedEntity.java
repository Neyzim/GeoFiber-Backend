package com.geofiber.geofiber_backend.entities.tenant;

import jakarta.persistence.Column;
import jakarta.persistence.MappedSuperclass;
import lombok.Getter;
import org.hibernate.annotations.TenantId;

import java.util.UUID;

/**
 * Base de toda entidade de rede: o provedor dono da linha. O Hibernate preenche o valor a partir do
 * provedor da requisição e filtra as consultas por ele; o banco confere de novo (Row Level Security).
 */
@MappedSuperclass
@Getter
public abstract class TenantOwnedEntity {
    @TenantId
    @Column(name = "tenant_id", nullable = false, updatable = false)
    private UUID tenantId;
}
