package com.mantis.service;

import com.mantis.domain.Edition;
import com.mantis.domain.Feature;
import com.mantis.domain.Lookups;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Set;

/**
 * Single place for subscription / edition decisions (phase 7.2).
 * Callers ask for a feature or methodology; they never hardcode edition checks.
 */
@Service
public class EntitlementService {
    private final Edition edition;

    public EntitlementService(@Value("${app.subscription.edition:PREMIUM}") String edition) {
        this.edition = Edition.from(edition);
    }

    public Edition edition() { return edition; }

    public Set<Feature> features() { return edition.features(); }

    public boolean hasFeature(Feature feature) { return edition.has(feature); }

    public boolean allowsMethodology(int methodology) { return edition.allowsMethodology(methodology); }

    public List<String> featureNames() {
        return edition.features().stream().map(Enum::name).toList();
    }

    public List<Integer> allowedMethodologies() {
        return edition.methodologies().stream().sorted().toList();
    }

    /** 403 when the current edition does not include the feature. */
    public void requireFeature(Feature feature) {
        if (!hasFeature(feature)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                    "The " + edition.name().toLowerCase() + " edition does not include this feature.");
        }
    }

    /** 403 when the current edition does not offer the methodology. */
    public void requireMethodology(int methodology) {
        if (!Lookups.METHODOLOGY.containsKey(methodology)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid project methodology");
        }
        if (!allowsMethodology(methodology)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                    "The " + edition.name().toLowerCase() + " edition does not include the "
                            + Lookups.label(Lookups.METHODOLOGY, methodology) + " methodology.");
        }
    }
}
