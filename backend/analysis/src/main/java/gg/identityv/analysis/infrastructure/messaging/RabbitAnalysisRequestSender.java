package gg.identityv.analysis.infrastructure.messaging;

import gg.identityv.analysis.application.AnalysisRequestSender;
import gg.identityv.analysis.domain.AnalysisJob;
import gg.identityv.match.query.UploadSnapshot;
import lombok.RequiredArgsConstructor;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.stereotype.Component;

import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

@Component
@RequiredArgsConstructor
class RabbitAnalysisRequestSender implements AnalysisRequestSender {

    private static final long CONFIRM_TIMEOUT_SECONDS = 5;

    private final RabbitTemplate rabbitTemplate;

    @Override
    public void send(AnalysisJob job, UploadSnapshot upload) {
        // 발행 확인용 식별자는 보낼 때마다 달라야 한다(같은 작업을 다시 보낼 수 있다). 작업 식별은 본문의 jobId가 한다.
        CorrelationData correlation = new CorrelationData();
        rabbitTemplate.convertAndSend("", Queues.REQUEST, message(job, upload), correlation);
        awaitConfirm(job, correlation);
    }

    /** 브로커가 받았고(ack) 어느 큐에도 못 들어간 경우(returned)가 아니어야 성공이다. */
    private void awaitConfirm(AnalysisJob job, CorrelationData correlation) {
        try {
            CorrelationData.Confirm confirm = correlation.getFuture().get(CONFIRM_TIMEOUT_SECONDS, TimeUnit.SECONDS);
            if (!confirm.ack() || correlation.getReturned() != null) {
                throw new IllegalStateException("분석 요청이 큐에 전달되지 않았습니다: jobId=" + job.getId());
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("분석 요청 확인을 기다리다 중단됐습니다: jobId=" + job.getId(), e);
        } catch (ExecutionException | TimeoutException e) {
            throw new IllegalStateException("분석 요청 확인을 받지 못했습니다: jobId=" + job.getId(), e);
        }
    }

    private AnalysisRequestMessage message(AnalysisJob job, UploadSnapshot upload) {
        return new AnalysisRequestMessage(
                MessageSchema.VERSION,
                job.getId(),
                upload.kind(),
                upload.videoKey(),
                null,
                null,
                new AnalysisRequestMessage.Declared(upload.mapName(), upload.hunter(), upload.survivors(),
                        upload.mySurvivor(), upload.mode(), upload.perspective()),
                job.getRuleVersion(),
                "analysis/" + job.getId() + "/");
    }
}
