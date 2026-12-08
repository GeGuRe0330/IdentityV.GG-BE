package gg.identityv.analysis.application;

import gg.identityv.analysis.domain.AnalysisJob;
import gg.identityv.analysis.domain.AnalysisJobRepository;
import gg.identityv.match.ingest.MatchData;
import gg.identityv.match.ingest.MatchResultStore;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.retry.RetryException;
import org.springframework.core.retry.RetryPolicy;
import org.springframework.core.retry.RetryTemplate;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** 워커의 결과를 작업과 경기 데이터에 반영한다. 같은 결과가 여러 번 와도 한 번만 반영한다. */
@Slf4j
@Service
public class ResultIngestService {

    private final AnalysisJobRepository jobRepository;
    private final MatchResultStore matchResultStore;
    private final ResultFileReader fileReader;
    private final TransactionTemplate transactionTemplate;
    private final RetryTemplate retryTemplate;

    ResultIngestService(AnalysisJobRepository jobRepository, MatchResultStore matchResultStore,
                        ResultFileReader fileReader, PlatformTransactionManager transactionManager,
                        AnalysisProperties properties) {
        this.jobRepository = jobRepository;
        this.matchResultStore = matchResultStore;
        this.fileReader = fileReader;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
        this.retryTemplate = new RetryTemplate(RetryPolicy.builder()
                .maxRetries(properties.ingestRetries())
                .delay(properties.ingestRetryDelay())
                .multiplier(3)
                .excludes(BrokenResultException.class, DataIntegrityViolationException.class)
                .build());
    }

    public void ingest(WorkerResult result) {
        ingest(result.jobId(), () -> result);
    }

    /**
     * 일시적인 오류(DB 연결, 진행 알림과의 동시 갱신 등)는 간격을 늘려 가며 다시 시도하고, 끝내 실패하면 예외를 던진다.
     * 다시 해도 같은 오류면 작업을 실패로 남기고 {@link BrokenResultException}을 던진다. 실패를 남기는 것도 다시 시도한다.
     *
     * @param result 메시지를 해석한다. 해석할 수 없으면 {@link BrokenResultException}
     */
    public void ingest(Long jobId, Supplier<WorkerResult> result) {
        try {
            retry(() -> apply(result.get()));
        } catch (RetryException e) {
            Throwable cause = e.getCause();
            boolean constraintViolation = cause instanceof DataIntegrityViolationException;
            if (!constraintViolation && !(cause instanceof BrokenResultException)) {
                throw new IllegalStateException("결과 저장을 반복해서 실패했습니다: jobId=" + jobId, cause);
            }
            boolean marked = markFailed(jobId, cause.getMessage());
            // 같은 결과를 동시에 처리한 다른 쪽이 먼저 저장하면 제약 위반이 난다. 이미 끝난 작업이니 오류가 아니다.
            if (constraintViolation && !marked) {
                return;
            }
            throw new BrokenResultException("결과를 저장할 수 없습니다: jobId=" + jobId, cause);
        }
    }

    /** @return 이번 호출이 작업을 실패로 바꿨으면 true */
    private boolean markFailed(Long jobId, String message) {
        AtomicBoolean marked = new AtomicBoolean();
        try {
            retry(() -> {
                marked.set(false);
                updateAwaitingJob(jobId, job -> {
                    job.fail("INGEST", message, Instant.now());
                    marked.set(true);
                });
            });
        } catch (RetryException e) {
            throw new IllegalStateException("작업 실패를 기록하지 못했습니다: jobId=" + jobId, e.getCause());
        }
        return marked.get();
    }

    private void retry(Runnable action) throws RetryException {
        retryTemplate.execute(() -> {
            action.run();
            return null;
        });
    }

    private void apply(WorkerResult result) {
        switch (result) {
            case WorkerResult.Done done -> store(done);
            case WorkerResult.VerifyFailed failed -> updateAwaitingJob(failed.jobId(), job -> {
                job.failVerification(failed.mismatches(), Instant.now());
                matchResultStore.discardOriginal(job.getUploadId());
            });
            // 처리 오류는 다시 시도할 수 있게 원본을 남긴다.
            case WorkerResult.Failed failed -> updateAwaitingJob(failed.jobId(),
                    job -> job.fail(failed.stage(), failed.message(), Instant.now()));
        }
    }

    private void store(WorkerResult.Done done) {
        if (findAwaitingJob(done.jobId()).isEmpty()) {
            return;
        }
        MatchData data = fileReader.read(done); // 파일은 트랜잭션 밖에서 읽는다.
        updateAwaitingJob(done.jobId(), job -> {
            matchResultStore.store(job.getUploadId(), data);
            job.complete(Instant.now());
        });
    }

    private void updateAwaitingJob(Long jobId, Consumer<AnalysisJob> change) {
        transactionTemplate.executeWithoutResult(status -> findAwaitingJob(jobId).ifPresent(change));
    }

    private Optional<AnalysisJob> findAwaitingJob(Long jobId) {
        Optional<AnalysisJob> job = jobRepository.findById(jobId);
        if (job.isEmpty()) {
            log.warn("없는 분석 작업의 결과를 버립니다: jobId={}", jobId);
        }
        return job.filter(AnalysisJob::awaitsResult);
    }
}
