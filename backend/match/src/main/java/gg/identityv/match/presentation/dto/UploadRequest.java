package gg.identityv.match.presentation.dto;

import gg.identityv.match.domain.DeclaredMatch;
import gg.identityv.match.domain.MatchMode;
import gg.identityv.match.domain.SourceTier;
import gg.identityv.match.domain.VideoKind;

import java.util.List;

/** multipart 폼 필드. 값 검증은 {@link DeclaredMatch}가 한다. */
public record UploadRequest(
        VideoKind kind,
        SourceTier sourceTier,
        String mapName,
        String hunter,
        MatchMode mode,
        List<String> survivors,
        String mySurvivor
) {

    public DeclaredMatch toDeclaredMatch() {
        return new DeclaredMatch(kind, sourceTier, mapName, hunter, mode, survivors, mySurvivor);
    }
}
