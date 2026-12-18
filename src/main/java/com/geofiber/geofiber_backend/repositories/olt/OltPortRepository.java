package com.geofiber.geofiber_backend.repositories.olt;

import org.springframework.data.jpa.repository.Query;
import com.geofiber.geofiber_backend.entities.olt.OltPortEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface OltPortRepository extends JpaRepository<OltPortEntity, UUID> {
    List<OltPortEntity> findAllByOlt_IdOrderBySlotNumberAscPortNumberAsc(UUID oltId);

    boolean existsByOlt_Id(UUID oltId);

    long countByPonModule_Id(UUID ponModuleId);

    /** Pares (id do módulo, portas que o usam). */
    @Query("select p.ponModule.id, count(p) from OltPortEntity p where p.ponModule is not null group by p.ponModule.id")
    List<Object[]> countByPonModule();
}
