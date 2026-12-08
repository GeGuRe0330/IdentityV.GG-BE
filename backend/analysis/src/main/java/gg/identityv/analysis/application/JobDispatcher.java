package gg.identityv.analysis.application;

import gg.identityv.analysis.domain.AnalysisJob;
import gg.identityv.analysis.domain.AnalysisJobRepository;
import gg.identityv.analysis.domain.JobStatus;
import gg.identityv.match.query.UploadQuery;
import gg.identityv.match.query.UploadSnapshot;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

import java.util.Optional;

@Slf4j
@Component
@RequiredArgsConstructor
class JobDispatcher {

    private final AnalysisJobRepository jobRepository;
    private final UploadQuery uploadQuery;
    private final AnalysisRequestSender sender;

    /**
     * 작업이 커밋된 뒤에 보낸다(먼저 보내면 저장되기 전에 워커가 답할 수 있다).
     * 큐 응답을 기다리는 동안 DB 트랜잭션을 잡지 않으려고 {@code @Transactional}을 붙이지 않는다.
     * 예외가 나면 이벤트가 미완료로 남아 다시 처리된다. 그래서 같은 요청이 두 번 갈 수 있고 워커가 견뎌야 한다.
     */
    @Async
    @TransactionalEventListener
    void on(JobQueued event) {
        Optional<AnalysisJob> job = jobRepository.findById(event.jobId())
                .filter(found -> found.getStatus() == JobStatus.QUEUED);
        if (job.isEmpty()) {
            return;
        }
        Optional<UploadSnapshot> upload = uploadQuery.find(job.get().getUploadId());
        if (upload.isEmpty()) {
            log.info("삭제된 업로드라 분석 요청을 보내지 않습니다: jobId={}", event.jobId());
            return;
        }
        sender.send(job.get(), upload.get());
    }
}
