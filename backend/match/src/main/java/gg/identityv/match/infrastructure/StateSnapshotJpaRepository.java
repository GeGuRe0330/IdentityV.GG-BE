package gg.identityv.match.infrastructure;

import gg.identityv.match.domain.StateSnapshot;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

interface StateSnapshotJpaRepository extends JpaRepository<StateSnapshot, Long> {

    /** 바로 DELETE를 실행한다. 엔티티를 지우면 Hibernate가 INSERT를 먼저 보내 유일 제약에 걸린다. */
    @Modifying
    @Query("delete from StateSnapshot e where e.matchId = :matchId")
    void deleteByMatchId(Long matchId);
}
