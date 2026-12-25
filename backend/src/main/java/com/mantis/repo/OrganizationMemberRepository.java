package com.mantis.repo;

import com.mantis.domain.OrganizationMember;
import com.mantis.domain.OrganizationRole;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface OrganizationMemberRepository extends JpaRepository<OrganizationMember, Long> {
    @EntityGraph(attributePaths = "organization")
    Optional<OrganizationMember> findByOrganizationIdAndUserId(Long organizationId, Long userId);

    @EntityGraph(attributePaths = {"organization", "user"})
    List<OrganizationMember> findByOrganizationId(Long organizationId);

    @EntityGraph(attributePaths = {"organization", "user"})
    List<OrganizationMember> findByOrganizationIdAndActiveTrue(Long organizationId);

    @EntityGraph(attributePaths = "organization")
    List<OrganizationMember> findByUserIdAndActiveTrue(Long userId);

    List<OrganizationMember> findByOrganizationIdAndRoleAndActiveTrue(Long organizationId, OrganizationRole role);

    long countByOrganizationIdAndRoleAndActiveTrue(Long organizationId, OrganizationRole role);
    boolean existsByOrganizationIdAndRoleAndActiveTrue(Long organizationId, OrganizationRole role);
}
