package gg.identityv.analysis.infrastructure.messaging;

import gg.identityv.analysis.application.BrokenResultException;
import gg.identityv.analysis.application.ResultIngestService;
import gg.identityv.analysis.application.WorkerResult;
import lombok.RequiredArgsConstructor;
import org.springframework.amqp.AmqpRejectAndDontRequeueException;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;

/** 처리하지 못한 결과는 DLQ에 남는다. 원인을 고친 뒤 큐에 다시 넣으면 적재된다. */
@Component
@RequiredArgsConstructor
class ResultListener {

    private final ResultIngestService ingestService;

    @RabbitListener(queues = Queues.RESULT)
    void on(ResultMessage message) {
        if (message.jobId() == null) {
            throw new AmqpRejectAndDontRequeueException("jobId가 없는 결과: " + message);
        }
        try {
            ingestService.ingest(message.jobId(), () -> parse(message));
        } catch (BrokenResultException e) {
            throw new AmqpRejectAndDontRequeueException(e.getMessage(), e);
        }
    }

    private static WorkerResult parse(ResultMessage message) {
        if (message.schemaVersion() == null || message.schemaVersion() != MessageSchema.VERSION) {
            throw new BrokenResultException("지원하지 않는 schemaVersion: " + message.schemaVersion());
        }
        return switch (String.valueOf(message.status())) {
            case "DONE" -> done(message);
            case "VERIFY_FAILED" -> verifyFailed(message);
            case "FAILED" -> message.error() == null
                    ? new WorkerResult.Failed(message.jobId(), null, null)
                    : new WorkerResult.Failed(message.jobId(), message.error().stage(), message.error().message());
            default -> throw new BrokenResultException("알 수 없는 status: " + message.status());
        };
    }

    /** 원본이 지워지는 결과라, 검증에 실패했다는 내용이 분명할 때만 받아들인다. */
    private static WorkerResult verifyFailed(ResultMessage message) {
        ResultMessage.Verification verification = message.verification();
        if (verification == null || !Boolean.FALSE.equals(verification.passed())
                || verification.mismatches() == null || verification.mismatches().isEmpty()
                || verification.mismatches().stream().anyMatch(found -> found == null || found.field() == null)) {
            throw new BrokenResultException("VERIFY_FAILED의 검증 내용이 맞지 않습니다: " + message);
        }
        return new WorkerResult.VerifyFailed(message.jobId(), verification.mismatches());
    }

    private static WorkerResult done(ResultMessage message) {
        ResultMessage.Keys keys = message.keys();
        if (keys == null || message.durationMs() == null || message.proxyVideoKey() == null
                || message.verification() == null || !Boolean.TRUE.equals(message.verification().passed())) {
            throw new BrokenResultException("DONE 결과에 필요한 값이 없습니다: " + message);
        }
        return new WorkerResult.Done(message.jobId(), message.screenProfile(), message.proxyVideoKey(),
                message.durationMs(), keys.match(), keys.snapshots(), keys.moments());
    }
}
