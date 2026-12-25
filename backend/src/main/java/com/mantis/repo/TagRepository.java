package com.mantis.repo;

import com.mantis.domain.Tag;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;

public interface TagRepository extends JpaRepository<Tag, Long> {
    Optional<Tag> findByNameIgnoreCase(String name);
    Optional<Tag> findByNameIgnoreCaseAndOrganizationId(String name, Long organizationId);
    boolean existsByNameIgnoreCaseAndOrganizationId(String name, Long organizationId);
    java.util.Optional<Tag> findByIdAndOrganizationId(Long id, Long organizationId);
    List<Tag> findAllByOrderByName();
    List<Tag> findByOrganizationIdOrderByName(Long organizationId);
}
