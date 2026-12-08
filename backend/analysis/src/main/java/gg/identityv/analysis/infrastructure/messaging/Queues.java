package gg.identityv.analysis.infrastructure.messaging;

/** 큐 이름. 워커도 같은 이름과 인자로 선언해야 한다 (worker-contract). */
public final class Queues {

    public static final String REQUEST = "analysis.request";
    public static final String PROGRESS = "analysis.progress";
    public static final String RESULT = "analysis.result";
    public static final String DEAD_LETTER = "analysis.dlq";
    public static final String DEAD_LETTER_EXCHANGE = "analysis.dlx";

    private Queues() {
    }
}
