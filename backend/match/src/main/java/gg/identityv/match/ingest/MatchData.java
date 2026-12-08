package gg.identityv.match.ingest;

import java.util.List;
import java.util.Map;

/** 워커가 읽어 낸 사실. 읽지 못한 값은 null이다. */
public record MatchData(
        String proxyKey,
        String screenProfile,
        long durationMs,
        Long gameStartMs,
        Integer ciphersTotal,
        String result,
        Integer escapedCount,
        FirstChase firstChase,
        List<Snapshot> snapshots,
        List<Moment> moments
) {

    public record FirstChase(Long startMs, Long endMs, Long durationMs, String target, Integer ciphersAtEnd) {
    }

    public record Snapshot(long tMs, String trigger, Integer ciphersDone, Integer cipherProgressPct,
                           Integer remainingDecodePct, List<Map<String, Object>> survivors, String activeEvent) {
    }

    public record Moment(String momentKey, String type, long tMs, String actor, String choice,
                         String detector, int detectorVersion, String clipKey, Long clipStartMs, Long clipEndMs,
                         Map<String, Object> situation, Map<String, Object> detail, Map<String, Object> source,
                         List<String> cropKeys, boolean needsVlm) {
    }
}
