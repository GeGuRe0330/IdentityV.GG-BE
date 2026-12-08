package gg.identityv.analysis.domain;

import gg.identityv.common.entity.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

/** 업로드 하나에 대한 분석 한 번. {@code createdAt}이 대기열에 들어간 시각이다. */
@Entity
@Table(name = "analysis_jobs")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class AnalysisJob extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** 낙관적 잠금. 진행 알림과 결과 처리가 같은 작업을 동시에 고치면 늦은 쪽이 실패한다(덮어쓰지 않는다). */
    @Version
    @Column(nullable = false)
    private long version;

    @Column(name = "upload_id", nullable = false, updatable = false)
    private Long uploadId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private JobStatus status;

    @Enumerated(EnumType.STRING)
    @Column(length = 32)
    private Stage stage;

    @Column(nullable = false)
    private int percent;

    @Column(name = "rule_version", nullable = false, length = 32)
    private String ruleVersion;

    @Column(name = "started_at")
    private Instant startedAt;

    @JdbcTypeCode(SqlTypes.JSON)
    private List<Mismatch> mismatches;

    @Column(name = "error_stage", length = 32)
    private String errorStage;

    @Column(name = "error_message", length = 500)
    private String errorMessage;

    @Column(name = "finished_at")
    private Instant finishedAt;

    public static AnalysisJob queue(Long uploadId, String ruleVersion) {
        AnalysisJob job = new AnalysisJob();
        job.uploadId = Objects.requireNonNull(uploadId);
        job.ruleVersion = Objects.requireNonNull(ruleVersion);
        job.status = JobStatus.QUEUED;
        return job;
    }

    /**
     * 워커의 진행 알림을 반영한다. 알림은 중복되거나 순서가 바뀔 수 있어서,
     * 끝난 작업이거나 지금보다 뒤로 가는 알림은 버린다.
     *
     * @return 반영했으면 true
     */
    public boolean applyProgress(Stage reported, int reportedPercent, Instant now) {
        if (!status.acceptsProgress() || reportedPercent < percent || (stage != null && reported.compareTo(stage) < 0)) {
            return false;
        }
        if (startedAt == null) {
            startedAt = now;
        }
        stage = reported;
        percent = reportedPercent;
        status = reported == Stage.VERIFYING ? JobStatus.VERIFYING : JobStatus.RUNNING;
        return true;
    }

    /** 워커의 결과를 아직 기다리는 중인지. 아니면 늦게 온 결과(중복)는 버린다. */
    public boolean awaitsResult() {
        return status.acceptsProgress();
    }

    /** 결과 적재 완료. 판정 단계가 생기면 여기서 {@code JUDGING}으로 간다. */
    public void complete(Instant now) {
        finish(JobStatus.DONE, now);
        stage = Stage.DONE;
        percent = 100;
    }

    public void failVerification(List<Mismatch> found, Instant now) {
        finish(JobStatus.VERIFY_FAILED, now);
        mismatches = List.copyOf(found);
    }

    public void fail(String atStage, String message, Instant now) {
        finish(JobStatus.FAILED, now);
        errorStage = truncate(atStage, 32);
        errorMessage = truncate(message, 500);
    }

    private void finish(JobStatus finished, Instant now) {
        if (!awaitsResult()) {
            throw new IllegalStateException("이미 끝난 작업입니다: " + status);
        }
        status = finished;
        finishedAt = now;
    }

    private static String truncate(String value, int length) {
        return value == null || value.length() <= length ? value : value.substring(0, length);
    }
}
