package com.mantis.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

/**
 * Phase 11 one-time backfill of issue audit columns from the real issue history. Missing events
 * stay null; the marker column makes the runner idempotent and cheap after the first pass.
 */
@Component
public class AuditBackfillRunner implements ApplicationRunner {
    private static final Logger log = LoggerFactory.getLogger(AuditBackfillRunner.class);

    private final IssueAuditService audit;
    private final boolean enabled;

    public AuditBackfillRunner(IssueAuditService audit,
                               @Value("${app.phase11.backfill-audit:true}") boolean enabled) {
        this.audit = audit;
        this.enabled = enabled;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (!enabled) return;
        int total = 0;
        try {
            for (int guard = 0; guard < 10_000; guard++) {
                int processed = audit.backfillBatch(200);
                if (processed == 0) break;
                total += processed;
            }
            if (total > 0) log.info("Phase 11 audit backfill processed {} issue(s) from real history", total);
        } catch (Exception e) {
            log.warn("Phase 11 audit backfill could not run: {}", e.getMessage());
        }
    }
}
