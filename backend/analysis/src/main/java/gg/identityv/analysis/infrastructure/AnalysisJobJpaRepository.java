package gg.identityv.analysis.infrastructure;

import gg.identityv.analysis.domain.AnalysisJob;
import gg.identityv.analysis.domain.JobStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.Optional;

interface AnalysisJobJpaRepository extends JpaRepository<AnalysisJob, Long> {

    Optional<AnalysisJob> findFirstByUploadIdOrderByIdDesc(Long uploadId);

    boolean existsByUploadId(Long uploadId);

    long countByIdLessThanAndStatusIn(Long id, Collection<JobStatus> statuses);
}
