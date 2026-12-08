package gg.identityv.analysis.domain;

/** 지정값·영상 확인에서 어긋난 항목 하나. */
public record Mismatch(String field, String declared, String detected) {
}
