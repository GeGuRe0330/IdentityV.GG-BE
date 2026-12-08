package gg.identityv.match.presentation.dto;

import gg.identityv.match.application.dto.UploadInfo;

import java.time.Instant;

public record UploadResponse(Long matchId, Instant uploadedAt) {

    public static UploadResponse from(UploadInfo info) {
        return new UploadResponse(info.id(), info.uploadedAt());
    }
}
