package com.mantis.security;

import com.mantis.domain.OrganizationRole;
import org.springframework.security.core.AuthenticatedPrincipal;

public record AuthenticatedIdentity(String username, Long userId, Long organizationId,
                                    OrganizationRole organizationRole, Credential credential)
        implements AuthenticatedPrincipal {
    public enum Credential {
        JWT,
        API_TOKEN,
        SOAP
    }

    @Override
    public String getName() {
        return username;
    }
}
