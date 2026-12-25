package com.mantis.config;

import com.mantis.domain.*;
import com.mantis.repo.*;
import com.mantis.service.OrganizationService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * First-start data (Mantis admin/install.php equivalent): default organization + explicit
 * platform administrator + optional sample project. The administrator is created only when
 * the user table is completely empty; restarts never reset or rewrite an existing password.
 * Production disables sample data and requires an explicit ADMIN_PASSWORD validated by
 * {@link StartupSecurityValidator}.
 */
@Component
public class DataSeeder implements CommandLineRunner {
    private final UserRepository users;
    private final ProjectRepository projects;
    private final CategoryRepository categories;
    private final OrganizationService organizations;
    private final OrganizationMemberRepository organizationMembers;
    private final PasswordEncoder encoder;
    private final String adminUser, adminPass, adminEmail;
    private final boolean sampleData;

    public DataSeeder(UserRepository users, ProjectRepository projects, CategoryRepository categories,
                      OrganizationService organizations, OrganizationMemberRepository organizationMembers,
                      PasswordEncoder encoder,
                      @Value("${app.seed.admin-username}") String adminUser,
                      @Value("${app.seed.admin-password}") String adminPass,
                      @Value("${app.seed.admin-email}") String adminEmail,
                      @Value("${app.seed.sample-data:true}") boolean sampleData) {
        this.users = users; this.projects = projects; this.categories = categories;
        this.organizations = organizations; this.organizationMembers = organizationMembers;
        this.encoder = encoder;
        this.adminUser = adminUser; this.adminPass = adminPass; this.adminEmail = adminEmail;
        this.sampleData = sampleData;
    }

    @Override @Transactional
    public void run(String... args) {
        Organization defaultOrg = organizations.defaultOrganization();
        if (users.count() == 0) {
            if (adminPass == null || adminPass.isBlank()) {
                throw new IllegalStateException("Cannot create the initial administrator: app.seed.admin-password is blank");
            }
            User u = new User();
            u.setUsername(adminUser);
            u.setRealname("Administrator");
            u.setEmail(adminEmail);
            u.setPassword(encoder.encode(adminPass));
            u.setAccessLevel(Lookups.ADMINISTRATOR);
            u.setProtectedUser(false);
            // Platform administrator is an explicit flag; it is not inferred from access_level.
            u.setPlatformAdmin(true);
            users.save(u);

            OrganizationMember owner = new OrganizationMember();
            owner.setOrganization(defaultOrg);
            owner.setUser(u);
            owner.setRole(OrganizationRole.OWNER);
            owner.setActive(true);
            organizationMembers.save(owner);
        }
        if (sampleData && projects.count() == 0) {
            Project p = new Project();
            p.setOrganization(defaultOrg);
            p.setName("Sample Project");
            p.setDescription("Created automatically on first start");
            projects.save(p);
            Category c = new Category();
            c.setProject(p);
            c.setName("General");
            categories.save(c);
        }
    }
}
