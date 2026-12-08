package gg.identityv.match.infrastructure;

import gg.identityv.match.domain.Upload;
import gg.identityv.match.domain.UploadRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
@RequiredArgsConstructor
class UploadRepositoryAdapter implements UploadRepository {

    private final UploadJpaRepository jpaRepository;

    @Override
    public Upload save(Upload upload) {
        return jpaRepository.save(upload);
    }

    @Override
    public Optional<Upload> findById(Long id) {
        return jpaRepository.findById(id);
    }
}
