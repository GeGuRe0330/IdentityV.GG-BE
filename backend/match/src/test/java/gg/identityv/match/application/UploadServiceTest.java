package gg.identityv.match.application;

import gg.identityv.common.exception.BusinessException;
import gg.identityv.common.security.CurrentUser;
import gg.identityv.common.storage.LocalStorageService;
import gg.identityv.common.storage.StorageProperties;
import gg.identityv.match.application.dto.VideoFile;
import gg.identityv.match.domain.DeclaredMatch;
import gg.identityv.match.domain.MatchMode;
import gg.identityv.match.domain.SourceTier;
import gg.identityv.match.domain.Upload;
import gg.identityv.match.domain.UploadRepository;
import gg.identityv.match.domain.VideoKind;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionSystemException;
import org.springframework.transaction.support.AbstractPlatformTransactionManager;
import org.springframework.transaction.support.DefaultTransactionStatus;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class UploadServiceTest {

    private static final CurrentUser ADMIN = new CurrentUser(1L, CurrentUser.Role.ADMIN);
    private static final CurrentUser USER = new CurrentUser(2L, CurrentUser.Role.USER);

    @TempDir
    Path root;

    private final UploadRepository repository = mock(UploadRepository.class);
    private final ApplicationEventPublisher events = mock(ApplicationEventPublisher.class);
    private final FakeTransactionManager transactions = new FakeTransactionManager();
    private UploadService service;

    @BeforeEach
    void setUp() {
        service = new UploadService(repository, new LocalStorageService(new StorageProperties(root)),
                events, transactions);
    }

    @Test
    @DisplayName("DB 저장이 실패해 롤백되면 저장한 파일을 지우고 예외를 그대로 던진다.")
    void deletesFileWhenPersistenceFails() throws IOException {
        when(repository.save(any(Upload.class))).thenThrow(new IllegalStateException("DB 오류"));

        assertThatThrownBy(() -> service.upload(ADMIN, userMatch(), mp4("match.mp4")))
                .isInstanceOf(IllegalStateException.class);

        assertThat(storedFiles()).isEmpty();
        verifyNoInteractions(events);
    }

    @Test
    @DisplayName("트랜잭션을 시작하지 못하면 저장한 파일을 지운다.")
    void deletesFileWhenTransactionCannotStart() throws IOException {
        transactions.failBegin = true;

        assertThatThrownBy(() -> service.upload(ADMIN, userMatch(), mp4("match.mp4")))
                .isInstanceOf(CannotCreateTransactionException.class);

        assertThat(storedFiles()).isEmpty();
    }

    @Test
    @DisplayName("저장 뒤 스트림을 닫다가 실패해도 파일이 남지 않는다.")
    void deletesFileWhenClosingStreamFails() throws IOException {
        AtomicInteger opened = new AtomicInteger();
        byte[] bytes = mp4Bytes();
        VideoFile file = new VideoFile("match.mp4", bytes.length, () -> {
            boolean storing = opened.incrementAndGet() == 2;   // 첫 번째는 헤더 확인
            return new ByteArrayInputStream(bytes) {
                @Override
                public void close() throws IOException {
                    if (storing) {
                        throw new IOException("close 실패");
                    }
                }
            };
        });

        assertThatThrownBy(() -> service.upload(ADMIN, userMatch(), file)).isInstanceOf(UncheckedIOException.class);

        assertThat(storedFiles()).isEmpty();
        verifyNoInteractions(repository, events);
    }

    @Test
    @DisplayName("커밋 뒤에 예외가 나면 DB에 남았으므로 파일을 지우지 않는다.")
    void keepsFileWhenFailingAfterCommit() throws IOException {
        when(repository.save(any(Upload.class))).thenAnswer(call -> call.getArgument(0));
        doAnswer(call -> {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    throw new IllegalStateException("커밋 후 오류");
                }
            });
            return null;
        }).when(events).publishEvent(any(Object.class));

        assertThatThrownBy(() -> service.upload(ADMIN, userMatch(), mp4("match.mp4")))
                .isInstanceOf(IllegalStateException.class);

        assertThat(storedFiles()).hasSize(1);
    }

    @Test
    @DisplayName("커밋 결과를 알 수 없으면 파일을 남긴다.")
    void keepsFileWhenCommitOutcomeIsUnknown() throws IOException {
        when(repository.save(any(Upload.class))).thenAnswer(call -> call.getArgument(0));
        transactions.failCommit = true;

        assertThatThrownBy(() -> service.upload(ADMIN, userMatch(), mp4("match.mp4")))
                .isInstanceOf(TransactionSystemException.class);

        assertThat(storedFiles()).hasSize(1);
    }

    @Test
    @DisplayName("일반 사용자는 상위 티어·튜닝 영상을 올릴 수 없고 파일도 저장되지 않는다.")
    void onlyAdminUploadsRankerAndTuning() throws IOException {
        for (DeclaredMatch declared : List.of(match(VideoKind.RANKER, SourceTier.TIER_7), match(VideoKind.TUNING, null))) {
            assertThatThrownBy(() -> service.upload(USER, declared, mp4("match.mp4")))
                    .isInstanceOfSatisfying(BusinessException.class,
                            e -> assertThat(e.getStatus()).isEqualTo(HttpStatus.FORBIDDEN));
        }
        assertThat(storedFiles()).isEmpty();
        verifyNoInteractions(repository, events);
    }

    @Test
    @DisplayName("빈 파일, 다른 확장자, 이름만 mp4인 파일은 거부한다.")
    void rejectsUnsupportedFiles() throws IOException {
        for (VideoFile file : List.of(
                file("match.mp4", new byte[0]),
                file("match.avi", mp4Bytes()),
                file("match", mp4Bytes()),
                file("mp4", mp4Bytes()),
                file(".mov", mp4Bytes()),
                file("match.", mp4Bytes()),
                file("fake.mp4", "this is a text file".getBytes(StandardCharsets.UTF_8)))) {
            assertThatThrownBy(() -> service.upload(ADMIN, userMatch(), file))
                    .isInstanceOfSatisfying(BusinessException.class,
                            e -> assertThat(e.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST));
        }
        assertThat(storedFiles()).isEmpty();
        verifyNoInteractions(repository, events);
    }

    private static DeclaredMatch userMatch() {
        return match(VideoKind.USER, null);
    }

    private static DeclaredMatch match(VideoKind kind, SourceTier tier) {
        return new DeclaredMatch(kind, tier, "달빛강 공원", "울보", MatchMode.RANK,
                List.of("투우사", "포워드", "작곡가", "장난감 상인"), "투우사");
    }

    private static VideoFile mp4(String name) {
        return file(name, mp4Bytes());
    }

    private static VideoFile file(String name, byte[] bytes) {
        return new VideoFile(name, bytes.length, () -> new ByteArrayInputStream(bytes));
    }

    private static byte[] mp4Bytes() {
        return new byte[]{0, 0, 0, 24, 'f', 't', 'y', 'p', 'm', 'p', '4', '2'};
    }

    private List<Path> storedFiles() throws IOException {
        try (Stream<Path> files = Files.walk(root)) {
            return files.filter(Files::isRegularFile).toList();
        }
    }

    /** 실제 Spring 트랜잭션 흐름(동기화 콜백)을 그대로 타고, 시작·커밋 실패만 흉내 낸다. */
    private static class FakeTransactionManager extends AbstractPlatformTransactionManager {

        private boolean failBegin;
        private boolean failCommit;

        @Override
        protected Object doGetTransaction() {
            return new Object();
        }

        @Override
        protected void doBegin(Object transaction, TransactionDefinition definition) {
            if (failBegin) {
                throw new CannotCreateTransactionException("연결 실패");
            }
        }

        @Override
        protected void doCommit(DefaultTransactionStatus status) {
            if (failCommit) {
                throw new TransactionSystemException("커밋 중 연결 끊김");
            }
        }

        @Override
        protected void doRollback(DefaultTransactionStatus status) {
        }
    }
}
