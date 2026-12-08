package gg.identityv.match.domain;

import gg.identityv.common.entity.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

/** 영상 한 건. {@code createdAt}이 업로드 시각이다. */
@Entity
@Table(name = "uploads")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Upload extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "uploader_id", nullable = false, updatable = false)
    private Long uploaderId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private VideoKind kind;

    @Enumerated(EnumType.STRING)
    @Column(name = "source_tier", length = 16)
    private SourceTier sourceTier;

    @Column(name = "map_name", nullable = false, length = 50)
    private String mapName;

    @Column(nullable = false, length = 50)
    private String hunter;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private MatchMode mode;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false)
    private List<String> survivors;

    @Column(name = "my_survivor", nullable = false, length = 50)
    private String mySurvivor;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private Perspective perspective;

    /** 원본 영상의 저장 키. 분석이 끝나면 원본을 지우고 null이 된다. */
    @Column(name = "video_key")
    private String videoKey;

    @Column(name = "proxy_key")
    private String proxyKey;

    @Column(name = "screen_profile", length = 50)
    private String screenProfile;

    @Column(name = "game_patch", length = 50)
    private String gamePatch;

    @Column(name = "is_eval_set", nullable = false)
    private boolean evalSet;

    @Column(name = "duration_ms")
    private Long durationMs;

    @Column(name = "deleted_at")
    private Instant deletedAt;

    public static Upload register(Long uploaderId, DeclaredMatch declared, String videoKey) {
        Upload upload = new Upload();
        upload.uploaderId = Objects.requireNonNull(uploaderId);
        upload.videoKey = Objects.requireNonNull(videoKey);
        upload.kind = declared.kind();
        upload.sourceTier = declared.sourceTier();
        upload.mapName = declared.mapName();
        upload.hunter = declared.hunter();
        upload.mode = declared.mode();
        upload.survivors = declared.survivors();
        upload.mySurvivor = declared.mySurvivor();
        upload.perspective = Perspective.SURVIVOR;
        return upload;
    }

    public void applyAnalysis(String proxyKey, String screenProfile, long durationMs) {
        this.proxyKey = proxyKey;
        this.screenProfile = screenProfile;
        this.durationMs = durationMs;
    }

    /** 원본 파일을 지운 뒤 호출한다. */
    public void removeOriginal() {
        this.videoKey = null;
    }
}
