package gg.identityv.analysis.application;

import gg.identityv.common.storage.StorageService;
import gg.identityv.match.ingest.MatchData;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.NoSuchFileException;
import java.util.List;
import java.util.Map;

/** 워커가 저장한 결과 파일(worker-contract 3)을 읽어 저장할 모양으로 바꾼다. */
@Component
@RequiredArgsConstructor
class ResultFileReader {

    private static final int SCHEMA_VERSION = 1;
    private static final int CIPHERS = 5;
    private static final int SURVIVORS = 4;
    /** 프레임 시각은 샘플링 간격만큼 영상 길이를 넘을 수 있다. */
    private static final long TIME_TOLERANCE_MS = 1000;

    private final StorageService storageService;
    private final JsonMapper jsonMapper;

    /**
     * 성공하면 원본이 지워지므로, 남길 축소본이 있는지와 값이 말이 되는지를 여기서 확인한다.
     * 읽지 못한 값(null)은 허용하고 잘못된 값은 거부한다.
     */
    MatchData read(WorkerResult.Done result) {
        requireProxy(result);
        MatchFile match = read(result.jobId(), result.matchKey(), MatchFile.class);
        SnapshotsFile snapshots = read(result.jobId(), result.snapshotsKey(), SnapshotsFile.class);
        MomentsFile moments = read(result.jobId(), result.momentsKey(), MomentsFile.class);
        requireVersion(result.matchKey(), match.schemaVersion());
        requireVersion(result.snapshotsKey(), snapshots.schemaVersion());
        requireVersion(result.momentsKey(), moments.schemaVersion());

        long duration = result.durationMs();
        check(duration > 0 && Long.valueOf(duration).equals(match.durationMs()), "durationMs");
        checkTime(match.gameStartMs(), duration, "gameStartMs");
        checkRange(match.ciphersTotal(), 0, CIPHERS, "ciphersTotal");
        checkRange(match.escapedCount(), 0, SURVIVORS, "escapedCount");
        checkFirstChase(match.firstChase(), duration);
        return new MatchData(result.proxyKey(), result.screenProfile(), duration, match.gameStartMs(),
                match.ciphersTotal(), match.result(), match.escapedCount(), match.firstChase(),
                require(snapshots.items(), "items").stream().map(item -> snapshot(item, duration)).toList(),
                require(moments.items(), "items").stream().map(item -> moment(result.jobId(), item, duration)).toList());
    }

    /** 재분석에서 이전 축소본을 쓰게 되면, 요청에 담았던 키와 비교해야 한다. */
    private void requireProxy(WorkerResult.Done result) {
        check(("analysis/" + result.jobId() + "/proxy.mp4").equals(result.proxyKey()), "proxyVideoKey");
        try {
            check(storageService.size(result.proxyKey()) > 0, "빈 축소본");
        } catch (NoSuchFileException e) {
            throw new BrokenResultException("축소본이 없습니다: " + result.proxyKey(), e);
        } catch (IOException e) {
            throw new UncheckedIOException("축소본을 확인하지 못했습니다: " + result.proxyKey(), e);
        }
    }

    private static void check(boolean valid, String name) {
        if (!valid) {
            throw new BrokenResultException("잘못된 값입니다: " + name);
        }
    }

    private static void checkRange(Integer value, int min, int max, String name) {
        check(value == null || (value >= min && value <= max), name);
    }

    private static void checkTime(Long value, long duration, String name) {
        check(value == null || (value >= 0 && value <= duration + TIME_TOLERANCE_MS), name);
    }

    private static void checkFirstChase(MatchData.FirstChase chase, long duration) {
        if (chase == null) {
            return;
        }
        checkTime(chase.startMs(), duration, "firstChase.startMs");
        checkTime(chase.endMs(), duration, "firstChase.endMs");
        checkTime(chase.durationMs(), duration, "firstChase.durationMs");
        check(chase.startMs() == null || chase.endMs() == null || chase.startMs() <= chase.endMs(), "firstChase");
        checkRange(chase.ciphersAtEnd(), 0, CIPHERS, "firstChase.ciphersAtEnd");
    }

    /** 작업이 만든 파일은 그 작업의 폴더 안에 있어야 한다. */
    private static void checkOwned(Long jobId, String key) {
        check(key != null && key.startsWith("analysis/" + jobId + "/") && !key.contains(".."), "파일 키 " + key);
    }

