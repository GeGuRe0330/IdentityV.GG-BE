package gg.identityv.match;

import gg.identityv.TestInfrastructure;
import gg.identityv.common.security.CurrentUser;
import gg.identityv.common.storage.StorageService;
import gg.identityv.match.application.UploadService;
import gg.identityv.match.application.dto.VideoFile;
import gg.identityv.match.domain.DeclaredMatch;
import gg.identityv.match.domain.MatchMode;
import gg.identityv.match.domain.VideoKind;
import gg.identityv.match.event.UploadCreated;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DelegatingDataSource;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import javax.sql.DataSource;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;

/** 실제 JPA·PostgreSQL 트랜잭션에서 "DB에 기록이 있으면 원본 파일도 있다"가 지켜지는지 확인한다. */
@SpringBootTest
@ActiveProfiles("dev")
@Import({TestInfrastructure.class, UploadConsistencyTest.Faults.class})
class UploadConsistencyTest {

    private static final byte[] MP4 = {0, 0, 0, 24, 'f', 't', 'y', 'p', 'm', 'p', '4', '2'};

    @Autowired UploadService uploadService;
    @MockitoSpyBean StorageService storageService;
    @Autowired JdbcTemplate jdbcTemplate;
    @Autowired Faults faults;

    @BeforeEach
    void captureUploadKey() throws IOException {
        doAnswer(call -> {
            faults.uploadKey.set(call.getArgument(0));
            return call.callRealMethod();
        }).when(storageService).save(anyString(), any(InputStream.class));
    }

    @BeforeEach
    void targetThisThread() {
        faults.target = Thread.currentThread();
    }

    @AfterEach
    void reset() {
        faults.mode.set(Fault.NONE);
        faults.uploadKey.set(null);
    }

    @Test
    @DisplayName("저장 중 DB가 거부해 롤백되면 기록도 파일도 남지 않는다.")
    void rollback() {
        faults.mode.set(Fault.LISTENER_THROWS);

        assertThatThrownBy(this::upload).isInstanceOf(IllegalStateException.class);

        assertThat(rows()).isZero();
        assertThat(storageService.exists(faults.uploadKey.get())).isFalse();
    }

    @Test
    @DisplayName("커밋 뒤에 예외가 나면 기록과 파일이 모두 남는다.")
    void failureAfterCommit() {
        faults.mode.set(Fault.AFTER_COMMIT_THROWS);

        assertThatThrownBy(this::upload).isInstanceOf(IllegalStateException.class);

        assertKept();
    }

    @Test
    @DisplayName("DB에는 커밋됐는데 응답이 끊겨도 원본 파일을 지우지 않는다.")
    void commitResponseLost() {
        faults.mode.set(Fault.COMMIT_RESPONSE_LOST);

        assertThatThrownBy(this::upload).isInstanceOf(RuntimeException.class);

        assertKept();
    }

    private void upload() {
        uploadService.upload(new CurrentUser(1L, CurrentUser.Role.ADMIN),
                new DeclaredMatch(VideoKind.USER, null, "달빛강 공원", "울보", MatchMode.RANK,
                        List.of("투우사", "포워드", "작곡가", "장난감 상인"), "투우사"),
                new VideoFile("match.mp4", MP4.length, () -> new ByteArrayInputStream(MP4)));
    }

    private long rows() {
        String key = faults.uploadKey.get();
        return jdbcTemplate.queryForObject("select count(*) from uploads where video_key = ?", Long.class, key);
    }

    private void assertKept() {
        assertThat(rows()).isOne();
        assertThat(storageService.exists(faults.uploadKey.get())).isTrue();
    }

    enum Fault {
        NONE, LISTENER_THROWS, AFTER_COMMIT_THROWS, COMMIT_RESPONSE_LOST
    }

    @TestConfiguration
    static class Faults {

        final AtomicReference<Fault> mode = new AtomicReference<>(Fault.NONE);
        final AtomicReference<String> uploadKey = new AtomicReference<>();
        /** 비동기 리스너의 커밋이 아니라 업로드를 부른 스레드의 커밋에만 장애를 낸다. */
        volatile Thread target;
        @EventListener
        void onUpload(UploadCreated event) {
            if (mode.get() == Fault.LISTENER_THROWS) {
                throw new IllegalStateException("리스너 실패");
            }
            if (mode.get() == Fault.AFTER_COMMIT_THROWS) {
                TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                    @Override
                    public void afterCommit() {
                        throw new IllegalStateException("커밋 후 실패");
                    }
                });
            }
        }

        /** 커밋을 실제로 수행한 뒤 연결 오류를 던지는 DataSource. */
        @Bean
        static BeanPostProcessor commitFaultInjector(org.springframework.beans.factory.ObjectProvider<Faults> faults) {
            return new BeanPostProcessor() {
                @Override
                public Object postProcessAfterInitialization(Object bean, String beanName) {
                    if (!(bean instanceof DataSource dataSource)) {
                        return bean;
                    }
                    return new DelegatingDataSource(dataSource) {
                        @Override
                        public Connection getConnection() throws SQLException {
                            return faulty(super.getConnection(), faults);
                        }
                    };
                }
            };
        }

        private static Connection faulty(Connection target, org.springframework.beans.factory.ObjectProvider<Faults> faults) {
            return (Connection) Proxy.newProxyInstance(Connection.class.getClassLoader(), new Class<?>[]{Connection.class},
                    (proxy, method, args) -> {
                        try {
                            Object result = method.invoke(target, args);
                            if (method.getName().equals("commit") && faults.getObject().mode.get() == Fault.COMMIT_RESPONSE_LOST
                                    && faults.getObject().target == Thread.currentThread()) {
                                faults.getObject().mode.set(Fault.NONE);
                                throw new SQLException("connection lost after commit", "08006");
                            }
                            return result;
                        } catch (InvocationTargetException e) {
                            throw e.getCause();
                        }
                    });
        }
    }
}
