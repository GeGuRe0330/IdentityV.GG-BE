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

/** 선택의 순간. 비교에 쓰는 컬럼은 판정·비교 기능을 만들 때 situation에서 꺼낸다. */
@Entity
@Table(name = "moments")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Moment {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "match_id", nullable = false)
    private Long matchId;

    @Column(name = "moment_key", nullable = false, length = 64)
    private String momentKey;

    @Column(nullable = false, length = 32)
    private String type;

    @Column(name = "t_ms", nullable = false)
    private long tMs;

    @Column(length = 16)
    private String actor;

    @Column(length = 32)
    private String choice;

    @Column(nullable = false, length = 64)
    private String detector;

    @Column(name = "detector_version", nullable = false)
    private int detectorVersion;

    @Column(name = "clip_key")
    private String clipKey;

    @Column(name = "clip_start_ms")
    private Long clipStartMs;

    @Column(name = "clip_end_ms")
    private Long clipEndMs;

    @JdbcTypeCode(SqlTypes.JSON)
    private Map<String, Object> situation;

    @JdbcTypeCode(SqlTypes.JSON)
    private Map<String, Object> detail;

    @JdbcTypeCode(SqlTypes.JSON)
    private Map<String, Object> source;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "crop_keys")
    private List<String> cropKeys;

    @Column(name = "needs_vlm", nullable = false)
    private boolean needsVlm;

    @Builder
    private Moment(Long matchId, String momentKey, String type, long tMs, String actor, String choice,
                   String detector, int detectorVersion, String clipKey, Long clipStartMs, Long clipEndMs,
                   Map<String, Object> situation, Map<String, Object> detail, Map<String, Object> source,
                   List<String> cropKeys, boolean needsVlm) {
        this.matchId = matchId;
        this.momentKey = momentKey;
        this.type = type;
        this.tMs = tMs;
        this.actor = actor;
        this.choice = choice;
        this.detector = detector;
        this.detectorVersion = detectorVersion;
        this.clipKey = clipKey;
        this.clipStartMs = clipStartMs;
        this.clipEndMs = clipEndMs;
        this.situation = situation;
        this.detail = detail;
        this.source = source;
        this.cropKeys = cropKeys;
        this.needsVlm = needsVlm;
    }
}
