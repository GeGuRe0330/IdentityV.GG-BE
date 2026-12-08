package gg.identityv.analysis.domain;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

class AnalysisJobTest {

    private final Instant now = Instant.parse("2026-12-08T00:00:00Z");

    @Test
    @DisplayName("진행 알림에 따라 상태·단계·진행률이 바뀌고 시작 시각은 처음 한 번만 기록한다.")
    void progresses() {
        AnalysisJob job = AnalysisJob.queue(1L, "r1");

        assertThat(job.applyProgress(Stage.VERIFYING, 5, now)).isTrue();
        assertThat(job.getStatus()).isEqualTo(JobStatus.VERIFYING);

        assertThat(job.applyProgress(Stage.EXTRACTING_SIGNALS, 40, now.plusSeconds(10))).isTrue();
        assertThat(job.getStatus()).isEqualTo(JobStatus.RUNNING);
        assertThat(job.getPercent()).isEqualTo(40);
        assertThat(job.getStartedAt()).isEqualTo(now);
    }

    @Test
    @DisplayName("진행률이나 단계가 뒤로 가는 알림은 버린다.")
    void ignoresStaleProgress() {
        AnalysisJob job = AnalysisJob.queue(1L, "r1");
        job.applyProgress(Stage.DETECTING, 70, now);

        assertThat(job.applyProgress(Stage.DETECTING, 60, now)).isFalse();
        assertThat(job.applyProgress(Stage.DOWNSCALING, 80, now)).isFalse();
        assertThat(job.getStage()).isEqualTo(Stage.DETECTING);
        assertThat(job.getPercent()).isEqualTo(70);
    }

    @Test
    @DisplayName("워커의 DONE 알림만으로는 작업이 끝나지 않는다. 결과 적재와 판정은 백엔드가 한다.")
    void workerDoneIsNotJobDone() {
        AnalysisJob job = AnalysisJob.queue(1L, "r1");

        job.applyProgress(Stage.DONE, 100, now);

        assertThat(job.getStatus()).isEqualTo(JobStatus.RUNNING);
    }
}
