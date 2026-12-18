package com.geofiber.geofiber_backend.repositories.tenant;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.util.Optional;
import com.geofiber.geofiber_backend.entities.tenant.TenantEntity;
import com.geofiber.geofiber_backend.enums.tenant.TenantKindEnum;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface TenantRepository extends JpaRepository<TenantEntity, UUID> {
    /** O provedor travado até o fim da transação (semear o catálogo de módulos uma vez só, RN-49). */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select t from TenantEntity t where t.id = :id")
    Optional<TenantEntity> findByIdForUpdate(@Param("id") UUID id);

    long countByKindAndExpiresAtAfter(TenantKindEnum kind, Instant now);

    List<TenantEntity> findByKindAndExpiresAtLessThanEqual(TenantKindEnum kind, Instant moment);
}
