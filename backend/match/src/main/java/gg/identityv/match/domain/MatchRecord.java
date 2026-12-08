package gg.identityv.match.domain;

import gg.identityv.common.entity.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** 경기 사실(matches 테이블). 식별자는 업로드 식별자와 같다. */
@Entity
@Table(name = "matches")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class MatchRecord extends BaseEntity {

    @Id
    @Column(name = "upload_id")
    private Long uploadId;

    @Column(name = "duration_ms", nullable = false)
    private long durationMs;

    @Column(name = "game_start_ms")
    private Long gameStartMs;

    @Column(name = "ciphers_total")
    private Integer ciphersTotal;

    @Column(length = 16)
    private String result;

    @Column(name = "escaped_count")
    private Integer escapedCount;

    @Column(name = "first_chase_start_ms")
    private Long firstChaseStartMs;

    @Column(name = "first_chase_end_ms")
    private Long firstChaseEndMs;

    @Column(name = "first_chase_duration_ms")
    private Long firstChaseDurationMs;

    @Column(name = "first_chase_target", length = 16)
    private String firstChaseTarget;

    @Column(name = "ciphers_at_first_chase_end")
    private Integer ciphersAtFirstChaseEnd;

    @Builder
    private MatchRecord(Long uploadId, long durationMs, Long gameStartMs, Integer ciphersTotal, String result,
                        Integer escapedCount, Long firstChaseStartMs, Long firstChaseEndMs,
                        Long firstChaseDurationMs, String firstChaseTarget, Integer ciphersAtFirstChaseEnd) {
        this.uploadId = uploadId;
        this.durationMs = durationMs;
        this.gameStartMs = gameStartMs;
        this.ciphersTotal = ciphersTotal;
        this.result = result;
        this.escapedCount = escapedCount;
        this.firstChaseStartMs = firstChaseStartMs;
        this.firstChaseEndMs = firstChaseEndMs;
        this.firstChaseDurationMs = firstChaseDurationMs;
        this.firstChaseTarget = firstChaseTarget;
        this.ciphersAtFirstChaseEnd = ciphersAtFirstChaseEnd;
    }
}
