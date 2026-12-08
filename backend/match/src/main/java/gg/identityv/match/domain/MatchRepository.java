package gg.identityv.match.domain;

import java.util.List;

public interface MatchRepository {

    /** 같은 업로드의 기존 경기 데이터를 지우고 새로 넣는다. */
    void replace(MatchRecord match, List<StateSnapshot> snapshots, List<Moment> moments);
}
