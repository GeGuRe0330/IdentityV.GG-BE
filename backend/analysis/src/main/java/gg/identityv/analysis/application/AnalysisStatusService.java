package gg.identityv.analysis.application;

import gg.identityv.analysis.domain.AnalysisJob;
import gg.identityv.analysis.domain.AnalysisJobRepository;
import gg.identityv.analysis.domain.JobStatus;
import gg.identityv.common.exception.BusinessException;
import gg.identityv.common.security.CurrentUser;
import gg.identityv.match.query.UploadQuery;
import gg.identityv.match.query.UploadSnapshot;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class AnalysisStatusService {

    private final AnalysisJobRepository jobRepository;
    private final UploadQuery uploadQuery;

    @Transactional(readOnly = true)
    public AnalysisStatus status(CurrentUser user, Long matchId) {
        UploadSnapshot upload = uploadQuery.find(matchId)
                .orElseThrow(() -> new BusinessException(HttpStatus.NOT_FOUND, "존재하지 않는 경기예요."));
        if (!upload.uploaderId().equals(user.id())) {
            throw new BusinessException(HttpStatus.FORBIDDEN, "이 경기를 볼 권한이 없어요.");
        }
        // 업로드 직후에는 작업이 아직 만들어지지 않았을 수 있다.
        return jobRepository.findLatestByUploadId(matchId)
                .map(this::toStatus)
                .orElseGet(() -> new AnalysisStatus(matchId, JobStatus.QUEUED, null, 0, null, null, null));
    }

    private AnalysisStatus toStatus(AnalysisJob job) {
        Long ahead = job.getStatus() == JobStatus.QUEUED ? jobRepository.countAheadOf(job.getId()) : null;
        return new AnalysisStatus(job.getUploadId(), job.getStatus(), job.getStage(), job.getPercent(), ahead,
                job.getMismatches(), job.getErrorStage());
    }
}
