package com.mantis.web;

import com.mantis.domain.Lookups;
import com.mantis.domain.Project;
import com.mantis.domain.ProjectUser;
import com.mantis.domain.OrganizationMember;
import com.mantis.domain.OrganizationRole;
import com.mantis.domain.User;
import com.mantis.dto.Dtos.*;
import com.mantis.repo.SavedFilterRepository;
import com.mantis.repo.ProjectRepository;
import com.mantis.repo.ProjectUserRepository;
import com.mantis.repo.OrganizationMemberRepository;
import com.mantis.repo.UserRepository;
import com.mantis.security.CurrentUser;
import com.mantis.security.TenantContext;
import com.mantis.service.AccessService;
import com.mantis.service.ApiTokenService;
import com.mantis.service.Mapper;
import com.mantis.service.OrganizationService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import java.util.List;
import java.util.HashSet;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;

/** manage_user_*.php (administrator) + user lookups for the assign dropdown */
@RestController
@RequestMapping("/api/users")
@Transactional
public class UserController {
    private final UserRepository users;
    private final PasswordEncoder encoder;
    private final CurrentUser current;
    private final AccessService access;
    private final SavedFilterRepository savedFilters;
    private final ApiTokenService apiTokens;
    private final ProjectRepository projects;
    private final ProjectUserRepository projectUsers;
    private final OrganizationMemberRepository organizationMembers;
    private final OrganizationService organizations;
    private final TenantContext tenant;

    public UserController(UserRepository users, PasswordEncoder encoder, CurrentUser current,
                          AccessService access, SavedFilterRepository savedFilters, ApiTokenService apiTokens,
                          ProjectRepository projects, ProjectUserRepository projectUsers,
                          OrganizationMemberRepository organizationMembers, OrganizationService organizations,
                          TenantContext tenant) {
        this.users = users; this.encoder = encoder; this.current = current; this.access = access;
        this.savedFilters = savedFilters; this.apiTokens = apiTokens;
        this.projects = projects; this.projectUsers = projectUsers;
        this.organizationMembers = organizationMembers; this.organizations = organizations; this.tenant = tenant;
    }

    @GetMapping
    public List<ManagedUserView> list() {
        access.requirePlatformAdmin(current.get());
        List<User> allUsers = users.findAllByOrderByUsername();
        Map<Long, List<ProjectAssignmentView>> assignmentsByUser = new HashMap<>();
        Set<Long> visibleProjectIds = tenant.identity()
                .filter(identity -> identity.organizationId() != null)
                .map(identity -> projects.findByOrganizationIdOrderByName(identity.organizationId()).stream()
                        .map(Project::getId).collect(java.util.stream.Collectors.toSet()))
                .orElseGet(Set::of);
        if (!allUsers.isEmpty() && !visibleProjectIds.isEmpty()) {
            projectUsers.findAllByUserIdIn(allUsers.stream().map(User::getId).toList()).stream()
                    .filter(pu -> visibleProjectIds.contains(pu.getProject().getId()))
                    .map(pu -> Map.entry(pu.getUser().getId(), new ProjectAssignmentView(
                            pu.getProject().getId(), pu.getProject().getName(), pu.getAccessLevel())))
                    .sorted(Comparator.comparing(entry -> entry.getValue().projectName(),
                            String.CASE_INSENSITIVE_ORDER))
                    .forEach(entry -> assignmentsByUser
                            .computeIfAbsent(entry.getKey(), ignored -> new ArrayList<>())
                            .add(entry.getValue()));
        }
        return allUsers.stream()
                .map(user -> Mapper.managedUser(user,
                        assignmentsByUser.getOrDefault(user.getId(), List.of())))
                .toList();
    }

    /** users who may be assigned issues (developer+) in a project */
    @GetMapping("/assignable")
    public List<UserRef> assignable(@RequestParam Long projectId) {
        User me = current.get();
        Project p = access.projectOrThrow(projectId);
        access.require(me, p, Lookups.VIEWER);
        return users.findAllByOrderByUsername().stream()
                .filter(u -> u.isEnabled() && access.levelIn(u, p) >= Lookups.DEVELOPER)
                .map(Mapper::ref).toList();
    }

    /** minimal user list for pickers (reporter filter, project members) - developer+ only */
    @GetMapping("/lookup")
    public List<UserRef> lookup() {
        User me = current.get();
        if (me.getAccessLevel() < Lookups.DEVELOPER) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Access denied");
        Long organizationId = tenant.requireTenant().organizationId();
        return organizationMembers.findByOrganizationIdAndActiveTrue(organizationId).stream()
                .map(OrganizationMember::getUser).filter(User::isEnabled).map(Mapper::ref).toList();
    }

