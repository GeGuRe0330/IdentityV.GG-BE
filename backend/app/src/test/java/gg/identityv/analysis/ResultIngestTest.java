package gg.identityv.analysis;

import gg.identityv.TestInfrastructure;
import gg.identityv.analysis.application.AnalysisJobService;
import gg.identityv.analysis.application.ResultIngestService;
import gg.identityv.analysis.application.WorkerResult;
import gg.identityv.analysis.domain.Stage;
import gg.identityv.common.security.CurrentUser;
import gg.identityv.common.storage.StorageService;
import gg.identityv.match.application.UploadService;
import gg.identityv.match.application.dto.VideoFile;
import gg.identityv.match.domain.DeclaredMatch;
import gg.identityv.match.domain.MatchMode;
import gg.identityv.match.domain.MatchRepository;
import gg.identityv.match.domain.VideoKind;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.amqp.core.AmqpAdmin;
import org.springframework.amqp.core.MessageBuilder;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.amqp.rabbit.listener.RabbitListenerEndpointRegistry;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.dao.TransientDataAccessResourceException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.modulith.events.IncompleteEventPublications;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.util.FileSystemUtils;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.web.client.RestClient;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doCallRealMethod;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/** 워커가 보낸 것과 같은 결과 파일·메시지를 넣고 DB와 원본 파일의 상태를 확인한다. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"identityv.analysis.ingest-retries=2", "identityv.analysis.ingest-retry-delay=100ms"})
@ActiveProfiles("dev")
@Import(TestInfrastructure.class)
class ResultIngestTest {

    private static final byte[] MP4 = {0, 0, 0, 24, 'f', 't', 'y', 'p', 'm', 'p', '4', '2'};
    private static final Duration WAIT = Duration.ofSeconds(10);
    private static final String MOMENT = """
            {"momentId":"m-1","type":"PALLET","tMs":67000,"actor":"ME","choice":"DROPPED",
             "clip":{"startMs":65500,"endMs":68500,"key":"analysis/1/clips/m-1.mp4"},
             "situation":{"myHealth":1,"hunterDistance":{"level":"NEAR"}},"detail":{},
             "source":{"detector":"common.pallet","detectorVersion":1},"needsVlm":true,"cropKeys":["analysis/1/crops/a.jpg"]}""";

    @TempDir
    static Path storageRoot;

    @DynamicPropertySource
    static void storageRoot(DynamicPropertyRegistry registry) {
        registry.add("identityv.storage.root", storageRoot::toString);
    }

    @LocalServerPort int port;
    @Autowired RabbitListenerEndpointRegistry listeners;
    @Autowired AnalysisJobService analysisJobService;
    @Autowired ResultIngestService resultIngestService;
    @Autowired UploadService uploadService;
    @Autowired RabbitTemplate rabbitTemplate;
    @Autowired AmqpAdmin amqpAdmin;
    @Autowired List<Queue> queues;
    @Autowired JdbcTemplate jdbc;
    @Autowired IncompleteEventPublications publications;
    @MockitoSpyBean MatchRepository matchRepository;
    @MockitoSpyBean StorageService storage;

    private String videoKey;

    @BeforeEach
    void uploadOne() throws IOException {
        queues.forEach(queue -> {
            amqpAdmin.declareQueue(queue);
            amqpAdmin.purgeQueue(queue.getName(), false);
        });
        jdbc.execute("truncate moments, state_snapshots, matches, analysis_jobs, uploads, event_publication restart identity");
        FileSystemUtils.deleteRecursively(storageRoot.resolve("analysis"));
        listeners.start();
        uploadService.upload(new CurrentUser(1L, CurrentUser.Role.ADMIN),
                new DeclaredMatch(VideoKind.USER, null, "달빛강 공원", "울보", MatchMode.RANK,
                        List.of("투우사", "포워드", "작곡가", "장난감 상인"), "투우사"),
                new VideoFile("match.mp4", MP4.length, () -> new ByteArrayInputStream(MP4)));
        assertThat(rabbitTemplate.receive("analysis.request", WAIT.toMillis())).isNotNull();
        await().atMost(WAIT).untilAsserted(() -> assertThat(count("event_publication")).isZero());
        videoKey = jdbc.queryForObject("select video_key from uploads", String.class);
        writeResultFiles("");
    }

    /** 큐가 비어도 처리 중일 수 있어, 리스너를 멈춰(처리 중인 메시지를 마친다) 다음 테스트의 초기화와 겹치지 않게 한다. */
    @AfterEach
    void stopListeners() {
        awaitQueueDrained();
        listeners.stop();
        await().atMost(WAIT).untilAsserted(() -> assertThat(count("event_publication")).isZero());
    }

    private void awaitQueueDrained() {
        await().atMost(WAIT).untilAsserted(() ->
                assertThat(amqpAdmin.getQueueInfo("analysis.result").getMessageCount()).isZero());
    }

    @Test
    @DisplayName("DONE 결과를 저장하고 작업을 끝낸 뒤 원본을 지운다.")
    void storesDoneResult() throws IOException {
        writeResultFiles(MOMENT);

        send(done());

        awaitStatus("DONE");
        assertThat(jdbc.queryForMap("select * from matches")).containsEntry("upload_id", 1L)
                .containsEntry("duration_ms", 276000L).containsEntry("game_start_ms", 3000L)
                .containsEntry("ciphers_total", 5).containsEntry("result", null);
        assertThat(jdbc.queryForList("select t_ms from state_snapshots order by t_ms", Long.class))
                .containsExactly(87000L, 109000L);
        assertThat(jdbc.queryForObject("select situation -> 'hunterDistance' ->> 'level' from moments", String.class))
                .isEqualTo("NEAR");
        assertThat(jdbc.queryForObject("select detector from moments", String.class)).isEqualTo("common.pallet");
        await().atMost(WAIT).untilAsserted(() -> {
            assertThat(jdbc.queryForMap("select * from uploads")).containsEntry("video_key", null)
                    .containsEntry("proxy_key", "analysis/1/proxy.mp4").containsEntry("screen_profile", "phone-19x9");
            assertThat(storage.exists(videoKey)).isFalse();
            assertThat(count("event_publication")).isZero();
        });
        assertThat(statusBody()).contains("\"status\":\"DONE\"", "\"percent\":100", "\"mismatches\":null");
    }

    @Test
    @DisplayName("같은 결과가 다시 와도 행이 늘지 않고, 늦게 온 실패 결과가 완료를 덮지 않는다.")
    void ignoresDuplicates() throws IOException {
        writeResultFiles(MOMENT);
        send(done());
        awaitStatus("DONE");

        send(done());
        send("""
                {"schemaVersion":1,"jobId":1,"status":"FAILED","error":{"stage":"VERIFYING","message":"x"}}""");
        awaitQueueDrained();
        listeners.stop();

        assertThat(jobStatus()).isEqualTo("DONE");
        assertThat(count("state_snapshots")).isEqualTo(2);
        assertThat(count("moments")).isOne();
    }

    @Test
    @DisplayName("같은 업로드를 다시 적재하면 기존 데이터를 바꿔 넣는다.")
    void replacesOnReingest() throws IOException {
        writeResultFiles(MOMENT);
        send(done());
        awaitStatus("DONE");
        jdbc.update("update analysis_jobs set status = 'RUNNING'");

        send(done());

        awaitStatus("DONE");
        assertThat(count("state_snapshots")).isEqualTo(2);
        assertThat(count("moments")).isOne();
    }

    @Test
    @DisplayName("검증 실패는 이유를 남기고 원본을 지운다.")
    void verifyFailed() {
        send("""
                {"schemaVersion":1,"jobId":1,"status":"VERIFY_FAILED",
                 "verification":{"passed":false,"mismatches":[{"field":"screenRatio","detected":"640x480"}]}}""");

        awaitStatus("VERIFY_FAILED");
        assertThat(statusBody()).contains("\"field\":\"screenRatio\"", "\"detected\":\"640x480\"");
        await().atMost(WAIT).untilAsserted(() -> assertThat(storage.exists(videoKey)).isFalse());
        assertThat(count("matches")).isZero();
    }

    @Test
    @DisplayName("처리 오류는 단계를 남기고 원본을 남긴다. 내부 오류 메시지는 응답에 없다.")
    void failed() {
        send("""
                {"schemaVersion":1,"jobId":1,"status":"FAILED","error":{"stage":"DOWNSCALING","message":"RuntimeError"}}""");

        awaitStatus("FAILED");
        assertThat(statusBody()).contains("\"failedStage\":\"DOWNSCALING\"").doesNotContain("RuntimeError");
        assertThat(storage.exists(videoKey)).isTrue();
        assertThat(count("event_publication")).isZero();
    }

    @Test
    @DisplayName("고칠 수 없는 결과는 작업을 실패로 하고 DLQ로 보낸다. 원본은 남는다.")
    void brokenResults() throws IOException {
        List<Runnable> breakages = List.of(
                () -> send(done().replace("analysis/1/match.json", "analysis/1/missing.json")),
                () -> send(done().replace("analysis/1/match.json", "analysis/2/match.json")),
                () -> send(done().replace("\"schemaVersion\":1", "\"schemaVersion\":2")),
                () -> {
                    save("analysis/1/snapshots.json", "{not json");
                    send(done());
                },
                () -> {
                    save("analysis/1/snapshots.json", "{\"schemaVersion\":1,\"items\":[{\"trigger\":\"CIPHER_DONE\"}]}");
                    send(done());
                },
                () -> { // 같은 momentId 두 개: DB 제약 위반
                    save("analysis/1/snapshots.json", "{\"schemaVersion\":1,\"items\":[]}");
                    save("analysis/1/moments.json", "{\"schemaVersion\":1,\"items\":[" + MOMENT + "," + MOMENT + "]}");
                    send(done());
                });

        for (Runnable breakage : breakages) {
            jdbc.update("update analysis_jobs set status = 'RUNNING', error_stage = null");
            breakage.run();
            assertThat(rabbitTemplate.receive("analysis.dlq", WAIT.toMillis())).isNotNull();
            assertThat(jobStatus()).isEqualTo("FAILED");
            assertThat(count("matches")).isZero();
        }
        assertThat(storage.exists(videoKey)).isTrue();
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {
            "축소본 없음", "빈 축소본", "다른 작업의 축소본", "폴더를 벗어난 축소본", "다른 작업의 클립", "다른 작업의 크롭",
            "검증에 실패했다는 DONE", "검증 결과 없는 DONE", "검증에 통과했다는 VERIFY_FAILED", "검증 결과 없는 VERIFY_FAILED",
            "어긋난 항목이 null", "음수 영상 길이", "영상 길이 불일치", "영상 밖의 시각", "음수 경기 시작", "해독기 8대",
            "탈출 10명", "진행률 150", "감지기 버전 0", "끝이 시작보다 이른 클립"})
    @DisplayName("원본을 지워도 된다고 확신할 수 없는 결과는 실패로 하고 원본을 남긴다.")
    void keepsOriginalForDoubtfulResults(String name) throws IOException {
        String message = done();
        String verifyFailed = """
                {"schemaVersion":1,"jobId":1,"status":"VERIFY_FAILED"}""";
        String verification = """
                {"schemaVersion":1,"jobId":1,"status":"VERIFY_FAILED","verification":%s}""";
        switch (name) {
            case "축소본 없음" -> storage.delete("analysis/1/proxy.mp4");
            case "빈 축소본" -> save("analysis/1/proxy.mp4", "");
            case "다른 작업의 축소본" -> {
                save("analysis/2/proxy.mp4", "other");
                message = message.replace("analysis/1/proxy.mp4", "analysis/2/proxy.mp4");
            }
            case "폴더를 벗어난 축소본" -> message = message.replace("analysis/1/proxy.mp4", "analysis/1/../../" + videoKey);
            case "다른 작업의 클립" -> writeResultFiles(MOMENT.replace("analysis/1/clips", "analysis/2/clips"));
            case "다른 작업의 크롭" -> writeResultFiles(MOMENT.replace("analysis/1/crops", "analysis/2/crops"));
            case "검증에 실패했다는 DONE" -> message = message.replace("\"passed\":true", "\"passed\":false");
            case "검증 결과 없는 DONE" -> message = message.replace("\"passed\":true,", "");
            case "검증에 통과했다는 VERIFY_FAILED" -> message = verification.formatted("{\"passed\":true,\"mismatches\":[]}");
            case "검증 결과 없는 VERIFY_FAILED" -> message = verifyFailed;
            case "어긋난 항목이 null" -> message = verification.formatted("{\"passed\":false,\"mismatches\":[null]}");
            case "음수 영상 길이" -> message = message.replace("\"durationMs\":276000", "\"durationMs\":-1");
            case "영상 길이 불일치" -> message = message.replace("\"durationMs\":276000", "\"durationMs\":999000");
            case "영상 밖의 시각" -> writeResultFiles(MOMENT.replace("\"tMs\":67000", "\"tMs\":900000"));
            case "음수 경기 시작" -> rewrite("analysis/1/match.json", "\"gameStartMs\":3000", "\"gameStartMs\":-500");
            case "해독기 8대" -> rewrite("analysis/1/snapshots.json", "\"ciphersDone\":1", "\"ciphersDone\":8");
            case "탈출 10명" -> rewrite("analysis/1/match.json", "\"escapedCount\":null", "\"escapedCount\":10");
            case "진행률 150" -> rewrite("analysis/1/snapshots.json", "\"ciphersDone\":1",
                    "\"ciphersDone\":1,\"cipherProgressPct\":150");
            case "감지기 버전 0" -> writeResultFiles(MOMENT.replace("\"detectorVersion\":1", "\"detectorVersion\":0"));
            case "끝이 시작보다 이른 클립" -> writeResultFiles(MOMENT.replace("\"endMs\":68500", "\"endMs\":100"));
            default -> throw new IllegalArgumentException(name);
        }

        send(message);

        await().atMost(Duration.ofSeconds(4)).untilAsserted(() -> assertThat(jobStatus()).isEqualTo("FAILED"));
        assertThat(rabbitTemplate.receive("analysis.dlq", WAIT.toMillis())).isNotNull();
        assertThat(count("matches")).isZero();
        assertThat(count("event_publication")).isZero();
        assertThat(storage.exists(videoKey)).isTrue();
    }

    @Test
    @DisplayName("저장 중에 진행 알림이 작업을 먼저 고치면, 충돌한 저장을 다시 해서 완료한다.")
    void progressWinsTheRaceThenResultRetries() {
        AtomicBoolean first = new AtomicBoolean(true);
        doAnswer(invocation -> {
            invocation.callRealMethod();
            if (first.getAndSet(false)) {
                CompletableFuture.runAsync(() -> analysisJobService.applyProgress(1L, Stage.DETECTING, 84)).join();
            }
            return null;
        }).when(matchRepository).replace(any(), any(), any());

        send(done());

        awaitStatus("DONE");
        verify(matchRepository, times(2)).replace(any(), any(), any());
        assertThat(count("matches")).isOne();
        assertThat(count("state_snapshots")).isEqualTo(2);
    }

    @Test
    @DisplayName("같은 결과를 동시에 처리해도 한 번만 저장되고 어느 쪽도 실패하지 않는다.")
    void concurrentSameResult() throws Exception {
        CyclicBarrier bothReady = new CyclicBarrier(2);
        AtomicInteger calls = new AtomicInteger();
        doAnswer(invocation -> {
            if (calls.incrementAndGet() <= 2) {
                bothReady.await(10, TimeUnit.SECONDS);
            }
            return invocation.callRealMethod();
        }).when(matchRepository).replace(any(), any(), any());
        WorkerResult result = new WorkerResult.Done(1L, "phone-19x9", "analysis/1/proxy.mp4", 276000,
                "analysis/1/match.json", "analysis/1/snapshots.json", "analysis/1/moments.json");

        CompletableFuture<Void> one = CompletableFuture.runAsync(() -> resultIngestService.ingest(result));
        CompletableFuture<Void> two = CompletableFuture.runAsync(() -> resultIngestService.ingest(result));
        CompletableFuture.allOf(one, two).get(30, TimeUnit.SECONDS);

        assertThat(jobStatus()).isEqualTo("DONE");
        assertThat(count("matches")).isOne();
        assertThat(count("state_snapshots")).isEqualTo(2);
    }

    @Test
    @DisplayName("원본을 지운 직후 실패해도, 다시 처리해 원본 키를 비운다.")
    void recoversWhenFailingRightAfterRemoval() throws IOException {
        doAnswer(invocation -> {
            invocation.callRealMethod();
            throw new IllegalStateException("삭제 직후 실패");
        }).when(storage).delete(anyString());

        send(done());

        awaitStatus("DONE");
        await().pollDelay(Duration.ofSeconds(1)).atMost(WAIT)
                .untilAsserted(() -> assertThat(storage.exists(videoKey)).isFalse());
        assertThat(jdbc.queryForObject("select video_key from uploads", String.class)).isEqualTo(videoKey);

        doCallRealMethod().when(storage).delete(anyString());
        publications.resubmitIncompletePublicationsOlderThan(Duration.ZERO);

        await().atMost(WAIT).untilAsserted(() ->
                assertThat(jdbc.queryForObject("select video_key from uploads", String.class)).isNull());
    }

    private void rewrite(String key, String from, String to) throws IOException {
        try (var in = storage.open(key)) {
            String content = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            assertThat(content).contains(from);
            save(key, content.replace(from, to));
        }
    }

    @Test
    @DisplayName("저장이 한 번 실패하면 다시 시도해 성공한다.")
    void retriesTransientFailure() {
        doThrow(new TransientDataAccessResourceException("잠깐 끊김")).doCallRealMethod()
                .when(matchRepository).replace(any(), any(), any());

        send(done());

        awaitStatus("DONE");
        assertThat(count("matches")).isOne();
    }

    @Test
    @DisplayName("저장 도중 계속 실패하면 아무것도 남지 않고 원본이 남으며, DLQ의 결과를 다시 넣으면 적재된다.")
    void rollsBackAndDeadLetters() {
        doAnswer(invocation -> {
            invocation.callRealMethod();
            throw new TransientDataAccessResourceException("저장 직후 실패");
        }).when(matchRepository).replace(any(), any(), any());

        send(done());

        var dead = rabbitTemplate.receive("analysis.dlq", WAIT.toMillis());
        assertThat(dead).isNotNull();
        assertThat(count("matches")).isZero();
        assertThat(count("state_snapshots")).isZero();
        assertThat(count("event_publication")).isZero();
        assertThat(jobStatus()).isEqualTo("QUEUED");
        assertThat(storage.exists(videoKey)).isTrue();

        doCallRealMethod().when(matchRepository).replace(any(), any(), any());
        send(new String(dead.getBody(), StandardCharsets.UTF_8));
        awaitStatus("DONE");
    }

    @Test
    @DisplayName("원본 삭제에 실패해도 적재는 유지되고, 다시 처리할 때 지워진다.")
    void retriesOriginalRemoval() throws IOException {
        doThrow(new IOException("삭제 실패")).when(storage).delete(anyString());

        send(done());

        awaitStatus("DONE");
        await().pollDelay(Duration.ofSeconds(1)).atMost(WAIT)
                .untilAsserted(() -> assertThat(count("event_publication")).isOne());
        assertThat(storage.exists(videoKey)).isTrue();
        assertThat(jdbc.queryForObject("select video_key from uploads", String.class)).isEqualTo(videoKey);

        doCallRealMethod().when(storage).delete(anyString());
        publications.resubmitIncompletePublicationsOlderThan(Duration.ZERO);

        await().atMost(WAIT).untilAsserted(() -> {
            assertThat(storage.exists(videoKey)).isFalse();
            assertThat(count("event_publication")).isZero();
        });
    }

    private void writeResultFiles(String moments) throws IOException {
        save("analysis/1/match.json", """
                {"schemaVersion":1,"durationMs":276000,"gameStartMs":3000,"ciphersTotal":5,
                 "result":null,"escapedCount":null,"firstChase":null}""");
        save("analysis/1/snapshots.json", """
                {"schemaVersion":1,"items":[
                 {"tMs":87000,"trigger":"CIPHER_DONE","ciphersDone":1,"cipherPartials":null,"survivors":null,"activeEvent":null},
                 {"tMs":109000,"trigger":"CIPHER_DONE","ciphersDone":2,"survivors":[{"slot":1,"state":"DOWN"}]}]}""");
        save("analysis/1/moments.json", "{\"schemaVersion\":1,\"items\":[" + moments + "]}");
        save("analysis/1/proxy.mp4", "proxy");
    }

    private void save(String key, String content) {
        try {
            storage.save(key, new ByteArrayInputStream(content.getBytes(StandardCharsets.UTF_8)));
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String done() {
        return """
                {"schemaVersion":1,"jobId":1,"status":"DONE","verification":{"passed":true,"mismatches":[]},\
                "screenProfile":"phone-19x9","proxyVideoKey":"analysis/1/proxy.mp4","durationMs":276000,\
                "keys":{"signals":"analysis/1/signals.json","match":"analysis/1/match.json",\
                "moments":"analysis/1/moments.json","snapshots":"analysis/1/snapshots.json"},"error":null}""";
    }

    private void send(String json) {
        rabbitTemplate.send("", "analysis.result", MessageBuilder.withBody(json.getBytes(StandardCharsets.UTF_8))
                .setContentType(MessageProperties.CONTENT_TYPE_JSON)
                .build());
    }

    private void awaitStatus(String status) {
        await().atMost(WAIT).untilAsserted(() -> assertThat(jobStatus()).isEqualTo(status));
    }

    private String jobStatus() {
        return jdbc.queryForObject("select status from analysis_jobs where id = 1", String.class);
    }

    private long count(String table) {
        return jdbc.queryForObject("select count(*) from " + table, Long.class);
    }

    private String statusBody() {
        return RestClient.create("http://localhost:" + port).get().uri("/api/matches/1/status")
                .retrieve().body(String.class);
    }
}
