package gg.identityv.analysis.application;

/** 다시 시도해도 결과가 같은 오류(파일 없음, 형식 오류 등). */
public class BrokenResultException extends RuntimeException {

    public BrokenResultException(String message) {
        super(message);
    }

    public BrokenResultException(String message, Throwable cause) {
        super(message, cause);
    }
}
