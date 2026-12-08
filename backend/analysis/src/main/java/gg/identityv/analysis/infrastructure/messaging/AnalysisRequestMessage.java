package gg.identityv.analysis.infrastructure.messaging;

import java.util.List;

/** worker-contract 2.1. 필드를 지우거나 뜻을 바꾸면 {@link MessageSchema#VERSION}을 올린다. */
record AnalysisRequestMessage(
        int schemaVersion,
        Long jobId,
        String kind,
        String videoKey,
        String proxyVideoKey,
        List<String> detectors,
        Declared declared,
        String ruleVersion,
        String outputPrefix
) {

    record Declared(String map, String hunter, List<String> survivors, String mySurvivor, String mode, String perspective) {
    }
}
