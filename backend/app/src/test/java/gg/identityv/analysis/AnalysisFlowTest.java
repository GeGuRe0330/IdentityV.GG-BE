package gg.identityv.analysis;

import gg.identityv.TestInfrastructure;
import gg.identityv.analysis.application.AnalysisJobService;
import gg.identityv.analysis.domain.AnalysisJob;
import gg.identityv.analysis.domain.AnalysisJobRepository;
import gg.identityv.analysis.domain.Stage;
import gg.identityv.common.security.CurrentUser;
import gg.identityv.common.security.CurrentUserProvider;
import gg.identityv.match.application.UploadService;
import gg.identityv.match.application.dto.VideoFile;
import gg.identityv.match.domain.DeclaredMatch;
import gg.identityv.match.domain.MatchMode;
import gg.identityv.match.domain.VideoKind;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.AmqpAdmin;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageBuilder;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.modulith.events.IncompleteEventPublications;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.client.RestClient;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;
import static org.mockito.Mockito.doReturn;

/** 업로드 → 작업 생성 → 큐 발행 → 진행 수신 → 상태 조회를 실제 PostgreSQL·RabbitMQ로 확인한다. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("dev")
@Import(TestInfrastructure.class)
class AnalysisFlowTest {

    private static final byte[] MP4 = {0, 0, 0, 24, 'f', 't', 'y', 'p', 'm', 'p', '4', '2'};
    private static final Duration WAIT = Duration.ofSeconds(10);

    @LocalServerPort int port;
    @Autowired UploadService uploadService;
    @Autowired AnalysisJobService analysisJobService;
    @Autowired RabbitTemplate rabbitTemplate;
    @Autowired AmqpAdmin amqpAdmin;
    @Autowired List<Queue> queues;
    @Autowired JdbcTemplate jdbcTemplate;
    @Autowired IncompleteEventPublications publications;
    @Autowired AnalysisJobRepository jobRepository;
    @Autowired PlatformTransactionManager transactionManager;
    @MockitoSpyBean CurrentUserProvider currentUserProvider;

    /** 비동기 처리(이벤트, 진행 알림)가 끝난 뒤에 다음 테스트가 테이블을 비우게 한다. */
    @AfterEach
    void awaitAsyncWork() {
        await().atMost(WAIT).untilAsserted(() -> {
            assertThat(pendingEvents()).isZero();
            assertThat(amqpAdmin.getQueueInfo("analysis.progress").getMessageCount()).isZero();
        });
    }

    @BeforeEach
    void clean() {
        queues.forEach(queue -> {
            amqpAdmin.declareQueue(queue);
            amqpAdmin.purgeQueue(queue.getName(), false);
        });
        jdbcTemplate.execute("truncate moments, state_snapshots, matches, analysis_jobs, uploads, event_publication restart identity");
    }

    @Test
    @DisplayName("업로드하면 작업이 만들어지고 계약대로의 요청이 큐에 들어가며, 처리한 이벤트는 지워진다.")
    void uploadCreatesJobAndSendsRequest() {
        Long matchId = upload();

        String request = receive("analysis.request");

        assertThat(request).contains(
                "\"schemaVersion\":1", "\"jobId\":1", "\"kind\":\"USER\"", "\"videoKey\":\"uploads/",
                "\"proxyVideoKey\":null", "\"detectors\":null", "\"ruleVersion\":\"r1\"", "\"outputPrefix\":\"analysis/1/\"",
                "\"map\":\"달빛강 공원\"", "\"hunter\":\"울보\"", "\"mySurvivor\":\"투우사\"", "\"mode\":\"RANK\"",
                "\"perspective\":\"SURVIVOR\"", "\"survivors\":[\"투우사\",\"포워드\",\"작곡가\",\"장난감 상인\"]");
        assertThat(jobCount(matchId)).isOne();
        await().atMost(WAIT).untilAsserted(() -> assertThat(pendingEvents()).isZero());
    }

    @Test
    @DisplayName("큐에 전달하지 못하면 작업은 대기로, 이벤트는 미완료로 남고, 다시 처리하면 전달된다.")
    void resendsWhenPublishFails() {
        amqpAdmin.deleteQueue("analysis.request");

        Long matchId = upload();

        await().atMost(WAIT).untilAsserted(() -> assertThat(jobCount(matchId)).isOne());
        await().pollDelay(Duration.ofSeconds(1)).atMost(WAIT)
                .untilAsserted(() -> assertThat(pendingEvents()).isOne());
        assertThat(jobStatus()).isEqualTo("QUEUED");

        queues.forEach(amqpAdmin::declareQueue);
        publications.resubmitIncompletePublicationsOlderThan(Duration.ZERO);

        assertThat(receive("analysis.request")).contains("\"jobId\":1");
        await().atMost(WAIT).untilAsserted(() -> assertThat(pendingEvents()).isZero());
    }

    @Test
    @DisplayName("같은 업로드 이벤트를 다시 처리해도 작업은 하나다.")
    void oneJobPerUpload() {
        Long matchId = upload();
        receive("analysis.request");

        analysisJobService.queueFirstAnalysis(matchId);

        assertThat(jobCount(matchId)).isOne();
        assertThat(rabbitTemplate.receive("analysis.request", 500)).isNull();
    }

    @Test
    @DisplayName("두 트랜잭션이 동시에 첫 작업을 만들려 하면 DB가 하나만 받는다.")
    void concurrentFirstAnalysis() throws Exception {
        Long matchId = upload();
        receive("analysis.request");
        await().atMost(WAIT).untilAsserted(() -> assertThat(pendingEvents()).isZero());
        jdbcTemplate.execute("truncate analysis_jobs");

        CyclicBarrier bothChecked = new CyclicBarrier(2);
        TransactionTemplate transaction = new TransactionTemplate(transactionManager);
        Runnable create = () -> transaction.executeWithoutResult(status -> {
            assertThat(jobRepository.existsByUploadId(matchId)).isFalse();
            waitFor(bothChecked);
            jobRepository.save(AnalysisJob.queue(matchId, "r1"));
        });
        CompletableFuture<Void> first = CompletableFuture.runAsync(create);
        CompletableFuture<Void> second = CompletableFuture.runAsync(create);

        assertThatThrownBy(() -> CompletableFuture.allOf(first, second).get(10, TimeUnit.SECONDS))
                .hasCauseInstanceOf(DataIntegrityViolationException.class);
        assertThat(jobCount(matchId)).isOne();
    }

    @Test
    @DisplayName("같은 작업을 동시에 고치면 늦게 커밋하는 쪽이 실패해, 진행률이 뒤로 가지 않는다.")
    void concurrentProgressDoesNotGoBackwards() throws Exception {
        upload();
        receive("analysis.request");
        CyclicBarrier bothRead = new CyclicBarrier(2);
        CountDownLatch higherCommitted = new CountDownLatch(1);
        TransactionTemplate transaction = new TransactionTemplate(transactionManager);

        CompletableFuture<Void> higher = CompletableFuture.runAsync(() -> {
            transaction.executeWithoutResult(status -> {
                AnalysisJob job = jobRepository.findById(1L).orElseThrow();
                waitFor(bothRead);
                job.applyProgress(Stage.DETECTING, 70, Instant.now());
            });
            higherCommitted.countDown();
        });
        CompletableFuture<Void> lower = CompletableFuture.runAsync(() -> transaction.executeWithoutResult(status -> {
            AnalysisJob job = jobRepository.findById(1L).orElseThrow();
            waitFor(bothRead);
            waitFor(higherCommitted);
            job.applyProgress(Stage.EXTRACTING_SIGNALS, 50, Instant.now());
        }));

        higher.get(10, TimeUnit.SECONDS);
        assertThatThrownBy(() -> lower.get(10, TimeUnit.SECONDS))
                .hasCauseInstanceOf(OptimisticLockingFailureException.class);
        assertThat(jdbcTemplate.queryForObject("select percent from analysis_jobs where id = 1", Integer.class)).isEqualTo(70);
    }

    private static void waitFor(CyclicBarrier barrier) {
        try {
            barrier.await(10, TimeUnit.SECONDS);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static void waitFor(CountDownLatch latch) {
        try {
            assertThat(latch.await(10, TimeUnit.SECONDS)).isTrue();
        } catch (InterruptedException e) {
            throw new IllegalStateException(e);
        }
    }

    @Test
    @DisplayName("워커의 진행 알림(타입 헤더 없는 JSON)을 반영하고 상태 조회에 보인다.")
    void appliesProgress() {
        Long matchId = upload();
        receive("analysis.request");

        sendProgress("""
                {"schemaVersion":1,"jobId":1,"stage":"EXTRACTING_SIGNALS","percent":40}""");

        await().atMost(WAIT).untilAsserted(() -> assertThat(get("/api/matches/" + matchId + "/status").body())
                .contains("\"status\":\"RUNNING\"", "\"stage\":\"EXTRACTING_SIGNALS\"", "\"percent\":40", "\"queueAhead\":null"));
    }

    @Test
    @DisplayName("계약에 맞지 않는 진행 알림은 DLQ로 가고 작업은 그대로다.")
    void deadLettersInvalidProgress() {
        upload();
        receive("analysis.request");

        for (String invalid : List.of(
                "{\"schemaVersion\":2,\"jobId\":1,\"stage\":\"DETECTING\",\"percent\":50}",
                "{\"schemaVersion\":1,\"jobId\":1,\"stage\":\"UNKNOWN\",\"percent\":50}",
                "{\"schemaVersion\":1,\"jobId\":1,\"stage\":\"DETECTING\",\"percent\":120}",
                "not json")) {
            sendProgress(invalid);
            assertThat(rabbitTemplate.receive("analysis.dlq", WAIT.toMillis())).as(invalid).isNotNull();
        }
        assertThat(jobStatus()).isEqualTo("QUEUED");
    }

    @Test
    @DisplayName("대기 중이면 앞에 있는 작업 수를 알려주고, 없는 경기는 404, 남의 경기는 403이다.")
    void statusQuery() {
        upload();
        receive("analysis.request");
        Long second = upload();
        receive("analysis.request");

        assertThat(get("/api/matches/" + second + "/status").body()).contains("\"status\":\"QUEUED\"", "\"queueAhead\":1");
        assertThat(get("/api/matches/999/status").status()).isEqualTo(404);

        doReturn(new CurrentUser(2L, CurrentUser.Role.USER)).when(currentUserProvider).current();
        assertThat(get("/api/matches/" + second + "/status").status()).isEqualTo(403);
    }

    private Long upload() {
        return uploadService.upload(new CurrentUser(1L, CurrentUser.Role.ADMIN),
                new DeclaredMatch(VideoKind.USER, null, "달빛강 공원", "울보", MatchMode.RANK,
                        List.of("투우사", "포워드", "작곡가", "장난감 상인"), "투우사"),
                new VideoFile("match.mp4", MP4.length, () -> new ByteArrayInputStream(MP4))).id();
    }

    private String receive(String queue) {
        Message message = rabbitTemplate.receive(queue, WAIT.toMillis());
        assertThat(message).as("message in " + queue).isNotNull();
        return new String(message.getBody(), StandardCharsets.UTF_8);
    }

    private void sendProgress(String json) {
        rabbitTemplate.send("", "analysis.progress", MessageBuilder.withBody(json.getBytes(StandardCharsets.UTF_8))
                .setContentType(MessageProperties.CONTENT_TYPE_JSON)
                .build());
    }

    private long jobCount(Long uploadId) {
        return jdbcTemplate.queryForObject("select count(*) from analysis_jobs where upload_id = ?", Long.class, uploadId);
    }

    private String jobStatus() {
        return jdbcTemplate.queryForObject("select status from analysis_jobs where id = 1", String.class);
    }

    private long pendingEvents() {
        return jdbcTemplate.queryForObject("select count(*) from event_publication", Long.class);
    }

    private Response get(String path) {
        return RestClient.create("http://localhost:" + port).get().uri(path)
                .exchange((request, response) -> new Response(response.getStatusCode().value(),
                        new String(response.getBody().readAllBytes(), StandardCharsets.UTF_8)));
    }

    record Response(int status, String body) {
    }
}
