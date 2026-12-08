package gg.identityv.match.infrastructure;

import gg.identityv.match.domain.MatchRecord;
import org.springframework.data.jpa.repository.JpaRepository;

interface MatchJpaRepository extends JpaRepository<MatchRecord, Long> {
}
