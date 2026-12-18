package com.geofiber.geofiber_backend.repositories.olt;

import com.geofiber.geofiber_backend.entities.olt.PonModuleEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface PonModuleRepository extends JpaRepository<PonModuleEntity, UUID> {
    List<PonModuleEntity> findAllByOrderByTechnologyAscTxPowerDbmAscNameAsc();

    boolean existsByNameIgnoreCase(String name);

    boolean existsByNameIgnoreCaseAndIdNot(String name, UUID id);
}
