package com.company.inventory.common.config;

import com.company.inventory.common.application.CurrentActorProvider;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.domain.AuditorAware;
import org.springframework.data.jpa.repository.config.EnableJpaAuditing;

import java.util.Optional;
import java.util.UUID;

/**
 * Enables Spring Data JPA auditing for {@code @CreatedDate}, {@code @LastModifiedDate},
 * {@code @CreatedBy}, and {@code @LastModifiedBy}.
 */
@Configuration(proxyBeanMethods = false)
@EnableJpaAuditing(auditorAwareRef = "auditorAware")
public class JpaAuditingConfig {

    @Bean
    public AuditorAware<UUID> auditorAware(ObjectProvider<CurrentActorProvider> actorProvider) {
        return () -> Optional.ofNullable(actorProvider.getIfAvailable())
                .flatMap(CurrentActorProvider::getCurrentActorId);
    }
}
