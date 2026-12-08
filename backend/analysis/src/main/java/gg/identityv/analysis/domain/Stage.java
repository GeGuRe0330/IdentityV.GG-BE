package gg.identityv.analysis.domain;

/** 워커의 처리 단계. 선언 순서가 진행 순서다 (worker-contract 2.3). */
public enum Stage {
    VERIFYING, DOWNSCALING, EXTRACTING_SIGNALS, DETECTING, CROPPING, DONE
}
