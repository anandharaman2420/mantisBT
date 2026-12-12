package com.mantis.service;

import com.mantis.domain.Feature;
import com.mantis.domain.Lookups;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Phase 7.2: edition -> feature / methodology mapping is centralized and fail-closed. */
class EntitlementServiceTest {

    @Test
    void basicEditionOnlyOffersIssueTrackingAndBasicMethodology() {
        EntitlementService e = new EntitlementService("BASIC");
        assertThat(e.hasFeature(Feature.ISSUE_TRACKING)).isTrue();
        assertThat(e.hasFeature(Feature.SCRUM_BACKLOG)).isFalse();
        assertThat(e.allowsMethodology(Lookups.METHOD_BASIC)).isTrue();
        assertThat(e.allowsMethodology(Lookups.METHOD_SCRUM)).isFalse();
        assertThat(e.allowsMethodology(Lookups.METHOD_KANBAN)).isFalse();
    }

    @Test
    void advancedEditionAddsScrum() {
        EntitlementService e = new EntitlementService("advanced");
        assertThat(e.hasFeature(Feature.SCRUM_BACKLOG)).isTrue();
        assertThat(e.hasFeature(Feature.KANBAN_BOARD)).isFalse();
        assertThat(e.allowedMethodologies()).containsExactly(Lookups.METHOD_BASIC, Lookups.METHOD_SCRUM);
    }

    @Test
    void premiumEditionAddsKanbanAndAdvancedCapabilities() {
        EntitlementService e = new EntitlementService("PREMIUM");
        assertThat(e.features()).contains(Feature.SCRUM_BACKLOG, Feature.KANBAN_BOARD,
                Feature.ADVANCED_REPORTS, Feature.WORKFLOW_CUSTOMIZATION, Feature.AUTOMATION);
        assertThat(e.allowedMethodologies()).containsExactly(
                Lookups.METHOD_BASIC, Lookups.METHOD_SCRUM, Lookups.METHOD_KANBAN);
    }

    @Test
    void entitlementFailuresAreForbiddenAndInvalidMethodologyIsBadRequest() {
        EntitlementService basic = new EntitlementService("BASIC");
        assertThatThrownBy(() -> basic.requireFeature(Feature.SCRUM_BACKLOG))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("403");
        assertThatThrownBy(() -> basic.requireMethodology(Lookups.METHOD_SCRUM))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("403");
        assertThatThrownBy(() -> basic.requireMethodology(999))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("400");
    }

    @Test
    void unknownEditionFailsFast() {
        assertThatThrownBy(() -> new EntitlementService("ENTERPRISE"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Unknown subscription edition");
    }
}
