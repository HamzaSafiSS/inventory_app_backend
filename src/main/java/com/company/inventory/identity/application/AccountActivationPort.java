package com.company.inventory.identity.application;

import java.util.UUID;

public interface AccountActivationPort {

    String createActivationToken(String principalType, UUID principalId);

    UUID consumeActivationToken(String principalType, String rawToken);
}

