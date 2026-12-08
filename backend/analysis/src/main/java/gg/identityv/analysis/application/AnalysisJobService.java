package gg.identityv.analysis.application;

import gg.identityv.analysis.domain.AnalysisJob;
import gg.identityv.analysis.domain.AnalysisJobRepository;
import gg.identityv.analysis.domain.Stage;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

@Slf4j
@Service
@RequiredArgsConstructor
public class AnalysisJobService {

    private final AnalysisJobRepository jobRepository;
    private final ApplicationEventPublisher eventPublisher;
    private final AnalysisProperties properties;

    /** 업로드의 첫 분석 작업을 만든다. 이미 있으면 아무것도 하지 않는다(이벤트는 다시 올 수 있다). */
    @Transactional
    public void queueFirstAnalysis(Long uploadId) {
        if (jobRepository.existsByUploadId(uploadId)) {
            return;
        }
        AnalysisJob job = jobRepository.save(AnalysisJob.queue(uploadId, properties.ruleVersion()));
        eventPublisher.publishEvent(new JobQueued(job.getId()));
    }

    @Transactional
    public void applyProgress(Long jobId, Stage stage, int percent) {
        jobRepository.findById(jobId).ifPresentOrElse(
                job -> job.applyProgress(stage, percent, Instant.now()),
                () -> log.warn("없는 분석 작업의 진행 알림을 버립니다: jobId={}", jobId));
    }
}
