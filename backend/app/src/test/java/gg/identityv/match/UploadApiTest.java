package gg.identityv.match;

import gg.identityv.TestInfrastructure;
import gg.identityv.common.security.CurrentUser;
import gg.identityv.common.security.CurrentUserProvider;
import gg.identityv.match.domain.Upload;
import gg.identityv.match.domain.UploadRepository;
import gg.identityv.match.event.UploadCreated;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.ApplicationListener;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doReturn;

/** 실제 서버를 띄워 확인한다. 파트 수 제한·용량 초과는 MockMvc로는 걸리지 않는다. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "spring.servlet.multipart.max-file-size=1MB",
        "spring.servlet.multipart.max-request-size=2MB"
})
@ActiveProfiles("dev")
@Import({TestInfrastructure.class, UploadApiTest.EventCapture.class})
class UploadApiTest {

    private static final Path STORAGE = createStorage();

    @DynamicPropertySource
    static void storage(DynamicPropertyRegistry registry) {
        registry.add("identityv.storage.root", STORAGE::toString);
    }

    @LocalServerPort
    int port;

    @Autowired
    UploadRepository uploadRepository;

    @Autowired
    EventCapture events;

    @MockitoSpyBean
    CurrentUserProvider currentUserProvider;

    @Autowired
    JdbcTemplate jdbcTemplate;

    @Test
    @DisplayName("업로드하면 201과 식별자를 돌려주고, 파일과 지정값이 저장되며 UploadCreated가 발행된다.")
    void uploads() throws IOException {
        Response response = post(form("RANKER", "PEAK_7", "투우사", video(1_000)));

        assertThat(response.status()).isEqualTo(201);
        assertThat(response.body()).contains("\"success\":true", "\"matchId\":");

        Upload upload = uploadRepository.findById(matchId(response)).orElseThrow();
        assertThat(upload.getSurvivors()).containsExactly("투우사", "포워드", "작곡가", "장난감 상인");
        assertThat(upload.getMapName()).isEqualTo("달빛강 공원");
        assertThat(upload.getUploaderId()).isEqualTo(1L);
        assertThat(Files.size(STORAGE.resolve(upload.getVideoKey()))).isEqualTo(1_000);
        assertThat(events.received).contains(new UploadCreated(upload.getId()));
    }

    @Test
    @DisplayName("생성·수정 시각이 자동 기록되고, 수정하면 createdAt은 그대로다.")
    void audits() throws InterruptedException {
        Instant before = Instant.now().minusSeconds(5);
        Long id = matchId(post(form("USER", null, "투우사", video(100))));
        Upload created = uploadRepository.findById(id).orElseThrow();

        assertThat(created.getCreatedAt()).isBetween(before, Instant.now().plusSeconds(5));
        assertThat(created.getUpdatedAt()).isEqualTo(created.getCreatedAt());

        Thread.sleep(20);
        created.removeOriginal();
        uploadRepository.save(created);
        Upload updated = uploadRepository.findById(id).orElseThrow();

        assertThat(updated.getVideoKey()).isNull();
        // DB는 마이크로초까지 저장한다.
        assertThat(updated.getCreatedAt().truncatedTo(ChronoUnit.MILLIS))
                .isEqualTo(created.getCreatedAt().truncatedTo(ChronoUnit.MILLIS));
        assertThat(updated.getUpdatedAt()).isAfter(updated.getCreatedAt());
    }

    @Test
    @DisplayName("지정값이 잘못되면 400과 안내 문구를 돌려주고 파일을 남기지 않는다.")
    void rejectsInvalidDeclaration() throws IOException {
        long before = storedCount();

        Response response = post(form("USER", null, "선지자", video(100)));

        assertThat(response.status()).isEqualTo(400);
        assertThat(response.body()).contains("\"success\":false", "내 생존자는 생존자 4명 중에서 골라 주세요.");
        assertThat(storedCount()).isEqualTo(before);
    }

    @Test
    @DisplayName("일반 사용자가 상위 티어 영상을 올리면 403이고 파일을 남기지 않는다.")
    void forbidsRankerUploadByUser() throws IOException {
        doReturn(new CurrentUser(2L, CurrentUser.Role.USER)).when(currentUserProvider).current();
        long before = storedCount();

        Response response = post(form("RANKER", "TIER_7", "투우사", video(100)));

        assertThat(response.status()).isEqualTo(403);
        assertThat(response.body()).contains("관리자만 올릴 수 있는 영상 종류예요.");
        assertThat(storedCount()).isEqualTo(before);
    }

    @Test
    @DisplayName("DB도 티어와 영상 종류가 어긋난 행을 거부한다.")
    void databaseChecksSourceTier() {
        assertThatThrownBy(() -> jdbcTemplate.update("""
                insert into uploads (uploader_id, kind, source_tier, map_name, hunter, mode, survivors, my_survivor,
                                     perspective, created_at, updated_at)
                values (1, 'USER', 'TIER_7', 'm', 'h', 'RANK', '[]', 's', 'SURVIVOR', now(), now())
                """)).isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("uploads_source_tier_check");
    }

    @Test
    @DisplayName("없는 enum 값은 400이다.")
    void rejectsUnknownEnum() {
        assertThat(post(form("PRO", null, "투우사", video(100))).status()).isEqualTo(400);
    }

    @Test
    @DisplayName("영상 파일이 없으면 400이다.")
    void rejectsMissingFile() {
        assertThat(post(form("USER", null, "투우사", null)).status()).isEqualTo(400);
    }

    @Test
    @DisplayName("허용 용량을 넘으면 413이고 파일을 남기지 않는다.")
    void rejectsTooLargeFile() throws IOException {
        long before = storedCount();

        Response response = post(form("USER", null, "투우사", video(1_500_000)));

        assertThat(response.status()).isEqualTo(413);
        assertThat(response.body()).contains("올릴 수 있는 파일 크기를 넘었어요.");
        assertThat(storedCount()).isEqualTo(before);
    }

    private static MultiValueMap<String, Object> form(String kind, String tier, String mine, ByteArrayResource video) {
        MultiValueMap<String, Object> form = new LinkedMultiValueMap<>();
        form.add("kind", text(kind));
        if (tier != null) {
            form.add("sourceTier", text(tier));
        }
        form.add("mapName", text("달빛강 공원"));
        form.add("hunter", text("울보"));
        form.add("mode", text("RANK"));
        List.of("투우사", "포워드", "작곡가", "장난감 상인").forEach(name -> form.add("survivors", text(name)));
        form.add("mySurvivor", text(mine));
        if (video != null) {
            form.add("video", part(video, MediaType.parseMediaType("video/mp4")));
        }
        return form;
    }

    private static HttpEntity<String> text(String value) {
        return part(value, MediaType.parseMediaType("text/plain;charset=UTF-8"));
    }

    private static <T> HttpEntity<T> part(T body, MediaType type) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(type);
        return new HttpEntity<>(body, headers);
    }

    private static ByteArrayResource video(int size) {
        byte[] bytes = new byte[size];
        System.arraycopy(new byte[]{0, 0, 0, 24, 'f', 't', 'y', 'p'}, 0, bytes, 0, 8);
        return new ByteArrayResource(bytes) {
            @Override
            public String getFilename() {
                return "match.MP4";
            }
        };
    }

    private Response post(MultiValueMap<String, Object> form) {
        return RestClient.create("http://localhost:" + port).post()
                .uri("/api/matches")
                .contentType(MediaType.MULTIPART_FORM_DATA)
                .body(form)
                .exchange((request, response) -> new Response(response.getStatusCode().value(),
                        new String(response.getBody().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8)));
    }

    private static Long matchId(Response response) {
        String body = response.body();
        int start = body.indexOf("\"matchId\":") + "\"matchId\":".length();
        return Long.parseLong(body.substring(start, body.indexOf(',', start)));
    }

    private static long storedCount() throws IOException {
        try (Stream<Path> files = Files.walk(STORAGE)) {
            return files.filter(Files::isRegularFile).count();
        }
    }

    private static Path createStorage() {
        try {
            return Files.createTempDirectory("identityv-upload-test");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    record Response(int status, String body) {
    }

    static class EventCapture {

        final List<UploadCreated> received = new CopyOnWriteArrayList<>();

        @Bean
        ApplicationListener<org.springframework.context.PayloadApplicationEvent<UploadCreated>> captureUploadCreated() {
            return event -> received.add(event.getPayload());
        }
    }
}
