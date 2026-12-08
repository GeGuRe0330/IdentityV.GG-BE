package gg.identityv.match.domain;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.assertThatNoException;

class DeclaredMatchTest {

    private static final List<String> SURVIVORS = List.of("투우사", "포워드", "작곡가", "장난감 상인");

    @Test
    @DisplayName("사용자 영상은 티어 없이, 상위 티어 영상은 티어와 함께 만든다.")
    void valid() {
        assertThatNoException().isThrownBy(() -> declare(VideoKind.USER, null, SURVIVORS, "투우사"));
        assertThatNoException().isThrownBy(() -> declare(VideoKind.RANKER, SourceTier.PEAK_7, SURVIVORS, "투우사"));
    }

    @Test
    @DisplayName("생존자가 4명이 아니거나 빈 이름이 있으면 거부한다.")
    void survivorsMustBeFour() {
        assertRejected(VideoKind.USER, null, List.of("투우사", "포워드", "작곡가"), "투우사", "생존자 4명");
        assertRejected(VideoKind.USER, null, List.of("투우사", "포워드", "작곡가", " "), "투우사", "생존자 4명");
        assertRejected(VideoKind.USER, null, null, "투우사", "생존자 4명");
    }

    @Test
    @DisplayName("DB 컬럼보다 긴 이름(51자)은 거부하고, 50자는 받는다.")
    void nameLength() {
        String fifty = "가".repeat(50);
        String tooLong = "가".repeat(51);

        assertThatNoException().isThrownBy(() ->
                new DeclaredMatch(VideoKind.USER, null, fifty, "울보", MatchMode.RANK, SURVIVORS, "투우사"));
        assertThatThrownBy(() -> new DeclaredMatch(VideoKind.USER, null, tooLong, "울보", MatchMode.RANK, SURVIVORS, "투우사"))
                .hasMessageContaining("50자");
        assertThatThrownBy(() -> new DeclaredMatch(VideoKind.USER, null, "달빛강 공원", tooLong, MatchMode.RANK, SURVIVORS, "투우사"))
                .hasMessageContaining("50자");
        assertRejected(VideoKind.USER, null, List.of("투우사", "포워드", "작곡가", tooLong), "투우사", "50자");
    }

    @Test
    @DisplayName("내 생존자는 생존자 4명 안에 있어야 한다.")
    void mySurvivorMustBeAmongSurvivors() {
        assertRejected(VideoKind.USER, null, SURVIVORS, "선지자", "내 생존자");
    }

    @Test
    @DisplayName("티어는 상위 티어 영상에만, 그리고 반드시 지정한다.")
    void tierOnlyForRanker() {
        assertRejected(VideoKind.RANKER, null, SURVIVORS, "투우사", "티어를 골라");
        assertRejected(VideoKind.USER, SourceTier.TIER_7, SURVIVORS, "투우사", "상위 티어 영상에만");
        assertRejected(VideoKind.TUNING, SourceTier.TIER_7, SURVIVORS, "투우사", "상위 티어 영상에만");
    }

    @Test
    @DisplayName("종류·모드·맵·감시자가 비면 거부한다.")
    void requiredValues() {
        assertThatThrownBy(() -> new DeclaredMatch(null, null, "달빛강 공원", "울보", MatchMode.RANK, SURVIVORS, "투우사"))
                .isInstanceOf(InvalidDeclarationException.class);
        assertThatThrownBy(() -> new DeclaredMatch(VideoKind.USER, null, " ", "울보", MatchMode.RANK, SURVIVORS, "투우사"))
                .isInstanceOf(InvalidDeclarationException.class);
        assertThatThrownBy(() -> new DeclaredMatch(VideoKind.USER, null, "달빛강 공원", null, MatchMode.RANK, SURVIVORS, "투우사"))
                .isInstanceOf(InvalidDeclarationException.class);
        assertThatThrownBy(() -> new DeclaredMatch(VideoKind.USER, null, "달빛강 공원", "울보", null, SURVIVORS, "투우사"))
                .isInstanceOf(InvalidDeclarationException.class);
    }

    private static DeclaredMatch declare(VideoKind kind, SourceTier tier, List<String> survivors, String mine) {
        return new DeclaredMatch(kind, tier, "달빛강 공원", "울보", MatchMode.RANK, survivors, mine);
    }

    private static void assertRejected(VideoKind kind, SourceTier tier, List<String> survivors, String mine, String message) {
        assertThatThrownBy(() -> declare(kind, tier, survivors, mine))
                .isInstanceOf(InvalidDeclarationException.class)
                .hasMessageContaining(message);
    }
}
