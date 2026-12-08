package gg.identityv;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("dev")
@Import(TestInfrastructure.class)
class ApplicationContextTest {

    @Autowired
    JdbcTemplate jdbcTemplate;

    @Autowired
    ConnectionFactory rabbitConnectionFactory;

    @Test
    @DisplayName("Flyway가 만든 event_publication이 있고 serialized_event는 길이 제한이 없는 TEXT다.")
    void eventPublicationSchema() {
        String type = jdbcTemplate.queryForObject("""
                select data_type from information_schema.columns
                where table_name = 'event_publication' and column_name = 'serialized_event'
                """, String.class);

        assertThat(type).isEqualTo("text");
    }

    @Test
    @DisplayName("RabbitMQ에 연결된다.")
    void connectsToRabbitMq() {
        try (var connection = rabbitConnectionFactory.createConnection()) {
            assertThat(connection.isOpen()).isTrue();
        }
    }
}
