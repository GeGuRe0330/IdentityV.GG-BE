package gg.identityv.match.application.dto;

import gg.identityv.match.domain.Upload;

import java.time.Instant;

public record UploadInfo(Long id, Instant uploadedAt) {

    public static UploadInfo from(Upload upload) {
        return new UploadInfo(upload.getId(), upload.getCreatedAt());
    }
}
