package com.geofiber.geofiber_backend.repositories.tenant;

import com.geofiber.geofiber_backend.entities.tenant.TenantMembershipEntity;
import com.geofiber.geofiber_backend.enums.tenant.TenantKindEnum;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface TenantMembershipRepository extends JpaRepository<TenantMembershipEntity, UUID> {

    /** Condição de acesso: usuário ativo, vínculo ativo, provedor ativo e, se demonstração, não vencido. */
    String USABLE = "m.active = true and m.user.active = true and m.tenant.active = true "
        + "and (m.tenant.expiresAt is null or m.tenant.expiresAt > CURRENT_TIMESTAMP)";

    @Query("select m from TenantMembershipEntity m join fetch m.tenant "
        + "where m.user.id = :userId and m.tenant.id = :tenantId and " + USABLE)
    Optional<TenantMembershipEntity> findActive(@Param("userId") UUID userId, @Param("tenantId") UUID tenantId);

    @Query("select m from TenantMembershipEntity m join fetch m.user where m.tenant.id = :tenantId "
        + "order by lower(m.user.name), m.user.id")
    List<TenantMembershipEntity> findByTenantIdOrderByUserNameAsc(@Param("tenantId") UUID tenantId);

    @Query("select m from TenantMembershipEntity m join fetch m.user join fetch m.tenant "
        + "where m.user.id = :userId and m.tenant.id = :tenantId")
    Optional<TenantMembershipEntity> findByUserIdAndTenantId(@Param("userId") UUID userId,
                                                             @Param("tenantId") UUID tenantId);

    /** Todos os vínculos com usuário e provedor, para a lista de contas da plataforma. */
    @Query("select m from TenantMembershipEntity m join fetch m.user join fetch m.tenant "
        + "order by lower(m.tenant.name), m.tenant.id")
    List<TenantMembershipEntity> findAllWithTenant();

    @Query("select m from TenantMembershipEntity m join fetch m.tenant where m.user.id = :userId "
        + "order by lower(m.tenant.name), m.tenant.id")
    List<TenantMembershipEntity> findAllWithTenantByUserId(@Param("userId") UUID userId);

    long countByUserIdAndTenantIdNot(UUID userId, UUID tenantId);

    /** Vínculos do usuário em provedores do tipo indicado (ativos ou não). */
    long countByUserIdAndTenantKind(UUID userId, TenantKindEnum kind);

    long countByTenantId(UUID tenantId);

    /** Vínculos que dão acesso, pelo nome do provedor. */
    @Query("select m from TenantMembershipEntity m join fetch m.tenant "
        + "where m.user.id = :userId and " + USABLE + " order by lower(m.tenant.name), m.tenant.id")
    List<TenantMembershipEntity> findUsableByUser(@Param("userId") UUID userId);
}
