package gg.identityv.analysis.infrastructure.messaging;

/** worker-contract 2.3 */
record ProgressMessage(Integer schemaVersion, Long jobId, String stage, Integer percent) {
}
