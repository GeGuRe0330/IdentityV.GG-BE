package gg.identityv.common.storage;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LocalStorageServiceTest {

    @TempDir
    Path root;

    private LocalStorageService storage;

    @BeforeEach
    void setUp() {
        storage = new LocalStorageService(new StorageProperties(root));
    }

    @Test
    @DisplayName("저장한 내용을 같은 키로 읽고, 삭제하면 없어진다.")
    void saveOpenDelete() throws IOException {
        storage.save("analysis/1/moments.json", content("first"));

        assertThat(storage.exists("analysis/1/moments.json")).isTrue();
        assertThat(read("analysis/1/moments.json")).isEqualTo("first");

        storage.delete("analysis/1/moments.json");

        assertThat(storage.exists("analysis/1/moments.json")).isFalse();
        assertThatThrownBy(() -> storage.open("analysis/1/moments.json")).isInstanceOf(NoSuchFileException.class);
    }

    @Test
    @DisplayName("같은 키에 다시 저장하면 덮어쓰고 임시 파일을 남기지 않는다.")
    void overwrite() throws IOException {
        storage.save("a.txt", content("first"));
        storage.save("a.txt", content("second"));

        assertThat(read("a.txt")).isEqualTo("second");
        try (Stream<Path> files = Files.list(root)) {
            assertThat(files).containsExactly(root.resolve("a.txt"));
        }
    }

    @Test
    @DisplayName("저장 도중 실패하면 기존 파일이 그대로 남고 임시 파일도 남지 않는다.")
    void failedSaveKeepsExistingFile() throws IOException {
        storage.save("a.txt", content("original"));
        InputStream broken = new InputStream() {
            private int count;

            @Override
            public int read() throws IOException {
                if (count++ < 3) {
                    return 'x';
                }
                throw new IOException("연결 끊김");
            }
        };

        assertThatThrownBy(() -> storage.save("a.txt", broken)).isInstanceOf(IOException.class);

        assertThat(read("a.txt")).isEqualTo("original");
        try (Stream<Path> files = Files.list(root)) {
            assertThat(files).containsExactly(root.resolve("a.txt"));
        }
    }

    @Test
    @DisplayName("저장 폴더 안을 가리키더라도 절대 경로 키는 거부한다.")
    void rejectsAbsoluteKeyInsideRoot() {
        String absolute = root.resolve("a.txt").toString();

        assertThatThrownBy(() -> storage.save(absolute, content("x"))).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("없는 키를 삭제해도 오류가 나지 않는다.")
    void deleteMissing() throws IOException {
        storage.delete("nothing.txt");
    }

    @ParameterizedTest
    @ValueSource(strings = {"../outside.txt", "a/../../outside.txt", "/etc/passwd", "", " ", "."})
    @DisplayName("저장 경로를 벗어나거나 비어 있는 키는 거부한다.")
    void rejectsUnsafeKey(String key) {
        assertThatThrownBy(() -> storage.save(key, content("x"))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> storage.delete(key)).isInstanceOf(IllegalArgumentException.class);
    }

    private static InputStream content(String text) {
        return new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8));
    }

    private String read(String key) throws IOException {
        try (InputStream in = storage.open(key)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
