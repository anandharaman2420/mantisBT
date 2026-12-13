package com.mantis.service;

import com.mantis.config.ReportProperties;
import com.mantis.domain.Lookups;
import com.mantis.domain.StatusCategory;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Resolves a Mantis status id to a workflow-independent category.
 *
 * <p>Defaults mirror the classic Mantis workflow. The map is overridable through
 * {@code app.reports.status-categories}; unknown ids fall back to TO_DO (never DONE),
 * which is the safe choice for a newly introduced custom status until it is mapped.</p>
 */
@Service
public class StatusCategoryService {
    private final Map<Integer, StatusCategory> mapping = new LinkedHashMap<>();

    public StatusCategoryService(ReportProperties properties) {
        Map<Integer, String> configured = properties.getStatusCategories();
        if (configured == null || configured.isEmpty()) {
            mapping.put(Lookups.NEW, StatusCategory.TO_DO);
            mapping.put(Lookups.FEEDBACK, StatusCategory.IN_PROGRESS);
            mapping.put(Lookups.ACKNOWLEDGED, StatusCategory.TO_DO);
            mapping.put(Lookups.CONFIRMED, StatusCategory.TO_DO);
            mapping.put(Lookups.ASSIGNED, StatusCategory.IN_PROGRESS);
            mapping.put(Lookups.RESOLVED, StatusCategory.DONE);
            mapping.put(Lookups.CLOSED, StatusCategory.DONE);
        } else {
            configured.forEach((status, category) ->
                    mapping.put(status, StatusCategory.parse(category)));
        }
    }

    public StatusCategory of(Integer statusId) {
        if (statusId == null) return StatusCategory.TO_DO;
        return mapping.getOrDefault(statusId, StatusCategory.TO_DO);
    }

    public boolean isDone(Integer statusId) {
        return of(statusId) == StatusCategory.DONE;
    }

    public boolean isMapped(Integer statusId) {
        return statusId != null && mapping.containsKey(statusId);
    }

    /** Read-only snapshot for diagnostics / API consumers. */
    public Map<Integer, String> mapping() {
        Map<Integer, String> out = new LinkedHashMap<>();
        mapping.forEach((k, v) -> out.put(k, v.name()));
        return out;
    }
}
