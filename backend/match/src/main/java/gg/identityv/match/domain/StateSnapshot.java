package gg.identityv.match.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.util.List;
import java.util.Map;

@Entity
@Table(name = "state_snapshots")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class StateSnapshot {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "match_id", nullable = false)
    private Long matchId;

    @Column(name = "t_ms", nullable = false)
    private long tMs;

    @Column(name = "trigger_type", nullable = false, length = 32)
    private String trigger;

    @Column(name = "ciphers_done")
    private Integer ciphersDone;

    @Column(name = "cipher_progress_pct")
    private Integer cipherProgressPct;

    @Column(name = "remaining_decode_pct")
    private Integer remainingDecodePct;

    @JdbcTypeCode(SqlTypes.JSON)
    private List<Map<String, Object>> survivors;

    @Column(name = "active_event", length = 32)
    private String activeEvent;

    @Builder
    private StateSnapshot(Long matchId, long tMs, String trigger, Integer ciphersDone, Integer cipherProgressPct,
                          Integer remainingDecodePct, List<Map<String, Object>> survivors, String activeEvent) {
        this.matchId = matchId;
        this.tMs = tMs;
        this.trigger = trigger;
        this.ciphersDone = ciphersDone;
        this.cipherProgressPct = cipherProgressPct;
        this.remainingDecodePct = remainingDecodePct;
        this.survivors = survivors;
        this.activeEvent = activeEvent;
    }
}
