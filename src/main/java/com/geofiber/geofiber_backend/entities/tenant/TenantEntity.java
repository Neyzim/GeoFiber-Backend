package com.geofiber.geofiber_backend.entities.tenant;

import com.geofiber.geofiber_backend.enums.tenant.TenantKindEnum;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;
import java.util.UUID;

/** Provedor de internet: dono de uma rede, dos clientes dela e dos vínculos com usuários. */
@Entity
@Table(name = "tenant")
@Getter
@Setter
@NoArgsConstructor
public class TenantEntity {
    /** Provedor criado pela migração V9 para os dados que já existiam. */
    public static final UUID INITIAL_ID = UUID.fromString("7e9a4c1e-0d6b-4c7f-9a51-3f2a1b000001");

    @Id
    private UUID id = UUID.randomUUID();

    @Column(nullable = false, length = 160)
    private String name;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private TenantKindEnum kind = TenantKindEnum.STANDARD;

    @Column(nullable = false)
    private boolean active = true;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    /** Só em provedor de demonstração. */
    /** O catálogo de módulos da porta PON já ganhou as classes genéricas (RN-49). */
    @Column(name = "pon_modules_seeded", nullable = false)
    private boolean ponModulesSeeded;

    @Column(name = "expires_at")
    private Instant expiresAt;
}
