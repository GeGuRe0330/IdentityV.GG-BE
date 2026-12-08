package gg.identityv.match.domain;

import java.util.List;

/** 올린 사람이 지정한 경기 정보. 영상과의 대조는 분석 워커가 한다. */
public record DeclaredMatch(
        VideoKind kind,
        SourceTier sourceTier,
        String mapName,
        String hunter,
        MatchMode mode,
        List<String> survivors,
        String mySurvivor
) {

    private static final int SURVIVOR_COUNT = 4;
    /** uploads 테이블의 이름 컬럼 길이와 같다. */
    private static final int MAX_NAME_LENGTH = 50;

    public DeclaredMatch {
        if (kind == null || mode == null || isBlank(mapName) || isBlank(hunter) || isBlank(mySurvivor)) {
            throw new InvalidDeclarationException("경기 정보를 모두 입력해 주세요.");
        }
        if (survivors == null || survivors.size() != SURVIVOR_COUNT || survivors.stream().anyMatch(DeclaredMatch::isBlank)) {
            throw new InvalidDeclarationException("생존자 4명을 모두 골라 주세요.");
        }
        survivors = List.copyOf(survivors);
        if (isTooLong(mapName) || isTooLong(hunter) || survivors.stream().anyMatch(DeclaredMatch::isTooLong)) {
            throw new InvalidDeclarationException("이름은 50자까지 입력할 수 있어요.");
        }
        if (!survivors.contains(mySurvivor)) {
            throw new InvalidDeclarationException("내 생존자는 생존자 4명 중에서 골라 주세요.");
        }
        if (kind == VideoKind.RANKER && sourceTier == null) {
            throw new InvalidDeclarationException("상위 티어 영상은 티어를 골라 주세요.");
        }
        if (kind != VideoKind.RANKER && sourceTier != null) {
            throw new InvalidDeclarationException("티어는 상위 티어 영상에만 지정해요.");
        }
    }

    private static boolean isTooLong(String value) {
        return value.length() > MAX_NAME_LENGTH;
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
