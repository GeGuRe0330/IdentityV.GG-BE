package gg.identityv.analysis.infrastructure.messaging;

import gg.identityv.analysis.application.AnalysisJobService;
import gg.identityv.analysis.domain.Stage;
import lombok.RequiredArgsConstructor;
import org.springframework.amqp.AmqpRejectAndDontRequeueException;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;

import java.util.Arrays;

@Component
@RequiredArgsConstructor
class ProgressListener {

    private final AnalysisJobService analysisJobService;

    @RabbitListener(queues = Queues.PROGRESS)
    void on(ProgressMessage message) {
        analysisJobService.applyProgress(jobId(message), stage(message), percent(message));
    }

    /** 계약에 맞지 않는 메시지는 다시 받아도 소용없으므로 DLQ로 보낸다. */
    private static Long jobId(ProgressMessage message) {
        if (message.schemaVersion() == null || message.schemaVersion() != MessageSchema.VERSION || message.jobId() == null) {
            throw new AmqpRejectAndDontRequeueException("지원하지 않는 진행 알림: " + message);
        }
        return message.jobId();
    }

    private static Stage stage(ProgressMessage message) {
        return Arrays.stream(Stage.values())
                .filter(stage -> stage.name().equals(message.stage()))
                .findFirst()
                .orElseThrow(() -> new AmqpRejectAndDontRequeueException("알 수 없는 단계: " + message));
    }

    private static int percent(ProgressMessage message) {
        if (message.percent() == null || message.percent() < 0 || message.percent() > 100) {
            throw new AmqpRejectAndDontRequeueException("진행률이 범위를 벗어났습니다: " + message);
        }
        return message.percent();
    }
}
