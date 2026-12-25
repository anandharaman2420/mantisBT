package com.mantis.service;

import com.mantis.domain.*;
import com.mantis.repo.OrganizationMemberRepository;
import com.mantis.repo.ProjectRepository;
import com.mantis.repo.ProjectUserRepository;
import com.mantis.security.TenantContext;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Port of Mantis access_api.php.
 * Effective project access comes from an explicit project role or configured parent inheritance.
 * Organization owners and administrators retain access within their active organization; platform
 * administrators do not receive project access unless they also have an organization membership.
 */
@Service
public class AccessService {
    private final ProjectRepository projects;
    private final ProjectUserRepository projectUsers;
    private final OrganizationMemberRepository organizationMembers;
    private final TenantContext tenant;

    public AccessService(ProjectRepository projects, ProjectUserRepository projectUsers,
                         OrganizationMemberRepository organizationMembers, TenantContext tenant) {
        this.projects = projects;
        this.projectUsers = projectUsers;
        this.organizationMembers = organizationMembers;
        this.tenant = tenant;
    }

    /** Organization OWNER/ADMIN authority in the validated active organization. */
    public boolean isAdmin(User u) {
        Long organizationId = tenant.identity().map(identity -> identity.organizationId()).orElse(null);
        if (organizationId == null || u == null || u.getId() == null) return false;
        return organizationMembers.findByOrganizationIdAndUserId(organizationId, u.getId())
                .filter(OrganizationMember::isActive)
                .map(OrganizationMember::getRole)
                .map(role -> role == OrganizationRole.OWNER || role == OrganizationRole.ADMIN)
                .orElse(false);
    }

    public boolean isPlatformAdmin(User u) {
        return u != null && u.isPlatformAdmin();
    }

    public boolean isActiveOrganizationMember(User user, Long organizationId) {
        return hasActiveMembership(organizationId, user);
    }

    /**
     * Effective access level of a user in a project:
     *  1. organization OWNER/ADMIN in the active organization
     *  2. a per-project entry (project_user_list)
     *  3. a sub-project inheriting its role from a same-organization parent
     *  4. no explicit or inherited project role: no access
     */
    public int levelIn(User u, Project p) {
        Long organizationId = tenant.identity().map(identity -> identity.organizationId()).orElse(null);
        if (organizationId == null || u == null || p == null || p.getOrganization() == null
                || !organizationId.equals(p.getOrganization().getId())
                || !hasActiveMembership(organizationId, u)) return -1;
        if (isAdmin(u)) return Lookups.ADMINISTRATOR;
        return levelOf(u, p, new HashSet<>());
    }

    private int levelOf(User u, Project p, Set<Long> seen) {
        Long organizationId = tenant.identity().map(identity -> identity.organizationId()).orElse(null);
        if (organizationId == null || p.getOrganization() == null
                || !organizationId.equals(p.getOrganization().getId())) return -1;
        if (!p.isEnabled() || !seen.add(p.getId())) return -1;
        ProjectUser o = projectUsers.findByProjectIdAndUserId(p.getId(), u.getId()).orElse(null);
        if (o != null) return o.getAccessLevel();
        if (p.getParent() != null && p.isInheritParent()) {
            int pl = levelOf(u, p.getParent(), seen);
            if (pl >= Lookups.VIEWER) return pl;
        }
        return -1;
    }

    /** projectId -> access level, for every project the user may at least view (one query for overrides). */
    public Map<Long, Integer> levels(User u) {
        Long organizationId = tenant.requireTenant().organizationId();
        if (!hasActiveMembership(organizationId, u)) return Map.of();
        Map<Long, ProjectUser> overrides = projectUsers.findByUserId(u.getId()).stream()
                .collect(Collectors.toMap(pu -> pu.getProject().getId(), Function.identity(), (a, b) -> a));
        List<Project> all = projects.findByOrganizationIdOrderByName(organizationId);
        Map<Long, Project> byId = all.stream().collect(Collectors.toMap(Project::getId, Function.identity()));
        Map<Long, Integer> memo = new HashMap<>();
        Map<Long, Integer> out = new LinkedHashMap<>();
        for (Project p : all) {
            int l = levelMemo(u, p, organizationId, byId, overrides, memo, new HashSet<>());
            if (l >= Lookups.VIEWER) out.put(p.getId(), l);
        }
        return out;
    }

