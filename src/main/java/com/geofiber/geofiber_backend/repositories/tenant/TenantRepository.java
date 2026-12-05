package com.geofiber.geofiber_backend.repositories.tenant;

import com.geofiber.geofiber_backend.entities.tenant.TenantEntity;
import com.geofiber.geofiber_backend.enums.tenant.TenantKindEnum;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface TenantRepository extends JpaRepository<TenantEntity, UUID> {
    long countByKindAndExpiresAtAfter(TenantKindEnum kind, Instant now);

    List<TenantEntity> findByKindAndExpiresAtLessThanEqual(TenantKindEnum kind, Instant moment);
}
