package com.mantis.web;

import com.mantis.dto.Dtos.AppConfig;
import com.mantis.service.EntitlementService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** feature switches and subscription entitlements the Angular client needs to know about */
@RestController
@RequestMapping("/api/config")
public class ConfigController {
    private final boolean timeTracking;
    private final EntitlementService entitlements;

    public ConfigController(@Value("${app.time-tracking.enabled}") boolean timeTracking,
                            EntitlementService entitlements) {
        this.timeTracking = timeTracking;
        this.entitlements = entitlements;
    }

    @GetMapping
    public AppConfig config() {
        return new AppConfig(timeTracking, entitlements.edition().name(),
                entitlements.featureNames(), entitlements.allowedMethodologies());
    }
}
