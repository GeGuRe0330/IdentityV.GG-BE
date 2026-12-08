package gg.identityv.match.application;

import gg.identityv.match.domain.Upload;
import gg.identityv.match.domain.UploadRepository;
import gg.identityv.match.query.UploadQuery;
import gg.identityv.match.query.UploadSnapshot;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

@Service
@RequiredArgsConstructor
class UploadQueryService implements UploadQuery {

    private final UploadRepository uploadRepository;

    @Override
    @Transactional(readOnly = true)
    public Optional<UploadSnapshot> find(Long uploadId) {
        return uploadRepository.findById(uploadId)
                .filter(upload -> upload.getDeletedAt() == null)
                .map(UploadQueryService::snapshot);
    }

    private static UploadSnapshot snapshot(Upload upload) {
        return new UploadSnapshot(upload.getId(), upload.getUploaderId(), upload.getKind().name(), upload.getVideoKey(),
                upload.getMapName(), upload.getHunter(), upload.getSurvivors(), upload.getMySurvivor(),
                upload.getMode().name(), upload.getPerspective().name());
    }
}
