package com.geofiber.geofiber_backend.tenant;

import com.geofiber.geofiber_backend.entities.tenant.TenantOwnedEntity;
import com.geofiber.geofiber_backend.support.IntegrationTest;
import jakarta.persistence.EntityManagerFactory;
import jakarta.persistence.Table;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

/** Guarda: uma tabela ou entidade de rede nova sem provedor, sem RLS ou sem política quebra este teste. */
class TenancyGuardIT extends IntegrationTest {
    /** Tabelas globais (sem provedor). Qualquer outra é tabela de rede. */
    private static final Set<String> GLOBAL = Set.of(
        "flyway_schema_history", "spatial_ref_sys", "app_user", "refresh_token", "tenant", "tenant_membership");

    @Autowired
    private EntityManagerFactory entityManagerFactory;

    @Test
    void everyNetworkTableHasTenantPolicy() {
        List<String> tables = networkTables();
        assertFalse(tables.isEmpty());
        List<String> problems = new ArrayList<>();
        for (String table : tables) {
            Integer column = jdbc.queryForObject("SELECT count(*) FROM information_schema.columns "
                + "WHERE table_schema = 'public' AND table_name = ? AND column_name = 'tenant_id'", Integer.class, table);
            Boolean rls = jdbc.queryForObject("SELECT relrowsecurity AND relforcerowsecurity FROM pg_class "
                + "WHERE relname = ? AND relnamespace = 'public'::regnamespace", Boolean.class, table);
            Integer policies = jdbc.queryForObject("SELECT count(*) FROM pg_policies WHERE schemaname = 'public' "
                + "AND tablename = ?", Integer.class, table);
            if (column != 1 || !Boolean.TRUE.equals(rls) || policies < 1) {
                problems.add(table);
            }
        }
        assertEquals(List.of(), problems);
    }

    @Test
    void everyEntityOfNetworkTableIsTenantOwned() {
        List<String> tables = networkTables();
        List<String> problems = new ArrayList<>();
        entityManagerFactory.getMetamodel().getEntities().forEach(entity -> {
            Class<?> type = entity.getJavaType();
            Table table = type.getAnnotation(Table.class);
            if (table != null && tables.contains(table.name()) && !TenantOwnedEntity.class.isAssignableFrom(type)) {
                problems.add(type.getSimpleName());
            }
        });
        assertEquals(List.of(), problems);
    }

    private List<String> networkTables() {
        return jdbc.queryForList("SELECT tablename FROM pg_tables WHERE schemaname = 'public'", String.class).stream()
            .filter(table -> !GLOBAL.contains(table))
            .sorted()
            .toList();
    }
}
