package gg.identityv.analysis.application;

import gg.identityv.analysis.domain.JobStatus;
import gg.identityv.analysis.domain.Mismatch;
import gg.identityv.analysis.domain.Stage;

import java.util.List;

/**
 * @param percent    판정 단계까지 포함한 전체 진행률. 워커가 끝나도 100이 아닐 수 있다
 * @param queueAhead 대기 중일 때만. 먼저 등록된 미처리 작업 수로, 큐의 실제 순서와 다를 수 있는 <b>추정값</b>
 * @param mismatches 검증 실패일 때만 어긋난 항목
 * @param failedStage 처리 오류일 때 실패한 단계. 내부 오류 메시지는 내보내지 않는다
 */
public record AnalysisStatus(Long matchId, JobStatus status, Stage stage, int percent, Long queueAhead,
                             List<Mismatch> mismatches, String failedStage) {
}
