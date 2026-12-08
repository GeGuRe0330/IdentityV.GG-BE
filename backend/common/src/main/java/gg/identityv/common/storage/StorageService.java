package gg.identityv.common.storage;

import java.io.IOException;
import java.io.InputStream;

/**
 * 영상·축소본·분석 결과 파일을 키(예: {@code analysis/101/moments.json})로 다룬다.
 * MVP는 로컬 디스크 구현이며, 저장 위치를 바꿀 때는 구현만 교체한다.
 */
public interface StorageService {

    /**
     * 같은 키가 있으면 덮어쓴다. 저장에 실패하면 기존 파일은 그대로다.
     * 같은 키에 동시에 저장하면 나중에 끝난 쪽이 남는다. {@code content}는 호출한 쪽에서 닫는다.
     */
    void save(String key, InputStream content) throws IOException;

    /** 호출한 쪽에서 닫는다. 파일이 없으면 {@link java.nio.file.NoSuchFileException}. */
    InputStream open(String key) throws IOException;

    boolean exists(String key);

    /** 바이트 수. 파일이 없으면 {@link java.nio.file.NoSuchFileException}. */
    long size(String key) throws IOException;

    /** 파일이 없으면 아무 일도 하지 않는다. */
    void delete(String key) throws IOException;
}
