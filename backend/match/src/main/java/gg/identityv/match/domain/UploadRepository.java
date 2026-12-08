package gg.identityv.match.domain;

import java.util.Optional;

public interface UploadRepository {

    Upload save(Upload upload);

    Optional<Upload> findById(Long id);
}
