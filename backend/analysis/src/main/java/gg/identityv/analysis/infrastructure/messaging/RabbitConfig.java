package gg.identityv.analysis.infrastructure.messaging;

import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.support.converter.JacksonJsonMessageConverter;
import org.springframework.amqp.support.converter.MessageConverter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
class RabbitConfig {

    @Bean
    Queue analysisRequestQueue() {
        return withDeadLetter(Queues.REQUEST);
    }

    @Bean
    Queue analysisProgressQueue() {
        return withDeadLetter(Queues.PROGRESS);
    }

    @Bean
    Queue analysisResultQueue() {
        return withDeadLetter(Queues.RESULT);
    }

    @Bean
    Queue analysisDeadLetterQueue() {
        return QueueBuilder.durable(Queues.DEAD_LETTER).build();
    }

    @Bean
    DirectExchange analysisDeadLetterExchange() {
        return new DirectExchange(Queues.DEAD_LETTER_EXCHANGE);
    }

    @Bean
    Binding analysisDeadLetterBinding(Queue analysisDeadLetterQueue, DirectExchange analysisDeadLetterExchange) {
        return BindingBuilder.bind(analysisDeadLetterQueue).to(analysisDeadLetterExchange).with(Queues.DEAD_LETTER);
    }

    @Bean
    MessageConverter jsonMessageConverter() {
        return new JacksonJsonMessageConverter();
    }

    private static Queue withDeadLetter(String name) {
        return QueueBuilder.durable(name)
                .deadLetterExchange(Queues.DEAD_LETTER_EXCHANGE)
                .deadLetterRoutingKey(Queues.DEAD_LETTER)
                .build();
    }
}
