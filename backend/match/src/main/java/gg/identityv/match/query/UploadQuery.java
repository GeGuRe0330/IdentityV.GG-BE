package gg.identityv.match.query;

import java.util.Optional;

public interface UploadQuery {

    /** 삭제된 업로드는 없는 것으로 본다. */
    Optional<UploadSnapshot> find(Long uploadId);
}
