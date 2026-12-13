package com.mantis.service;

import com.mantis.config.ReportProperties;
import com.mantis.domain.Lookups;
import com.mantis.domain.StatusCategory;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** Phase 10: reports must resolve completion through configurable categories, not status thresholds. */
class StatusCategoryServiceTest {

    @Test
    void defaultMappingFollowsTheClassicMantisWorkflow() {
        StatusCategoryService service = new StatusCategoryService(new ReportProperties());

        assertThat(service.of(Lookups.NEW)).isEqualTo(StatusCategory.TO_DO);
        assertThat(service.of(Lookups.ACKNOWLEDGED)).isEqualTo(StatusCategory.TO_DO);
        assertThat(service.of(Lookups.FEEDBACK)).isEqualTo(StatusCategory.IN_PROGRESS);
        assertThat(service.of(Lookups.ASSIGNED)).isEqualTo(StatusCategory.IN_PROGRESS);
        assertThat(service.of(Lookups.RESOLVED)).isEqualTo(StatusCategory.DONE);
        assertThat(service.of(Lookups.CLOSED)).isEqualTo(StatusCategory.DONE);
        assertThat(service.isDone(Lookups.RESOLVED)).isTrue();
        assertThat(service.isDone(Lookups.ASSIGNED)).isFalse();
        // An unknown/custom status is never treated as done until it is explicitly mapped.
        assertThat(service.of(999)).isEqualTo(StatusCategory.TO_DO);
        assertThat(service.of(null)).isEqualTo(StatusCategory.TO_DO);
        assertThat(service.isMapped(999)).isFalse();
    }

    @Test
    void configuredMappingOverridesTheDefaults() {
        ReportProperties properties = new ReportProperties();
        Map<Integer, String> configured = new LinkedHashMap<>();
        configured.put(Lookups.NEW, "TO_DO");
        configured.put(Lookups.ASSIGNED, "IN_PROGRESS");
        configured.put(Lookups.RESOLVED, "IN_PROGRESS");   // deliberately not done in this workflow
        configured.put(42, "done");                         // a future custom status
        properties.setStatusCategories(configured);

        StatusCategoryService service = new StatusCategoryService(properties);

        assertThat(service.of(Lookups.RESOLVED)).isEqualTo(StatusCategory.IN_PROGRESS);
        assertThat(service.isDone(Lookups.RESOLVED)).isFalse();
        assertThat(service.isDone(42)).isTrue();
        assertThat(service.isMapped(42)).isTrue();
        // Statuses omitted from an explicit mapping are unmapped and fall back to TO_DO.
        assertThat(service.isMapped(Lookups.CLOSED)).isFalse();
        assertThat(service.of(Lookups.CLOSED)).isEqualTo(StatusCategory.TO_DO);
        assertThat(service.mapping()).containsEntry(42, "DONE");
    }

    @Test
    void categoryParsingAcceptsCommonSynonymsAndRejectsGarbage() {
        assertThat(StatusCategory.parse("in progress")).isEqualTo(StatusCategory.IN_PROGRESS);
        assertThat(StatusCategory.parse("in-progress")).isEqualTo(StatusCategory.IN_PROGRESS);
        assertThat(StatusCategory.parse("ACTIVE")).isEqualTo(StatusCategory.IN_PROGRESS);
        assertThat(StatusCategory.parse("completed")).isEqualTo(StatusCategory.DONE);
        assertThat(StatusCategory.parse("CLOSED")).isEqualTo(StatusCategory.DONE);
        assertThat(StatusCategory.parse("")).isEqualTo(StatusCategory.TO_DO);
        assertThat(StatusCategory.parse(null)).isEqualTo(StatusCategory.TO_DO);
        assertThat(StatusCategory.parse("something-else")).isEqualTo(StatusCategory.TO_DO);
    }
}
