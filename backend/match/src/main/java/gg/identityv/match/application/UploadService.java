package gg.identityv.match.application;

import gg.identityv.common.exception.BusinessException;
import gg.identityv.common.security.CurrentUser;
import gg.identityv.common.storage.StorageService;
import gg.identityv.match.application.dto.UploadInfo;
import gg.identityv.match.application.dto.VideoFile;
import gg.identityv.match.domain.DeclaredMatch;
import gg.identityv.match.domain.Upload;
import gg.identityv.match.domain.UploadRepository;
import gg.identityv.match.domain.VideoKind;
import gg.identityv.match.event.UploadCreated;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

@Slf4j
@Service
public class UploadService {

    private static final Set<String> ALLOWED_EXTENSIONS = Set.of("mp4", "mov");
    private static final String UNSUPPORTED_FILE_MESSAGE = "mp4 또는 mov 영상만 올릴 수 있어요.";

    private final UploadRepository uploadRepository;
    private final StorageService storageService;
    private final ApplicationEventPublisher eventPublisher;
    private final TransactionTemplate transactionTemplate;

    public UploadService(UploadRepository uploadRepository, StorageService storageService,
                         ApplicationEventPublisher eventPublisher, PlatformTransactionManager transactionManager) {
        this.uploadRepository = uploadRepository;
        this.storageService = storageService;
        this.eventPublisher = eventPublisher;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    /**
     * 파일 저장은 트랜잭션 밖에서 한다. 수백 MB를 복사하는 동안 DB 커넥션을 쥐지 않기 위해서다.
     * 저장한 파일은 <b>DB에 남지 않는 것이 확실할 때만</b> 지운다: 저장·트랜잭션 시작에 실패했거나,
     * 커밋을 시도하기 전에 롤백된 경우다. 커밋을 시도한 뒤의 실패는 모두 남긴다. 커밋 중 연결이 끊기면
     * DB에는 반영됐는데도 Spring이 "롤백됨"으로 알려주기 때문이다. "DB에는 있는데 원본이 없는" 상태가 파일이 남는 것보다 나쁘다.
     *
     * <p>트랜잭션 없이 호출한다. 바깥 트랜잭션이 있으면 거기에 참여해, 파일 복사 동안에도 그 트랜잭션이 유지된다.
     */
    public UploadInfo upload(CurrentUser user, DeclaredMatch declared, VideoFile file) {
        if (declared.kind() != VideoKind.USER && !user.isAdmin()) {
            throw new BusinessException(HttpStatus.FORBIDDEN, "관리자만 올릴 수 있는 영상 종류예요.");
        }
        String extension = verifiedExtension(file);
        String videoKey = "uploads/" + UUID.randomUUID() + "." + extension;

        AtomicBoolean cleanupHandedOver = new AtomicBoolean();
        try {
            store(videoKey, file);
            return transactionTemplate.execute(status -> {
                deleteIfRolledBackBeforeCommit(videoKey);
                cleanupHandedOver.set(true);
                Upload upload = uploadRepository.save(Upload.register(user.id(), declared, videoKey));
                eventPublisher.publishEvent(new UploadCreated(upload.getId()));
                return UploadInfo.from(upload);
            });
        } catch (RuntimeException e) {
            if (!cleanupHandedOver.get()) {
                deleteQuietly(videoKey);
            }
            throw e;
        }
    }

    private void deleteIfRolledBackBeforeCommit(String videoKey) {
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            private boolean commitAttempted;

            @Override
            public void beforeCommit(boolean readOnly) {
                commitAttempted = true;
            }

            @Override
            public void afterCompletion(int status) {
                if (status == STATUS_ROLLED_BACK && !commitAttempted) {
                    deleteQuietly(videoKey);
                }
            }
        });
    }

    private String verifiedExtension(VideoFile file) {
        if (file.size() <= 0) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "빈 파일이에요.");
        }
        String name = file.originalName() == null ? "" : file.originalName();
        int dot = name.lastIndexOf('.');
        String extension = dot < 1 ? "" : name.substring(dot + 1).toLowerCase(Locale.ROOT);
        if (!ALLOWED_EXTENSIONS.contains(extension) || !looksLikeMp4(file)) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, UNSUPPORTED_FILE_MESSAGE);
        }
        return extension;
    }

    /** mp4·mov는 5번째 바이트부터 "ftyp"이다. 이름만 바꾼 파일을 거른다(영상 내용 검사는 워커가 한다). */
    private boolean looksLikeMp4(VideoFile file) {
        try (InputStream in = file.content().open()) {
            byte[] header = in.readNBytes(8);
            return header.length == 8 && "ftyp".equals(new String(header, 4, 4, StandardCharsets.US_ASCII));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private void store(String key, VideoFile file) {
        try (InputStream in = file.content().open()) {
            storageService.save(key, in);
        } catch (IOException e) {
            throw new UncheckedIOException("영상 저장에 실패했습니다.", e);
        }
    }

    private void deleteQuietly(String key) {
        try {
            storageService.delete(key);
        } catch (IOException e) {
            log.error("업로드 실패 후 파일을 지우지 못했습니다: {}", key, e);
        }
    }
}
