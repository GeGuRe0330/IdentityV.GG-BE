package gg.identityv.analysis.domain;

public enum JobStatus {
    QUEUED, VERIFYING, RUNNING, JUDGING, DONE, VERIFY_FAILED, FAILED;

    /** 워커의 진행 알림을 더 받을 수 있는 상태인지. */
    public boolean acceptsProgress() {
        return this == QUEUED || this == VERIFYING || this == RUNNING;
    }
}