    private int levelMemo(User u, Project p, Long organizationId, Map<Long, Project> byId,
                          Map<Long, ProjectUser> ov,
                          Map<Long, Integer> memo, Set<Long> seen) {
        Integer known = memo.get(p.getId());
        if (known != null) return known;
        int l;
        if (p.getOrganization() == null || !organizationId.equals(p.getOrganization().getId())) {
            l = -1;
        } else if (isAdmin(u)) {
            l = Lookups.ADMINISTRATOR;
        } else if (!p.isEnabled() || !seen.add(p.getId())) {
            l = -1;
        } else if (ov.containsKey(p.getId())) {
            l = ov.get(p.getId()).getAccessLevel();
        } else {
            l = Integer.MIN_VALUE;
            Long parentId = p.getParent() == null ? null : p.getParent().getId();
            if (parentId != null && p.isInheritParent() && byId.containsKey(parentId)) {
                int pl = levelMemo(u, byId.get(parentId), organizationId, byId, ov, memo, seen);
                if (pl >= Lookups.VIEWER) l = pl;
            }
            if (l == Integer.MIN_VALUE) l = -1;
        }
        memo.put(p.getId(), l);
        return l;
    }

    /** the project itself and all its sub-projects (any depth) */
    public Set<Long> subtreeIds(Long rootId) {
        projectOrThrow(rootId);
        Map<Long, List<Long>> children = new HashMap<>();
        Long organizationId = tenant.requireTenant().organizationId();
        for (Project p : projects.findByOrganizationIdOrderByName(organizationId))
            if (p.getParent() != null) children.computeIfAbsent(p.getParent().getId(), k -> new ArrayList<>()).add(p.getId());
        Set<Long> out = new LinkedHashSet<>();
        Deque<Long> todo = new ArrayDeque<>(List.of(rootId));
        while (!todo.isEmpty()) {
            Long id = todo.pop();
            if (out.add(id)) todo.addAll(children.getOrDefault(id, List.of()));
        }
        return out;
    }

    /** parents (nearest first) whose categories / versions / custom fields this project inherits */
    public List<Project> inheritedAncestors(Project p) {
        List<Project> out = new ArrayList<>();
        Long organizationId = tenant.requireTenant().organizationId();
        if (p.getOrganization() == null || !organizationId.equals(p.getOrganization().getId())) return out;
        Set<Long> seen = new HashSet<>(List.of(p.getId()));
        Project cur = p;
        while (cur.getParent() != null && cur.isInheritParent()) {
            Project par = cur.getParent();
            if (par.getOrganization() == null || !organizationId.equals(par.getOrganization().getId())) break;
            if (!seen.add(par.getId())) break;                 // cycle safety
            out.add(par);
            cur = par;
        }
        return out;
    }

    /** project visible + (private issues only for reporter, handler or developer+) */
    public boolean canSee(User me, Issue i) {
        int lvl = levelIn(me, i.getProject());
        if (lvl < Lookups.VIEWER) return false;
        if (i.getViewState() == Lookups.VS_PRIVATE) {
            return lvl >= Lookups.DEVELOPER || i.getReporter().getId().equals(me.getId())
                    || (i.getHandler() != null && i.getHandler().getId().equals(me.getId()));
        }
        return true;
    }

    public Project projectOrThrow(Long id) {
        Long organizationId = tenant.requireTenant().organizationId();
        return projects.findById(id)
                .filter(project -> project.getOrganization() != null
                        && organizationId.equals(project.getOrganization().getId())
                        && project.getOrganization().isEnabled())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Project not found"));
    }

    /** Throws 404 when the user cannot even see the project, 403 when level is too low. */
    public int require(User u, Project p, int min) {
        Long organizationId = tenant.requireTenant().organizationId();
        if (p == null || p.getOrganization() == null || !organizationId.equals(p.getOrganization().getId()))
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Project not found");
        int l = levelIn(u, p);
        if (l < Lookups.VIEWER) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Project not found");
        if (l < min) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Access denied");
        return l;
    }

    public void requireAdmin(User u) {
        if (!isAdmin(u)) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Organization administrator access required");
    }

    public void requirePlatformAdmin(User u) {
        if (!isPlatformAdmin(u))
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Platform administrator access required");
    }

    private boolean hasActiveMembership(Long organizationId, User user) {
        if (organizationId == null || user == null || user.getId() == null) return false;
        return organizationMembers.findByOrganizationIdAndUserId(organizationId, user.getId())
                .filter(OrganizationMember::isActive)
                .map(membership -> membership.getOrganization() != null && membership.getOrganization().isEnabled())
                .orElse(false);
    }
}
