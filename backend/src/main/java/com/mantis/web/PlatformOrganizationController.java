package com.mantis.web;

import com.mantis.domain.Organization;
import com.mantis.domain.User;
import com.mantis.dto.Dtos.OrganizationView;
import com.mantis.dto.Dtos.PlatformOrganizationStatusRequest;
import com.mantis.security.CurrentUser;
import com.mantis.security.TenantContext;
import com.mantis.service.AccessService;
import com.mantis.service.OrganizationService;
import jakarta.validation.Valid;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/** Platform-level organization metadata operations; never grants project-data access. */
@RestController
@RequestMapping("/api/platform/organizations")
@Transactional
public class PlatformOrganizationController {
    private final OrganizationService organizations;
    private final AccessService access;
    private final CurrentUser current;
    private final TenantContext tenant;

    public PlatformOrganizationController(OrganizationService organizations, AccessService access,
                                          CurrentUser current, TenantContext tenant) {
        this.organizations = organizations;
        this.access = access;
        this.current = current;
        this.tenant = tenant;
    }

    @GetMapping
    @Transactional(readOnly = true)
    public List<OrganizationView> list() {
        User actor = current.get();
        tenant.requireJwt();
        access.requirePlatformAdmin(actor);
        return organizations.platformOrganizations().stream().map(PlatformOrganizationController::view).toList();
    }

    @GetMapping("/{organizationId}")
    @Transactional(readOnly = true)
    public OrganizationView get(@PathVariable Long organizationId) {
        tenant.requireJwt();
        access.requirePlatformAdmin(current.get());
        return view(organizations.platformOrganization(organizationId));
    }

    @PatchMapping("/{organizationId}/enabled")
    public OrganizationView setEnabled(@PathVariable Long organizationId,
                                       @Valid @RequestBody PlatformOrganizationStatusRequest request) {
        tenant.requireJwt();
        access.requirePlatformAdmin(current.get());
        return view(organizations.setOrganizationEnabled(organizationId, request.enabled()));
    }

    private static OrganizationView view(Organization organization) {
        return new OrganizationView(organization.getId(), organization.getName(), organization.getSlug(),
                organization.isEnabled(), null, organization.getCreatedAt());
    }
}
