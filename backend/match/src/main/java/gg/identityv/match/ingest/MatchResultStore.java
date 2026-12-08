package gg.identityv.match.ingest;

/**
 * 호출한 쪽의 트랜잭션 안에서만 부른다. 작업 상태 변경과 함께 커밋되거나 함께 취소돼야 한다.
 */
public interface MatchResultStore {

    /** 업로드의 경기 데이터를 통째로 바꿔 넣고(다시 불러도 같은 상태), 원본 삭제를 예약한다. */
    void store(Long uploadId, MatchData data);

    /** 원본을 더 쓰지 않는다. 실제 삭제는 트랜잭션이 커밋된 뒤에 한다. */
    void discardOriginal(Long uploadId);
}
