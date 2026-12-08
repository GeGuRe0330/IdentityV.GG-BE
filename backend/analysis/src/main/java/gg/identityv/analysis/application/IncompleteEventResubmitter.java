package gg.identityv.analysis.application;

import lombok.RequiredArgsConstructor;
import org.springframework.modulith.events.IncompleteEventPublications;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** 큐가 잠시 내려가 발행에 실패한 경우처럼, 처리되지 못한 이벤트를 주기적으로 다시 처리한다. */
@Component
@RequiredArgsConstructor
class IncompleteEventResubmitter {

    private final IncompleteEventPublications publications;
    private final AnalysisProperties properties;

    @Scheduled(fixedDelayString = "${identityv.analysis.resubmit-after:1m}",
            initialDelayString = "${identityv.analysis.resubmit-after:1m}")
    void resubmit() {
        publications.resubmitIncompletePublicationsOlderThan(properties.resubmitAfter());
    }
}
