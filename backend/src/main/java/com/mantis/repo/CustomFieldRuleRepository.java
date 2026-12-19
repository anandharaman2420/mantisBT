package com.mantis.repo;

import com.mantis.domain.CustomFieldRule;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.Collection;
import java.util.List;

public interface CustomFieldRuleRepository extends JpaRepository<CustomFieldRule, Long> {
    List<CustomFieldRule> findByFieldId(Long fieldId);
    List<CustomFieldRule> findByFieldIdIn(Collection<Long> fieldIds);
    void deleteByFieldId(Long fieldId);
}
