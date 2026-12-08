package gg.identityv.match.query;

import java.util.List;

public record UploadSnapshot(
        Long id,
        Long uploaderId,
        String kind,
        String videoKey,
        String mapName,
        String hunter,
        List<String> survivors,
        String mySurvivor,
        String mode,
        String perspective
) {

    public UploadSnapshot {
        survivors = List.copyOf(survivors);
    }
}
