package gg.identityv.analysis.infrastructure.messaging;

import gg.identityv.analysis.domain.Mismatch;

import java.util.List;

/** worker-contract 2.2 */
record ResultMessage(
        Integer schemaVersion,
        Long jobId,
        String status,
        Verification verification,
        String screenProfile,
        String proxyVideoKey,
        Long durationMs,
        Keys keys,
        Error error
) {

    record Verification(Boolean passed, List<Mismatch> mismatches) {
    }

    record Keys(String match, String moments, String snapshots) {
    }

    record Error(String stage, String message) {
    }
}