    private <T> T read(Long jobId, String key, Class<T> type) {
        checkOwned(jobId, key);
        try (InputStream in = storageService.open(key)) {
            return require(jsonMapper.readValue(in.readAllBytes(), type), key);
        } catch (NoSuchFileException e) {
            throw new BrokenResultException("결과 파일이 없습니다: " + key, e);
        } catch (JacksonException e) {
            throw new BrokenResultException("결과 파일 형식이 잘못됐습니다: " + key, e);
        } catch (IOException e) {
            throw new UncheckedIOException("결과 파일을 읽지 못했습니다: " + key, e); // 일시적일 수 있어 다시 시도한다.
        }
    }

    private static void requireVersion(String key, Integer version) {
        if (version == null || version != SCHEMA_VERSION) {
            throw new BrokenResultException("지원하지 않는 schemaVersion입니다: " + key);
        }
    }

    private static <T> T require(T value, String name) {
        if (value == null) {
            throw new BrokenResultException("필수 값이 없습니다: " + name);
        }
        return value;
    }

    private static MatchData.Snapshot snapshot(SnapshotItem item, long duration) {
        require(item, "snapshot");
        long tMs = require(item.tMs(), "tMs");
        checkTime(tMs, duration, "tMs");
        checkRange(item.ciphersDone(), 0, CIPHERS, "ciphersDone");
        checkRange(item.cipherProgressPct(), 0, 100, "cipherProgressPct");
        checkRange(item.remainingDecodePct(), 0, CIPHERS * 100, "remainingDecodePct");
        return new MatchData.Snapshot(tMs, require(item.trigger(), "trigger"), item.ciphersDone(),
                item.cipherProgressPct(), item.remainingDecodePct(), item.survivors(), item.activeEvent());
    }

    private static MatchData.Moment moment(Long jobId, MomentItem item, long duration) {
        require(item, "moment");
        Source source = new Source(require(item.source(), "source"));
        check(source.detectorVersion() > 0, "source.detectorVersion");
        long tMs = require(item.tMs(), "tMs");
        checkTime(tMs, duration, "tMs");
        Clip clip = item.clip() != null ? item.clip() : new Clip(null, null, null);
        checkTime(clip.startMs(), duration, "clip.startMs");
        checkTime(clip.endMs(), duration, "clip.endMs");
        check(clip.startMs() == null || clip.endMs() == null || clip.startMs() <= clip.endMs(), "clip");
        if (clip.key() != null) {
            checkOwned(jobId, clip.key());
        }
        if (item.cropKeys() != null) {
            item.cropKeys().forEach(key -> checkOwned(jobId, key));
        }
        return new MatchData.Moment(require(item.momentId(), "momentId"), require(item.type(), "type"),
                tMs, item.actor(), item.choice(), source.detector(), source.detectorVersion(),
                clip.key(), clip.startMs(), clip.endMs(), item.situation(), item.detail(), item.source(),
                item.cropKeys(), Boolean.TRUE.equals(item.needsVlm()));
    }

    private record Source(Map<String, Object> values) {

        String detector() {
            if (values.get("detector") instanceof String detector) {
                return detector;
            }
            throw new BrokenResultException("source.detector가 없습니다.");
        }

        int detectorVersion() {
            if (values.get("detectorVersion") instanceof Integer version) {
                return version;
            }
            throw new BrokenResultException("source.detectorVersion이 없습니다.");
        }
    }

    private record MatchFile(Integer schemaVersion, Long durationMs, Long gameStartMs, Integer ciphersTotal, String result,
                             Integer escapedCount, MatchData.FirstChase firstChase) {
    }

    private record SnapshotsFile(Integer schemaVersion, List<SnapshotItem> items) {
    }

    private record SnapshotItem(Long tMs, String trigger, Integer ciphersDone, Integer cipherProgressPct,
                                Integer remainingDecodePct, List<Map<String, Object>> survivors, String activeEvent) {
    }

    private record MomentsFile(Integer schemaVersion, List<MomentItem> items) {
    }

    private record MomentItem(String momentId, String type, Long tMs, String actor, String choice, Clip clip,
                              Map<String, Object> situation, Map<String, Object> detail, Map<String, Object> source,
                              Boolean needsVlm, List<String> cropKeys) {
    }

    private record Clip(Long startMs, Long endMs, String key) {
    }
}
