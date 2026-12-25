package com.mantis.web;

import com.mantis.domain.User;
import com.mantis.dto.Dtos.*;
import com.mantis.repo.UserRepository;
import com.mantis.security.ClientIp;
import com.mantis.security.CurrentUser;
import com.mantis.security.LoginAttemptService;
import com.mantis.security.JwtService;
import com.mantis.security.AuthenticatedIdentity;
import com.mantis.security.TenantContext;
import com.mantis.domain.Organization;
import com.mantis.domain.OrganizationMember;
import com.mantis.service.OrganizationService;
import com.mantis.service.Mapper;
import com.mantis.service.PasswordService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** login.php / account_update.php */
@RestController
@RequestMapping("/api/auth")
@Transactional
public class AuthController {
    private final UserRepository users;
    private final PasswordService passwords;
    private final JwtService jwt;
    private final CurrentUser current;
    private final LoginAttemptService attempts;
    private final OrganizationService organizations;
    private final TenantContext tenant;

    public AuthController(UserRepository users, PasswordService passwords, JwtService jwt, CurrentUser current,
                          LoginAttemptService attempts, OrganizationService organizations, TenantContext tenant) {
        this.users = users; this.passwords = passwords; this.jwt = jwt; this.current = current;
        this.attempts = attempts; this.organizations = organizations; this.tenant = tenant;
    }

    @PostMapping("/login")
    public LoginResponse login(@Valid @RequestBody LoginRequest r) {
        String username = r.username().trim();
        String ip = ClientIp.current();
        attempts.check(username, ip);                                   // 429 while locked
        User candidate = users.findByUsername(username).filter(User::isEnabled).orElse(null);
        boolean ok = candidate != null ? passwords.verify(candidate, r.password()) : passwords.burn(r.password());
        if (!ok) {
            attempts.failure(username, ip);
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid username or password");
        }
        attempts.success(username, ip);
        User u = candidate;
        u.setLastVisit(Instant.now());
        u.setLoginCount(u.getLoginCount() + 1);
        Long organizationId = organizations.singleActiveMembership(u.getId())
                .map(member -> member.getOrganization().getId()).orElse(null);
        return new LoginResponse(jwt.generate(u.getUsername(), organizationId), Mapper.user(u));
    }

    @GetMapping("/me")
    public UserView me() {
        User user = current.get();
        List<OrganizationMembershipView> membershipViews = organizations.activeMemberships(user.getId()).stream()
                .map(this::membershipView).toList();
        Long activeId = tenant.identity().map(AuthenticatedIdentity::organizationId).orElse(null);
        OrganizationMembershipView active = membershipViews.stream()
                .filter(membership -> membership.id().equals(activeId)).findFirst().orElse(null);
        UserView userView = Mapper.user(user);
        return new UserView(userView.id(), userView.username(), userView.realname(), userView.email(),
                userView.accessLevel(), userView.enabled(), userView.protectedUser(), userView.dateCreated(),
                userView.lastVisit(), userView.emailEnabled(), active, membershipViews);
    }

    @PostMapping("/switch-organization")
    public OrganizationSwitchResponse switchOrganization(@Valid @RequestBody OrganizationSwitchRequest request) {
        tenant.requireJwt();
        User user = current.get();
        OrganizationMember member = organizations.requireActiveMembership(request.organizationId(), user.getId());
        Organization organization = member.getOrganization();
        OrganizationMembershipView view = membershipView(member);
        return new OrganizationSwitchResponse(jwt.generate(user.getUsername(), organization.getId()), view,
                member.getRole());
    }

    @PutMapping("/preferences")
    public UserView preferences(@RequestBody Preferences p) {
        User u = current.get();
        if (p.emailEnabled() != null) u.setEmailEnabled(p.emailEnabled());
        return Mapper.user(u);
    }

    @PostMapping("/change-password")
    public Map<String, String> changePassword(@Valid @RequestBody ChangePassword r) {
        User u = current.get();
        String ip = ClientIp.current();
        attempts.check(u.getUsername(), ip);
        if (!passwords.verify(u, r.currentPassword())) {
            attempts.failure(u.getUsername(), ip);
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Current password is wrong");
        }
        attempts.success(u.getUsername(), ip);
        u.setPassword(passwords.encode(r.newPassword()));
        return Map.of("message", "Password changed");
    }

    private OrganizationMembershipView membershipView(OrganizationMember member) {
        Organization organization = member.getOrganization();
        return new OrganizationMembershipView(organization.getId(), organization.getName(), organization.getSlug(),
                member.getRole());
    }
}
