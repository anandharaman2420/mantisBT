package com.mantis.repo;

import com.mantis.domain.ApiToken;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;

public interface ApiTokenRepository extends JpaRepository<ApiToken, Long> {
    @EntityGraph(attributePaths = {"user", "organization"})
    Optional<ApiToken> findByTokenHash(String tokenHash);

    @EntityGraph(attributePaths = {"user", "organization"})
    List<ApiToken> findByUserIdAndOrganizationIdOrderByDateCreatedDesc(Long userId, Long organizationId);

    @EntityGraph(attributePaths = {"user", "organization"})
    Optional<ApiToken> findByIdAndOrganizationId(Long id, Long organizationId);

    List<ApiToken> findByUserIdOrderByDateCreatedDesc(Long userId);
    void deleteByUserId(Long userId);
}
