package com.geofiber.geofiber_backend.config;

import com.geofiber.geofiber_backend.security.AuthenticatedUser;
import com.geofiber.geofiber_backend.security.TenantContext;
import jakarta.persistence.EntityManagerFactory;
import org.hibernate.Session;
import org.springframework.orm.jpa.EntityManagerHolder;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.sql.PreparedStatement;
import java.sql.Statement;
import java.util.Optional;
import java.util.UUID;

/**
 * Abre cada transação já "dentro" do provedor da requisição: grava {@code app.tenant_id} e troca para
 * o papel {@code geofiber_tenant}, sujeito às políticas de Row Level Security (V12). Com usuário
 * autenticado, grava também {@code app.user_id}, que o histórico de alterações (V16) registra. Tudo é
 * local à transação, então não sobra na conexão quando ela volta para o pool.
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
        Optional<UUID> user = currentUserId();
        EntityManagerHolder holder =
            (EntityManagerHolder) TransactionSynchronizationManager.getResource(obtainEntityManagerFactory());
        holder.getEntityManager().unwrap(Session.class).doWork(connection -> {
            try (PreparedStatement setTenant = connection.prepareStatement("select set_config('app.tenant_id', ?, true)")) {
                setTenant.setString(1, tenant.get().toString());
                setTenant.execute();
            }
            if (user.isPresent()) {
                try (PreparedStatement setUser = connection.prepareStatement("select set_config('app.user_id', ?, true)")) {
                    setUser.setString(1, user.get().toString());
                    setUser.execute();
                }
            }
            try (Statement setRole = connection.createStatement()) {
                setRole.execute("SET LOCAL ROLE geofiber_tenant");
            }
        });
    }

    private static Optional<UUID> currentUserId() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null && authentication.getPrincipal() instanceof AuthenticatedUser user) {
            return Optional.ofNullable(user.id());
        }
        return Optional.empty();
    }
}
