package gg.identityv.match.application;

import gg.identityv.match.domain.MatchRecord;
import gg.identityv.match.domain.MatchRepository;
import gg.identityv.match.domain.Moment;
import gg.identityv.match.domain.StateSnapshot;
import gg.identityv.match.domain.Upload;
import gg.identityv.match.domain.UploadRepository;
import gg.identityv.match.ingest.MatchData;
import gg.identityv.match.ingest.MatchResultStore;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional(propagation = Propagation.MANDATORY)
class MatchResultService implements MatchResultStore {

    private final UploadRepository uploadRepository;
    private final MatchRepository matchRepository;
    private final ApplicationEventPublisher eventPublisher;

    @Override
    public void store(Long uploadId, MatchData data) {
        Upload upload = uploadRepository.findById(uploadId)
                .orElseThrow(() -> new IllegalStateException("업로드가 없습니다: " + uploadId));
        upload.applyAnalysis(data.proxyKey(), data.screenProfile(), data.durationMs());
        matchRepository.replace(match(uploadId, data),
                data.snapshots().stream().map(snapshot -> snapshot(uploadId, snapshot)).toList(),
                data.moments().stream().map(moment -> moment(uploadId, moment)).toList());
        discardOriginal(uploadId);
    }

    @Override
    public void discardOriginal(Long uploadId) {
        eventPublisher.publishEvent(new OriginalDiscarded(uploadId));
    }

    private static MatchRecord match(Long uploadId, MatchData data) {
        MatchData.FirstChase chase = data.firstChase() != null ? data.firstChase()
                : new MatchData.FirstChase(null, null, null, null, null);
        return MatchRecord.builder()
                .uploadId(uploadId)
                .durationMs(data.durationMs())
                .gameStartMs(data.gameStartMs())
                .ciphersTotal(data.ciphersTotal())
                .result(data.result())
                .escapedCount(data.escapedCount())
                .firstChaseStartMs(chase.startMs())
                .firstChaseEndMs(chase.endMs())
                .firstChaseDurationMs(chase.durationMs())
                .firstChaseTarget(chase.target())
                .ciphersAtFirstChaseEnd(chase.ciphersAtEnd())
                .build();
    }

    private static StateSnapshot snapshot(Long uploadId, MatchData.Snapshot snapshot) {
        return StateSnapshot.builder()
                .matchId(uploadId)
                .tMs(snapshot.tMs())
                .trigger(snapshot.trigger())
                .ciphersDone(snapshot.ciphersDone())
                .cipherProgressPct(snapshot.cipherProgressPct())
                .remainingDecodePct(snapshot.remainingDecodePct())
                .survivors(snapshot.survivors())
                .activeEvent(snapshot.activeEvent())
                .build();
    }

    private static Moment moment(Long uploadId, MatchData.Moment moment) {
        return Moment.builder()
                .matchId(uploadId)
                .momentKey(moment.momentKey())
                .type(moment.type())
                .tMs(moment.tMs())
                .actor(moment.actor())
                .choice(moment.choice())
                .detector(moment.detector())
                .detectorVersion(moment.detectorVersion())
                .clipKey(moment.clipKey())
                .clipStartMs(moment.clipStartMs())
                .clipEndMs(moment.clipEndMs())
                .situation(moment.situation())
                .detail(moment.detail())
                .source(moment.source())
                .cropKeys(moment.cropKeys())
                .needsVlm(moment.needsVlm())
                .build();
    }
}
