package gg.identityv.match.application;

/** 원본 영상을 더 쓰지 않게 됐다. 커밋과 함께 기록돼, 삭제에 실패하면 다시 처리된다. */
record OriginalDiscarded(Long uploadId) {
}
