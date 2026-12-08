package gg.identityv.analysis.domain;

import java.util.Optional;

public interface AnalysisJobRepository {

    AnalysisJob save(AnalysisJob job);

    Optional<AnalysisJob> findById(Long id);

    /** 업로드의 가장 최근 작업. */
    Optional<AnalysisJob> findLatestByUploadId(Long uploadId);

    boolean existsByUploadId(Long uploadId);

    /** 이 작업보다 먼저 대기열에 들어가 워커를 기다리거나 쓰고 있는 작업 수. */
    long countAheadOf(Long jobId);
}
