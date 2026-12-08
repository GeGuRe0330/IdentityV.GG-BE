package gg.identityv;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.containers.RabbitMQContainer;

/**
 * 통합 테스트용 PostgreSQL·RabbitMQ. 컨테이너를 빈으로 두면 Spring이 수명을 관리해서
 * 앱이 먼저 종료된 뒤 컨테이너가 꺼진다. 통합 테스트에서 {@code @Import(TestInfrastructure.class)}로 쓴다.
 */
@TestConfiguration(proxyBeanMethods = false)
public class TestInfrastructure {

    @Bean
    @ServiceConnection
    PostgreSQLContainer<?> postgres() {
        return new PostgreSQLContainer<>("postgres:17-alpine");
    }

    @Bean
    @ServiceConnection
    RabbitMQContainer rabbitMq() {
        return new RabbitMQContainer("rabbitmq:4-management-alpine");
    }
}
