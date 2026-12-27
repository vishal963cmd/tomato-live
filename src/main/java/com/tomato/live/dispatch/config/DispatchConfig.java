package com.tomato.live.dispatch.config;

import org.springframework.amqp.core.*;
import org.springframework.amqp.rabbit.config.SimpleRabbitListenerContainerFactory;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.context.annotation.*;

@Configuration
public class DispatchConfig {
    @Bean
    DirectExchange dispatchExchange() {
        return new DirectExchange("tomato.dispatch.exchange", true, false);
    }

    @Bean
    DirectExchange dispatchDeadExchange() {
        return new DirectExchange("tomato.dispatch.dlx", true, false);
    }

    @Bean
    Queue dispatchQueue() {
        return QueueBuilder.durable("tomato.dispatch")
                .deadLetterExchange("tomato.dispatch.dlx")
                .deadLetterRoutingKey("dispatch.dead")
                .build();
    }

    @Bean
    Queue retryQueue() {
        return QueueBuilder.durable("tomato.dispatch.retry")
                .ttl(5000)
                .deadLetterExchange("tomato.dispatch.exchange")
                .deadLetterRoutingKey("dispatch")
                .build();
    }

    @Bean
    Queue deadQueue() {
        return QueueBuilder.durable("tomato.dispatch.dead").build();
    }

    @Bean
    Binding dispatchBinding() {
        return BindingBuilder.bind(dispatchQueue()).to(dispatchExchange()).with("dispatch");
    }

    @Bean
    Binding deadBinding() {
        return BindingBuilder.bind(deadQueue()).to(dispatchDeadExchange()).with("dispatch.dead");
    }

    @Bean
    SimpleRabbitListenerContainerFactory dispatchListenerFactory(
            ConnectionFactory cf,
            @org.springframework.beans.factory.annotation.Value(
                            "${app.dispatch.consumer-threads:2}")
                    int consumers,
            @org.springframework.beans.factory.annotation.Value(
                            "${app.dispatch.consumer-max-threads:4}")
                    int maxConsumers) {
        if (consumers < 1 || maxConsumers < consumers)
            throw new IllegalArgumentException("Invalid dispatch consumer limits");
        var f = new SimpleRabbitListenerContainerFactory();
        f.setConnectionFactory(cf);
        f.setAcknowledgeMode(AcknowledgeMode.MANUAL);
        f.setDefaultRequeueRejected(false);
        f.setConcurrentConsumers(consumers);
        f.setMaxConcurrentConsumers(maxConsumers);
        f.setPrefetchCount(10);
        return f;
    }
}
