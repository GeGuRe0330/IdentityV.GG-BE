package gg.identityv.match.application.dto;

import java.io.IOException;
import java.io.InputStream;

/** 업로드된 파일. {@code content}는 부를 때마다 처음부터 읽는 새 스트림을 연다. */
public record VideoFile(String originalName, long size, Content content) {

    @FunctionalInterface
    public interface Content {
        InputStream open() throws IOException;
    }
}
