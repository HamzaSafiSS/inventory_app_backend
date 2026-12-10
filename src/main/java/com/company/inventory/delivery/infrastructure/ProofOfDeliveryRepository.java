package com.company.inventory.delivery.infrastructure;

import com.company.inventory.delivery.domain.ProofOfDeliveryEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

interface ProofOfDeliveryRepository extends JpaRepository<ProofOfDeliveryEntity, UUID> {

    Optional<ProofOfDeliveryEntity> findByCompanyIdAndDeliveryId(UUID companyId, UUID deliveryId);
}

