package com.company.inventory.background.infrastructure;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

interface OutboxEventRepository extends JpaRepository<OutboxEventEntity, UUID> {
}

