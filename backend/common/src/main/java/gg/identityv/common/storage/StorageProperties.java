package gg.identityv.common.storage;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.nio.file.Path;

/**
 * 저장 경로는 반드시 절대 경로여야 하고, 아니면 앱이 시작하지 않는다.
 * 설정에 {@code ${STORAGE_DIR}}를 쓰고 환경 변수를 빠뜨리면 Spring은 실패하지 않고 그 글자를 그대로 넘기는데,
 * 그 값은 상대 경로라 여기서 걸린다.
 */
@ConfigurationProperties("identityv.storage")
public record StorageProperties(Path root) {

    public StorageProperties {
        if (root == null || !root.isAbsolute()) {
            throw new IllegalArgumentException("identityv.storage.root에는 절대 경로가 필요합니다: " + root);
        }
    }
}
