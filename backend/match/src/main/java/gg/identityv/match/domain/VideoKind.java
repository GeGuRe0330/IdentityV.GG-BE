package gg.identityv.match.domain;

public enum VideoKind {
    /** 사용자가 올린 자기 경기 */
    USER,
    /** 상위 티어 플레이어의 관전 영상. 선택 분포 비교에 쓴다. */
    RANKER,
    /** 본인·지인 영상 등 튜닝·평가용. 비교에 쓰지 않는다. */
    TUNING
}
