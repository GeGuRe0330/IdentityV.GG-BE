package gg.identityv.analysis.application;

import gg.identityv.match.event.UploadCreated;
import lombok.RequiredArgsConstructor;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
class UploadCreatedListener {

    private final AnalysisJobService analysisJobService;

    /** 업로드가 커밋된 뒤에 별도 트랜잭션에서 실행된다. 실패하면 이벤트가 남아 다시 처리된다. */
    @ApplicationModuleListener
    void on(UploadCreated event) {
        analysisJobService.queueFirstAnalysis(event.uploadId());
    }
}
