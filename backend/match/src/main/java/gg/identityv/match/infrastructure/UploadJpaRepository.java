package gg.identityv.match.infrastructure;

import gg.identityv.match.domain.Upload;
import org.springframework.data.jpa.repository.JpaRepository;

interface UploadJpaRepository extends JpaRepository<Upload, Long> {
}
