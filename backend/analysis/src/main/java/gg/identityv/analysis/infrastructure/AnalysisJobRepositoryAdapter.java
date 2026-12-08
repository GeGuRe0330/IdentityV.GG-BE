package gg.identityv.analysis.infrastructure;

import gg.identityv.analysis.domain.AnalysisJob;
import gg.identityv.analysis.domain.AnalysisJobRepository;
import gg.identityv.analysis.domain.JobStatus;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;

@Repository
@RequiredArgsConstructor
class AnalysisJobRepositoryAdapter implements AnalysisJobRepository {

    private static final List<JobStatus> USING_WORKER = Arrays.stream(JobStatus.values())
            .filter(JobStatus::acceptsProgress)
            .toList();

    private final AnalysisJobJpaRepository jpaRepository;

    @Override
    public AnalysisJob save(AnalysisJob job) {
        return jpaRepository.save(job);
    }

    @Override
    public Optional<AnalysisJob> findById(Long id) {
        return jpaRepository.findById(id);
    }

    @Override
    public Optional<AnalysisJob> findLatestByUploadId(Long uploadId) {
        return jpaRepository.findFirstByUploadIdOrderByIdDesc(uploadId);
    }

    @Override
    public boolean existsByUploadId(Long uploadId) {
        return jpaRepository.existsByUploadId(uploadId);
    }

    @Override
    public long countAheadOf(Long jobId) {
        return jpaRepository.countByIdLessThanAndStatusIn(jobId, USING_WORKER);
    }
}
