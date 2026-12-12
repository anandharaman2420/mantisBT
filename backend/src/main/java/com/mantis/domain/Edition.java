package com.mantis.domain;

import java.util.Collections;
import java.util.Locale;
import java.util.Set;

/**
 * Commercial editions. Entitlements live here (one source of truth), never in controllers or components.
 * Payment / invoicing is intentionally out of scope until a later phase.
 */
public enum Edition {
    BASIC(Set.of(Feature.ISSUE_TRACKING),
            Set.of(Lookups.METHOD_BASIC)),
    ADVANCED(Set.of(Feature.ISSUE_TRACKING, Feature.SCRUM_BACKLOG),
            Set.of(Lookups.METHOD_BASIC, Lookups.METHOD_SCRUM)),
    PREMIUM(Set.of(Feature.ISSUE_TRACKING, Feature.SCRUM_BACKLOG, Feature.KANBAN_BOARD,
                    Feature.ADVANCED_REPORTS, Feature.WORKFLOW_CUSTOMIZATION, Feature.AUTOMATION),
            Set.of(Lookups.METHOD_BASIC, Lookups.METHOD_SCRUM, Lookups.METHOD_KANBAN));

    private final Set<Feature> features;
    private final Set<Integer> methodologies;

    Edition(Set<Feature> features, Set<Integer> methodologies) {
        this.features = Collections.unmodifiableSet(features);
        this.methodologies = Collections.unmodifiableSet(methodologies);
    }

    public Set<Feature> features() { return features; }

    public Set<Integer> methodologies() { return methodologies; }

    public boolean has(Feature feature) { return features.contains(feature); }

    public boolean allowsMethodology(int methodology) { return methodologies.contains(methodology); }

    /** Reads the configured edition case-insensitively; an unknown value fails fast at startup. */
    public static Edition from(String value) {
        try {
            return valueOf(String.valueOf(value).trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Unknown subscription edition: " + value, e);
        }
    }
}
