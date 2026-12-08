package gg.identityv.match.application;

import gg.identityv.common.storage.StorageService;
import gg.identityv.match.domain.UploadRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.UncheckedIOException;

@Component
@RequiredArgsConstructor
class OriginalRemover {

    private final UploadRepository uploadRepository;
    private final StorageService storageService;

    /**
     * 원본이 필요 없다는 사실이 <b>커밋된 뒤에만</b> 실행된다. 삭제에 실패하면 이벤트가 남아 다시 처리되고,
     * 이미 지운 경우에는 아무 일도 하지 않는다.
     */
    @ApplicationModuleListener
    void on(OriginalDiscarded event) {
        uploadRepository.findById(event.uploadId())
                .filter(upload -> upload.getVideoKey() != null)
                .ifPresent(upload -> {
                    try {
                        storageService.delete(upload.getVideoKey());
                    } catch (IOException e) {
                        throw new UncheckedIOException("원본을 지우지 못했습니다: " + upload.getVideoKey(), e);
                    }
                    upload.removeOriginal();
                });
    }
}
