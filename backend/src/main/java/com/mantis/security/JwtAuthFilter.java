package com.mantis.security;

import com.mantis.domain.User;
import com.mantis.repo.UserRepository;
import com.mantis.service.ApiTokenService;
import com.mantis.service.OrganizationService;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;
import java.io.IOException;
import java.util.List;
import java.util.Optional;

/**
 * Built manually in SecurityConfig (NOT a @Component, otherwise Boot also registers it as a servlet filter).
 *
 * <p>Authenticates two kinds of credentials:</p>
 * <ul>
 *   <li>{@code Authorization: Bearer <jwt>} — the normal web UI session token.</li>
 *   <li>{@code Authorization: <api-token>} (or {@code Bearer <api-token>}) — long-lived tokens used by
 *       external Mantis REST/SOAP clients. Only enabled when {@code app.api.token.enabled=true}.</li>
 * </ul>
 */
public class JwtAuthFilter extends OncePerRequestFilter {
    private final JwtService jwt;
    private final UserRepository users;
    private final OrganizationService organizations;
    /** null when API token authentication is disabled. */
    private final ApiTokenService apiTokens;

    public JwtAuthFilter(JwtService jwt, UserRepository users, OrganizationService organizations,
                         ApiTokenService apiTokens) {
        this.jwt = jwt;
        this.users = users;
        this.organizations = organizations;
        this.apiTokens = apiTokens;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain)
            throws ServletException, IOException {
        if (SecurityContextHolder.getContext().getAuthentication() == null) {
            String header = req.getHeader("Authorization");
            if (header != null && !header.isBlank()) {
                if (header.startsWith("Bearer ")) {
                    String token = header.substring(7).trim();
                    if (!authenticateJwt(token) && apiTokens != null) authenticateApiToken(token);
                } else if (apiTokens != null) {
                    authenticateApiToken(header.trim());
                }
            }
        }
        chain.doFilter(req, res);
    }

    private boolean authenticateJwt(String token) {
        Optional<JwtService.Identity> parsed = jwt.validateIdentity(token);
        if (parsed.isEmpty()) return false;
        JwtService.Identity jwtIdentity = parsed.get();
        Optional<User> user = users.findByUsername(jwtIdentity.username()).filter(User::isEnabled);
        if (user.isEmpty()) return false;

        User account = user.get();
        var membership = jwtIdentity.organizationId() == null
                ? organizations.singleActiveMembership(account.getId())
                : organizations.activeMembership(jwtIdentity.organizationId(), account.getId());
        if (jwtIdentity.organizationId() != null && membership.isEmpty()) return false;
        membership.ifPresent(member -> setAuthentication(account, member.getOrganization().getId(),
                member.getRole(), AuthenticatedIdentity.Credential.JWT));
        if (membership.isEmpty()) {
            setAuthentication(account, null, null, AuthenticatedIdentity.Credential.JWT);
        }
        return true;
    }

    private void authenticateApiToken(String token) {
        apiTokens.validate(token).ifPresent(validated -> setAuthentication(validated.user(),
                validated.organizationId(), validated.organizationRole(), AuthenticatedIdentity.Credential.API_TOKEN));
    }

    private void setAuthentication(User user, Long organizationId, com.mantis.domain.OrganizationRole role,
                                   AuthenticatedIdentity.Credential credential) {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(new AuthenticatedIdentity(user.getUsername(), user.getId(),
                        organizationId, role, credential), null, List.of()));
    }
}
