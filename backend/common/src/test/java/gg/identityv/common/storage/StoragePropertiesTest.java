package gg.identityv.common.storage;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;

class StoragePropertiesTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(StorageConfig.class);

    @Test
    @DisplayName("절대 경로면 시작한다.")
    void startsWithAbsolutePath() {
        runner.withPropertyValues("identityv.storage.root=/var/identityv")
                .run(context -> assertThat(context).hasNotFailed());
    }

    @Test
    @DisplayName("저장 경로 설정이 없으면 시작에 실패한다.")
    void failsWithoutRoot() {
        runner.run(context -> assertThat(context).hasFailed());
    }

    @ParameterizedTest
    @ValueSource(strings = {"${NOT_SET_STORAGE_DIR}", "relative/dir", ""})
    @DisplayName("환경 변수가 풀리지 않았거나 상대 경로·빈 값이면 시작에 실패한다.")
    void failsWithUnusableRoot(String root) {
        runner.withPropertyValues("identityv.storage.root=" + root)
                .run(context -> assertThat(context).hasFailed());
    }
}
