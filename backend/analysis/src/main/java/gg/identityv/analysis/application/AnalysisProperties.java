package gg.identityv.analysis.application;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

/**
 * @param ruleVersion   분석에 쓰는 감지·판정 규칙 버전
 * @param resubmitAfter 이 시간이 지나도록 처리되지 않은 이벤트(큐 발행 실패 등)를 다시 처리한다
 */
@ConfigurationProperties("identityv.analysis")
public record AnalysisProperties(
        @DefaultValue("r1") String ruleVersion,
        @DefaultValue("1m") Duration resubmitAfter
) {
}
