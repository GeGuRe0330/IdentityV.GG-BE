package gg.identityv.analysis.application;

/** 분석 작업이 저장됐다. 커밋된 뒤에 큐로 보낸다. */
public record JobQueued(Long jobId) {
}