    @PostMapping
    public UserView create(@Valid @RequestBody UserForm f) {
        access.requirePlatformAdmin(current.get());
        if (f.password() == null || f.password().length() < 6) throw bad("Password must be at least 6 characters");
        if (users.existsByUsername(f.username().trim())) throw new ResponseStatusException(HttpStatus.CONFLICT, "Username already exists");
        validateProjectAssignments(f.projectAssignments());
        User u = new User();
        u.setUsername(f.username().trim());
        apply(u, f);
        u.setPassword(encoder.encode(f.password()));
        User saved = users.save(u);
        tenant.identity().filter(identity -> identity.organizationId() != null).ifPresent(identity -> {
            OrganizationMember membership = new OrganizationMember();
            membership.setOrganization(organizations.requireEnabledOrganization(identity.organizationId()));
            membership.setUser(saved);
            membership.setRole(OrganizationRole.MEMBER);
            membership.setActive(true);
            organizationMembers.save(membership);
        });
        replaceProjectAssignments(saved, f.projectAssignments());
        return Mapper.user(saved);
    }

    @PutMapping("/{id}")
    public UserView update(@PathVariable Long id, @Valid @RequestBody UserForm f) {
        User me = current.get();
        access.requirePlatformAdmin(me);
        User u = users.findById(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "User not found"));
        validateProjectAssignments(f.projectAssignments());
        if (!u.getUsername().equals(f.username().trim())) {
            if (users.existsByUsername(f.username().trim())) throw new ResponseStatusException(HttpStatus.CONFLICT, "Username already exists");
            u.setUsername(f.username().trim());
        }
        if (u.getId().equals(me.getId()) && (Boolean.FALSE.equals(f.enabled())
                || (f.accessLevel() != null && f.accessLevel() < Lookups.ADMINISTRATOR)))
            throw bad("You cannot disable or demote your own account");
        apply(u, f);
        if (f.password() != null && !f.password().isBlank()) {
            if (f.password().length() < 6) throw bad("Password must be at least 6 characters");
            u.setPassword(encoder.encode(f.password()));
        }
        replaceProjectAssignments(u, f.projectAssignments());
        return Mapper.user(u);
    }

    @GetMapping("/{id}/project-access")
    public List<ProjectAssignmentView> projectAccess(@PathVariable Long id) {
        access.requirePlatformAdmin(current.get());
        Long organizationId = tenant.requireTenant().organizationId();
        User user = users.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "User not found"));
        return projectUsers.findByUserId(user.getId()).stream()
                .filter(pu -> pu.getProject().getOrganization().getId().equals(organizationId))
                .map(pu -> new ProjectAssignmentView(pu.getProject().getId(), pu.getProject().getName(),
                        pu.getAccessLevel()))
                .toList();
    }

    @DeleteMapping("/{id}")
    public void delete(@PathVariable Long id) {
        User me = current.get();
        access.requirePlatformAdmin(me);
        if (me.getId().equals(id)) throw bad("You cannot delete your own account");
        User u = users.findById(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "User not found"));
        savedFilters.deleteByUserId(id);
        apiTokens.deleteAllForUser(id);
        users.delete(u);
        users.flush();     // surface FK violations here (user still referenced by issues) -> 409
    }

    private void apply(User u, UserForm f) {
        if (f.realname() != null) u.setRealname(f.realname());
        if (f.email() != null) u.setEmail(f.email());
        if (f.accessLevel() != null) {
            if (!Lookups.ACCESS.containsKey(f.accessLevel()) || f.accessLevel() == 0) throw bad("Invalid access level");
            u.setAccessLevel(f.accessLevel());
        }
        if (f.enabled() != null) u.setEnabled(f.enabled());
    }

    private void validateProjectAssignments(List<ProjectAssignmentForm> assignments) {
        if (assignments == null) return;
        Set<Long> assignedProjectIds = new HashSet<>();
        for (ProjectAssignmentForm assignment : assignments) {
            if (!assignedProjectIds.add(assignment.projectId())) throw bad("A project may only be assigned once");
            if (!Lookups.ACCESS.containsKey(assignment.accessLevel())
                    || assignment.accessLevel() < Lookups.VIEWER
                    || assignment.accessLevel() >= Lookups.ADMINISTRATOR)
                throw bad("Project access must be a non-administrator project role");
            access.projectOrThrow(assignment.projectId());
        }
    }

    private void replaceProjectAssignments(User user, List<ProjectAssignmentForm> assignments) {
        if (assignments == null) return;
        Long organizationId = tenant.requireTenant().organizationId();
        projectUsers.deleteAll(projectUsers.findByUserId(user.getId()).stream()
                .filter(membership -> membership.getProject().getOrganization().getId().equals(organizationId))
                .toList());
        List<ProjectUser> memberships = new ArrayList<>();
        for (ProjectAssignmentForm assignment : assignments) {
            ProjectUser membership = new ProjectUser();
            membership.setUser(user);
            membership.setProject(projects.getReferenceById(assignment.projectId()));
            membership.setAccessLevel(assignment.accessLevel());
            memberships.add(membership);
        }
        projectUsers.saveAll(memberships);
    }

    private ResponseStatusException bad(String m) { return new ResponseStatusException(HttpStatus.BAD_REQUEST, m); }
}
