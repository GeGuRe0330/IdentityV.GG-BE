package gg.identityv.match.infrastructure;

import gg.identityv.match.domain.MatchRecord;
import gg.identityv.match.domain.MatchRepository;
import gg.identityv.match.domain.Moment;
import gg.identityv.match.domain.StateSnapshot;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
@RequiredArgsConstructor
class MatchRepositoryAdapter implements MatchRepository {

    private final MatchJpaRepository matches;
    private final StateSnapshotJpaRepository snapshotRepository;
    private final MomentJpaRepository momentRepository;

    @Override
    public void replace(MatchRecord match, List<StateSnapshot> snapshots, List<Moment> moments) {
        snapshotRepository.deleteByMatchId(match.getUploadId());
        momentRepository.deleteByMatchId(match.getUploadId());
        matches.save(match);
        snapshotRepository.saveAll(snapshots);
        momentRepository.saveAll(moments);
    }
}
