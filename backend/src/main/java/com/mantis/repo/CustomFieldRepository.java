package com.mantis.repo;

import com.mantis.domain.CustomField;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface CustomFieldRepository extends JpaRepository<CustomField, Long> {
    List<CustomField> findAllByOrderByName();
    List<CustomField> findByOrganizationIdOrderByName(Long organizationId);
    boolean existsByNameIgnoreCase(String name);
    boolean existsByNameIgnoreCaseAndOrganizationId(String name, Long organizationId);
    java.util.Optional<CustomField> findByIdAndOrganizationId(Long id, Long organizationId);
}
