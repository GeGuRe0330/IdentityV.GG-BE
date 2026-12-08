package gg.identityv.analysis.application;

import gg.identityv.analysis.domain.Mismatch;

import java.util.List;

/** 워커의 결과 메시지(worker-contract 2.2)에서 백엔드가 쓰는 값. */
public sealed interface WorkerResult {

    Long jobId();

    record Done(Long jobId, String screenProfile, String proxyKey, long durationMs,
                String matchKey, String snapshotsKey, String momentsKey) implements WorkerResult {
    }

    record VerifyFailed(Long jobId, List<Mismatch> mismatches) implements WorkerResult {
    }

    record Failed(Long jobId, String stage, String message) implements WorkerResult {
    }
}
