package com.company.inventory.customer.infrastructure;

import com.company.inventory.customer.domain.CustomerAccountEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

interface CustomerAccountRepository extends JpaRepository<CustomerAccountEntity, UUID> {

    @Query("SELECT c FROM CustomerAccountEntity c WHERE LOWER(c.email) = LOWER(:email)")
    Optional<CustomerAccountEntity> findByEmailIgnoreCase(@Param("email") String email);

    @Query("SELECT CASE WHEN COUNT(c) > 0 THEN true ELSE false END FROM CustomerAccountEntity c WHERE LOWER(c.email) = LOWER(:email)")
    boolean existsByEmailIgnoreCase(@Param("email") String email);
}

