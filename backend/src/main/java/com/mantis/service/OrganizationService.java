package com.mantis.service;

import com.mantis.domain.Organization;
import com.mantis.domain.OrganizationMember;
import com.mantis.domain.OrganizationRole;
import com.mantis.domain.User;
import com.mantis.repo.OrganizationMemberRepository;
import com.mantis.repo.OrganizationRepository;
import com.mantis.repo.UserRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Optional;
import java.util.Locale;
import java.util.UUID;

/**
 * Organization lookups and active-membership validation.
 *
 * <p>Authenticated request context is resolved separately by the security layer. The legacy
 * organization fallback below is only for compatible data-assignment paths and must never grant
 * request authorization.</p>
 */
@Service
public class OrganizationService {
    public static final String DEFAULT_SLUG = "default";
    public static final String DEFAULT_NAME = "Default Organization";

    private final OrganizationRepository organizations;
    private final OrganizationMemberRepository members;
    private final UserRepository users;

    public OrganizationService(OrganizationRepository organizations, OrganizationMemberRepository members,
                               UserRepository users) {
        this.organizations = organizations;
        this.members = members;
        this.users = users;
    }

    /** Returns (and, when running without Flyway/DataSeeder, lazily creates) the legacy/default organization. */
    @Transactional
    public Organization defaultOrganization() {
        return organizations.findBySlug(DEFAULT_SLUG).orElseGet(() -> {
            Organization org = new Organization();
            org.setName(DEFAULT_NAME);
            org.setSlug(DEFAULT_SLUG);
            org.setEnabled(true);
            return organizations.save(org);
        });
    }

    /**
     * Legacy data-assignment fallback. A single active membership wins; otherwise the default
     * organization (when the user belongs to it) or the default organization itself. Do not use
     * this result as an authenticated tenant context.
     */
    @Transactional
    public Organization organizationForUser(com.mantis.domain.User user) {
        if (user != null && user.getId() != null) {
            List<OrganizationMember> active = members.findByUserIdAndActiveTrue(user.getId());
            Organization single = null;
            for (OrganizationMember m : active) {
                Organization org = m.getOrganization();
                if (org == null) continue;
                if (DEFAULT_SLUG.equals(org.getSlug())) return org;
                if (single == null) single = org;
            }
            if (active.size() == 1 && single != null) return single;
        }
        return defaultOrganization();
    }

    @Transactional(readOnly = true)
    public Optional<OrganizationMember> activeMembership(Long organizationId, Long userId) {
        return members.findByOrganizationIdAndUserId(organizationId, userId)
                .filter(OrganizationMember::isActive)
                .filter(member -> member.getOrganization() != null && member.getOrganization().isEnabled());
    }

    @Transactional(readOnly = true)
    public List<OrganizationMember> activeMemberships(Long userId) {
        return members.findByUserIdAndActiveTrue(userId).stream()
                .filter(member -> member.getOrganization() != null && member.getOrganization().isEnabled())
                .toList();
    }

    @Transactional(readOnly = true)
    public Optional<OrganizationMember> singleActiveMembership(Long userId) {
        List<OrganizationMember> active = activeMemberships(userId);
        return active.size() == 1 ? Optional.of(active.get(0)) : Optional.empty();
    }

    @Transactional(readOnly = true)
    public OrganizationMember requireActiveMembership(Long organizationId, Long userId) {
        return activeMembership(organizationId, userId).orElseThrow(() ->
                new ResponseStatusException(HttpStatus.NOT_FOUND, "Organization not found"));
    }

    @Transactional(readOnly = true)
    public Organization requireEnabledOrganization(Long organizationId) {
        Organization organization = organizations.findById(organizationId)
                .filter(Organization::isEnabled)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Organization not found"));
        return organization;
    }

    @Transactional(readOnly = true)
    public List<OrganizationMember> managedMemberships(Long userId) {
        return activeMemberships(userId);
    }

    @Transactional(readOnly = true)
    public OrganizationMember requireOrganizationAccess(Long organizationId, Long userId) {
        return requireActiveMembership(organizationId, userId);
    }

    @Transactional
    public OrganizationMember createOrganization(User user, String name, String requestedSlug) {
        String cleanName = cleanName(name);
        String slug = requestedSlug == null || requestedSlug.isBlank() ? generatedSlug(cleanName) : requestedSlug.trim();
        if (organizations.existsBySlug(slug))
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Organization slug is already in use");
        Organization organization = new Organization();
        organization.setName(cleanName);
        organization.setSlug(slug);
        organization.setEnabled(true);
        organizations.save(organization);
        OrganizationMember owner = new OrganizationMember();
        owner.setOrganization(organization);
        owner.setUser(user);
        owner.setRole(OrganizationRole.OWNER);
        owner.setActive(true);
        return members.save(owner);
    }

    @Transactional
    public Organization updateName(Long organizationId, Long actorId, String name) {
        OrganizationMember actor = requireActiveMembership(organizationId, actorId);
        if (actor.getRole() != OrganizationRole.OWNER && actor.getRole() != OrganizationRole.ADMIN)
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Organization administrator access required");
        Organization organization = actor.getOrganization();
        organization.setName(cleanName(name));
        return organizations.save(organization);
    }

