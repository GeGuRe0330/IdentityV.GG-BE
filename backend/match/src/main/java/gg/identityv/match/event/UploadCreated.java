package gg.identityv.match.event;

/** 업로드가 저장됐다. 이벤트 기록이 커지지 않게 식별자만 담고, 필요한 값은 받는 쪽이 조회한다. */
public record UploadCreated(Long uploadId) {
}
