package com.geofiber.geofiber_backend.config;

import jakarta.persistence.EntityManagerFactory;
import org.hibernate.cfg.AvailableSettings;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.boot.hibernate.autoconfigure.HibernatePropertiesCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Liga o filtro de provedor do Hibernate ({@code @TenantId}) e o RLS do banco ao provedor da requisição. */
@Configuration
public class HibernateTenancyConfig {

    /** Substitui o gerenciador de transação padrão do Spring Boot (ver {@link TenantAwareTransactionManager}). */
    @Bean
    PlatformTransactionManager transactionManager(EntityManagerFactory entityManagerFactory) {
        return new TenantAwareTransactionManager(entityManagerFactory);
    }

    @Bean
    HibernatePropertiesCustomizer tenantIdentifierResolverCustomizer() {
        return properties -> properties.put(AvailableSettings.MULTI_TENANT_IDENTIFIER_RESOLVER,
            new TenantIdentifierResolver());
    }
}