    @Transactional(readOnly = true)
    public List<OrganizationMember> listMembers(Long organizationId, Long actorId) {
        OrganizationMember actor = requireActiveMembership(organizationId, actorId);
        requireAdministrator(actor);
        return members.findByOrganizationId(organizationId);
    }

    @Transactional
    public OrganizationMember addMember(Long organizationId, Long actorId, Long userId, OrganizationRole role) {
        OrganizationMember actor = requireActiveMembership(organizationId, actorId);
        requireCanGrant(actor, role);
        if (members.findByOrganizationIdAndUserId(organizationId, userId).isPresent())
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Organization membership already exists");
        User user = users.findById(userId).orElseThrow(() ->
                new ResponseStatusException(HttpStatus.NOT_FOUND, "User not found"));
        OrganizationMember membership = new OrganizationMember();
        membership.setOrganization(actor.getOrganization());
        membership.setUser(user);
        membership.setRole(role);
        membership.setActive(true);
        return members.save(membership);
    }

    @Transactional
    public OrganizationMember changeMemberRole(Long organizationId, Long actorId, Long memberId,
                                               OrganizationRole role) {
        OrganizationMember actor = requireActiveMembership(organizationId, actorId);
        OrganizationMember target = member(organizationId, memberId);
        requireCanManageTarget(actor, target);
        requireCanGrant(actor, role);
        if (target.isActive() && target.getRole() == OrganizationRole.OWNER && role != OrganizationRole.OWNER)
            requireAnotherActiveOwner(organizationId, target);
        target.setRole(role);
        return members.save(target);
    }

    @Transactional
    public OrganizationMember setMemberActive(Long organizationId, Long actorId, Long memberId, boolean active) {
        OrganizationMember actor = requireActiveMembership(organizationId, actorId);
        OrganizationMember target = member(organizationId, memberId);
        requireCanManageTarget(actor, target);
        if (target.isActive() && !active && target.getRole() == OrganizationRole.OWNER)
            requireAnotherActiveOwner(organizationId, target);
        target.setActive(active);
        return members.save(target);
    }

    @Transactional
    public void removeMember(Long organizationId, Long actorId, Long memberId) {
        OrganizationMember actor = requireActiveMembership(organizationId, actorId);
        OrganizationMember target = member(organizationId, memberId);
        requireCanManageTarget(actor, target);
        if (target.isActive() && target.getRole() == OrganizationRole.OWNER)
            requireAnotherActiveOwner(organizationId, target);
        members.delete(target);
    }

    @Transactional(readOnly = true)
    public List<Organization> platformOrganizations() {
        return organizations.findAllByOrderByNameAsc();
    }

    @Transactional(readOnly = true)
    public Organization platformOrganization(Long organizationId) {
        return organizations.findById(organizationId).orElseThrow(() ->
                new ResponseStatusException(HttpStatus.NOT_FOUND, "Organization not found"));
    }

    @Transactional
    public Organization setOrganizationEnabled(Long organizationId, boolean enabled) {
        Organization organization = organizations.findById(organizationId).orElseThrow(() ->
                new ResponseStatusException(HttpStatus.NOT_FOUND, "Organization not found"));
        organization.setEnabled(enabled);
        return organizations.save(organization);
    }

    private OrganizationMember member(Long organizationId, Long memberId) {
        return members.findById(memberId)
                .filter(membership -> membership.getOrganization().getId().equals(organizationId))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Organization member not found"));
    }

    private void requireAdministrator(OrganizationMember actor) {
        if (actor.getRole() != OrganizationRole.OWNER && actor.getRole() != OrganizationRole.ADMIN)
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Organization administrator access required");
    }

    private void requireCanManageTarget(OrganizationMember actor, OrganizationMember target) {
        requireAdministrator(actor);
        if (actor.getRole() == OrganizationRole.ADMIN && target.getRole() != OrganizationRole.MEMBER)
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only an organization owner may manage administrators or owners");
    }

    private void requireCanGrant(OrganizationMember actor, OrganizationRole role) {
        requireAdministrator(actor);
        if (role == null || (role == OrganizationRole.OWNER && actor.getRole() != OrganizationRole.OWNER)
                || (role == OrganizationRole.ADMIN && actor.getRole() != OrganizationRole.OWNER))
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Organization role escalation is not allowed");
    }

    private void requireAnotherActiveOwner(Long organizationId, OrganizationMember target) {
        long owners = members.countByOrganizationIdAndRoleAndActiveTrue(organizationId, OrganizationRole.OWNER);
        if (owners <= 1)
            throw new ResponseStatusException(HttpStatus.CONFLICT, "The last active organization owner cannot be removed or demoted");
    }

    private static String cleanName(String name) {
        String clean = name == null ? "" : name.trim();
        if (clean.isEmpty() || clean.length() > 128)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Organization name is required (max 128 characters)");
        return clean;
    }

    private String generatedSlug(String name) {
        String base = name.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "-").replaceAll("^-|-$", "");
        if (base.length() > 48) base = base.substring(0, 48).replaceAll("-$", "");
        if (base.isBlank()) base = "organization";
        String candidate = base + "-" + UUID.randomUUID().toString().substring(0, 8);
        if (organizations.existsBySlug(candidate)) return generatedSlug(name);
        return candidate;
    }
}
