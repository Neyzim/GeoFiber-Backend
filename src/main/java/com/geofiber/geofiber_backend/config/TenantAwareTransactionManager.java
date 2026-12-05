package com.geofiber.geofiber_backend.config;

import com.geofiber.geofiber_backend.security.TenantContext;
import jakarta.persistence.EntityManagerFactory;
import org.hibernate.Session;
import org.springframework.orm.jpa.EntityManagerHolder;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.sql.PreparedStatement;
import java.sql.Statement;
import java.util.Optional;
import java.util.UUID;

/**
 * Abre cada transação já "dentro" do provedor da requisição: grava {@code app.tenant_id} e troca para
 * o papel {@code geofiber_tenant}, sujeito às políticas de Row Level Security (V12). As duas coisas são
 * locais à transação, então não sobram na conexão quando ela volta para o pool.
 */
public class TenantAwareTransactionManager extends JpaTransactionManager {

    public TenantAwareTransactionManager(EntityManagerFactory entityManagerFactory) {
        super(entityManagerFactory);
    }

    @Override
    protected void doBegin(Object transaction, TransactionDefinition definition) {
        super.doBegin(transaction, definition);
        Optional<UUID> tenant = TenantContext.current();
        if (tenant.isEmpty()) {
            return;
        }
        EntityManagerHolder holder =
            (EntityManagerHolder) TransactionSynchronizationManager.getResource(obtainEntityManagerFactory());
        holder.getEntityManager().unwrap(Session.class).doWork(connection -> {
            try (PreparedStatement setTenant = connection.prepareStatement("select set_config('app.tenant_id', ?, true)")) {
                setTenant.setString(1, tenant.get().toString());
                setTenant.execute();
            }
            try (Statement setRole = connection.createStatement()) {
                setRole.execute("SET LOCAL ROLE geofiber_tenant");
            }
        });
    }
}
