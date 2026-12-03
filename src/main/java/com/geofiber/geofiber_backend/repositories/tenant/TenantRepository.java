package com.geofiber.geofiber_backend.repositories.tenant;

import com.geofiber.geofiber_backend.entities.tenant.TenantEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface TenantRepository extends JpaRepository<TenantEntity, UUID> {
}
