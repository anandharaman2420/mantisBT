package com.mantis.web;

import com.mantis.domain.Organization;
import com.mantis.domain.OrganizationMember;
import com.mantis.domain.User;
import com.mantis.dto.Dtos.*;
import com.mantis.security.CurrentUser;
import com.mantis.security.JwtService;
import com.mantis.security.TenantContext;
import com.mantis.service.OrganizationService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

/** Tenant-scoped organization and membership administration. */
@RestController
@RequestMapping("/api/organizations")
@Transactional
public class OrganizationController {
    private final OrganizationService organizations;
    private final CurrentUser current;
    private final TenantContext tenant;
    private final JwtService jwt;

    public OrganizationController(OrganizationService organizations, CurrentUser current,
                                  TenantContext tenant, JwtService jwt) {
        this.organizations = organizations;
        this.current = current;
        this.tenant = tenant;
        this.jwt = jwt;
    }

    @GetMapping
    @Transactional(readOnly = true)
    public List<OrganizationView> list() {
        return organizations.managedMemberships(current.get().getId()).stream()
                .map(OrganizationController::view).toList();
    }

    @GetMapping("/{organizationId}")
    @Transactional(readOnly = true)
    public OrganizationView get(@PathVariable Long organizationId) {
        return view(organizations.requireOrganizationAccess(organizationId, current.get().getId()));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public OrganizationSwitchResponse create(@Valid @RequestBody OrganizationCreateRequest request) {
        tenant.requireJwt();
        OrganizationMember owner = organizations.createOrganization(current.get(), request.name(), request.slug());
        Organization organization = owner.getOrganization();
        OrganizationMembershipView membership = new OrganizationMembershipView(organization.getId(),
                organization.getName(), organization.getSlug(), owner.getRole());
        return new OrganizationSwitchResponse(jwt.generate(owner.getUser().getUsername(), organization.getId()),
                membership, owner.getRole());
    }

    @PutMapping("/{organizationId}")
    public OrganizationView update(@PathVariable Long organizationId,
                                   @Valid @RequestBody OrganizationUpdateRequest request) {
        requireSelectedOrganization(organizationId);
        Organization updated = organizations.updateName(organizationId, current.get().getId(), request.name());
        OrganizationMember member = organizations.requireOrganizationAccess(organizationId, current.get().getId());
        return new OrganizationView(updated.getId(), updated.getName(), updated.getSlug(), updated.isEnabled(),
                member.getRole(), updated.getCreatedAt());
    }

    @GetMapping("/{organizationId}/members")
    @Transactional(readOnly = true)
    public List<OrganizationMemberView> members(@PathVariable Long organizationId) {
        requireSelectedOrganization(organizationId);
        return organizations.listMembers(organizationId, current.get().getId()).stream()
                .map(OrganizationController::memberView).toList();
    }

    @PostMapping("/{organizationId}/members")
    @ResponseStatus(HttpStatus.CREATED)
    public OrganizationMemberView addMember(@PathVariable Long organizationId,
                                            @Valid @RequestBody OrganizationMemberCreateRequest request) {
        requireSelectedOrganization(organizationId);
        return memberView(organizations.addMember(organizationId, current.get().getId(),
                request.userId(), request.role()));
    }

    @PutMapping("/{organizationId}/members/{memberId}/role")
    public OrganizationMemberView changeRole(@PathVariable Long organizationId, @PathVariable Long memberId,
                                             @Valid @RequestBody OrganizationMemberRoleRequest request) {
        requireSelectedOrganization(organizationId);
        return memberView(organizations.changeMemberRole(organizationId, current.get().getId(),
                memberId, request.role()));
    }

    @PatchMapping("/{organizationId}/members/{memberId}/active")
    public OrganizationMemberView setActive(@PathVariable Long organizationId, @PathVariable Long memberId,
                                            @Valid @RequestBody OrganizationMemberActiveRequest request) {
        requireSelectedOrganization(organizationId);
        return memberView(organizations.setMemberActive(organizationId, current.get().getId(),
                memberId, request.active()));
    }

    @DeleteMapping("/{organizationId}/members/{memberId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void removeMember(@PathVariable Long organizationId, @PathVariable Long memberId) {
        requireSelectedOrganization(organizationId);
        organizations.removeMember(organizationId, current.get().getId(), memberId);
    }

    private void requireSelectedOrganization(Long organizationId) {
        Long active = tenant.requireTenant().organizationId();
        if (!active.equals(organizationId))
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Organization not found");
    }

    private static OrganizationView view(OrganizationMember membership) {
        Organization organization = membership.getOrganization();
        return new OrganizationView(organization.getId(), organization.getName(), organization.getSlug(),
                organization.isEnabled(), membership.getRole(), organization.getCreatedAt());
    }

    private static OrganizationMemberView memberView(OrganizationMember membership) {
        User user = membership.getUser();
        return new OrganizationMemberView(membership.getId(), user.getId(), user.getUsername(),
                user.getRealname(), membership.getRole(), membership.isActive(), membership.getCreatedAt());
    }
}
