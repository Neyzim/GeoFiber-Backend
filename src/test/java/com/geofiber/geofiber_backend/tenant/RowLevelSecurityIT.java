package com.geofiber.geofiber_backend.tenant;

import com.geofiber.geofiber_backend.enums.user.UserRoleEnum;
import com.geofiber.geofiber_backend.repositories.splice.SpliceRepository;
import com.geofiber.geofiber_backend.security.TenantContext;
import com.geofiber.geofiber_backend.support.IntegrationTest;
import com.geofiber.geofiber_backend.support.NetworkWiring;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * A segunda barreira: o próprio PostgreSQL esconde as linhas de outro provedor, mesmo em SQL nativo
 * que não filtra nada. O banco de teste roda como superusuário; o papel {@code geofiber_tenant} da
 * transação é o que faz a política valer.
 */
class RowLevelSecurityIT extends IntegrationTest {

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private SpliceRepository splices;

    private TransactionTemplate tx;
    private UUID tenantB;

    @BeforeEach
    void setUp() {
        tx = new TransactionTemplate(transactionManager);
        tenantB = newTenant("Provedor B");
        newUser("admin-b@teste.com", tenantB, UserRoleEnum.ADMIN);
        fx.olt();
    }

    @Test
    void nativeSelectSeesOnlyCurrentTenant() {
        assertEquals(0, countOltsAs(tenantB));
        assertEquals(1, countOltsAs(tenantId));
    }

    @Test
    void noTenantSeesNothing() {
        Integer count = tx.execute(status -> {
            jdbc.execute("SET LOCAL ROLE geofiber_tenant");
            return jdbc.queryForObject("SELECT count(*) FROM network_olt", Integer.class);
        });

        assertEquals(0, count);
    }

    @Test
    void insertWithOtherTenantIdIsRejected() {
        assertThrows(DataAccessException.class, () -> TenantContext.runAs(tenantB, () -> tx.executeWithoutResult(status ->
            jdbc.update("INSERT INTO network_olt (id, name, usage_status, geom, tenant_id) VALUES (?, 'OLT-X', 'PLANNED', "
                + "ST_SetSRID(ST_MakePoint(-46.6, -23.5), 4326), ?)", UUID.randomUUID(), tenantId))));
    }

    @Test
    void previousTenantDoesNotLeakIntoNextTransaction() {
        countOltsAs(tenantId);

        Integer[] count = new Integer[1];
        String setting = tx.execute(status -> {
            jdbc.execute("SET LOCAL ROLE geofiber_tenant");
            count[0] = jdbc.queryForObject("SELECT count(*) FROM network_olt", Integer.class);
            return jdbc.queryForObject("SELECT NULLIF(current_setting('app.tenant_id', true), '')", String.class);
        });

        assertNull(setting);
        assertEquals(0, count[0]);
    }

    @Test
    void nativeRepositoryQueryIsFiltered() {
        NetworkWiring wiring = new NetworkWiring(fx, jdbc);
        UUID box = wiring.box("CEO-RLS", "CEO");
        UUID tray = fx.tray(box, 1, 12);
        UUID cable = wiring.cable("CABO-RLS", 12);
        fx.attachToBox(cable, box);
        wiring.fusion(box, tray, 1, wiring.fiberIn(cable, 1), wiring.fiberIn(cable, 2));

        Integer freeForA = TenantContext.callAs(tenantId, () -> tx.execute(s -> splices.findFirstFreePosition(tray, 12)));
        Integer freeForB = TenantContext.callAs(tenantB, () -> tx.execute(s -> splices.findFirstFreePosition(tray, 12)));

        assertEquals(2, freeForA);
        // Para B a emenda de A não existe: a posição 1 parece livre.
        assertEquals(1, freeForB);
    }

    private int countOltsAs(UUID tenant) {
        return TenantContext.callAs(tenant, () -> tx.execute(status ->
            jdbc.queryForObject("SELECT count(*) FROM network_olt", Integer.class)));
    }
}
