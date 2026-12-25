package com.mantis.security;

import com.mantis.domain.OrganizationMember;
import com.mantis.domain.User;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Optional;

@Component
public class TenantContext {
    public Optional<AuthenticatedIdentity> identity() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !authentication.isAuthenticated()
                || !(authentication.getPrincipal() instanceof AuthenticatedIdentity identity)) {
            return Optional.empty();
        }
        return Optional.of(identity);
    }

    public AuthenticatedIdentity requireIdentity() {
        return identity().orElseThrow(() ->
                new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Not authenticated"));
    }

    public AuthenticatedIdentity requireTenant() {
        AuthenticatedIdentity identity = requireIdentity();
        if (identity.organizationId() == null || identity.organizationRole() == null) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Active organization required");
        }
        return identity;
    }

    public AuthenticatedIdentity requireJwt() {
        AuthenticatedIdentity identity = requireIdentity();
        if (identity.credential() != AuthenticatedIdentity.Credential.JWT) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "A user session is required");
        }
        return identity;
    }

    public void establishSoapIdentity(User user, OrganizationMember membership) {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                new AuthenticatedIdentity(user.getUsername(), user.getId(),
                        membership.getOrganization().getId(), membership.getRole(),
                        AuthenticatedIdentity.Credential.SOAP), null, List.of()));
    }
}
