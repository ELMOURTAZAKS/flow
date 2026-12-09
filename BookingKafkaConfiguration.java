package com.ticketflow.booking_service.kafka;

import com.ticketflow.booking_service.repositorys.BookingInboxRepository;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.kafka.autoconfigure.ConcurrentKafkaListenerContainerFactoryConfigurer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.kafka.annotation.EnableKafka;
import org.springframework.kafka.config.ConcurrentKafkaListenerContainerFactory;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.*;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.util.backoff.FixedBackOff;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(KafkaSettings.class)
@ConditionalOnExpression("${booking.kafka.publisher.enabled:false} or ${booking.kafka.payments.enabled:false}")
@EnableKafka
@EnableScheduling
public class BookingKafkaConfiguration {
    @Bean
    InitializingBean draftContractGate(KafkaSettings settings, Environment environment,
            KafkaTemplate<String, byte[]> kafka, ConsumerFactory<Object, Object> consumers) {
        return () -> {
            if (!settings.draftContracts() || !environment.acceptsProfiles(Profiles.of("mock"))) {
                throw new IllegalStateException("Kafka contracts are unapproved; only explicitly labelled mock fixtures may enable Kafka");
            }
            var producer = kafka.getProducerFactory().getConfigurationProperties();
            String acks = String.valueOf(producer.get("acks"));
            long delivery = Long.parseLong(String.valueOf(producer.get("delivery.timeout.ms")));
            long blocking = Long.parseLong(String.valueOf(producer.get("max.block.ms")));
            long database = environment.getProperty("booking.creation.transaction-timeout-seconds", Long.class, 5L);
            if (!("all".equals(acks) || "-1".equals(acks))
                    || !Boolean.parseBoolean(String.valueOf(producer.get("enable.idempotence")))
                    || Boolean.parseBoolean(String.valueOf(consumers.getConfigurationProperties().get("enable.auto.commit")))
                    || !"read_committed".equals(String.valueOf(consumers.getConfigurationProperties().get("isolation.level")))
                    || delivery > settings.sendTimeout().toMillis()
                    || settings.leaseDuration().toMillis() <= blocking + settings.sendTimeout().toMillis() + database * 1000) {
                throw new IllegalArgumentException("Kafka acknowledgement, idempotence or timeout configuration violates delivery guarantees");
            }
        };
    }

    @Bean
    ThreadPoolTaskScheduler taskScheduler() { return scheduler("booking-recovery-"); }

    @Bean
    ThreadPoolTaskScheduler outboxScheduler() { return scheduler("booking-outbox-"); }

    private static ThreadPoolTaskScheduler scheduler(String prefix) {
        var scheduler = new ThreadPoolTaskScheduler();
        scheduler.setPoolSize(1);
        scheduler.setThreadNamePrefix(prefix);
        return scheduler;
    }

    @Bean
    @ConditionalOnProperty(name = "booking.kafka.payments.enabled", havingValue = "true")
    ConcurrentKafkaListenerContainerFactory<Object, Object> paymentListenerFactory(
            ConcurrentKafkaListenerContainerFactoryConfigurer configurer, ConsumerFactory<Object, Object> consumers,
            KafkaTemplate<String, byte[]> kafka, BookingInboxRepository inbox, MeterRegistry metrics, KafkaSettings settings) {
        var recoverer = new DeadLetterPublishingRecoverer(kafka, (record, error) ->
                new org.apache.kafka.common.TopicPartition(record.topic() + ".DLT", record.partition()));
        recoverer.setFailIfSendResultIsError(true);
        recoverer.setTimeoutBuffer(1000);
        recoverer.setWaitForSendResultTimeout(settings.sendTimeout());
        var errors = new DefaultErrorHandler(recoverer, new FixedBackOff(1000L, 2L));
        errors.addNotRetryableExceptions(InvalidPaymentEvent.class);
        errors.setAckAfterHandle(true);
        var factory = new ConcurrentKafkaListenerContainerFactory<Object, Object>();
        configurer.configure(factory, consumers);
        factory.setConcurrency(1);
        factory.getContainerProperties().setAckMode(ContainerProperties.AckMode.RECORD);
        factory.setCommonErrorHandler(errors);
        Gauge.builder("booking.payments.reconciliation.pending", inbox,
                repository -> repository.countByOutcome("RECONCILIATION_REQUIRED")).register(metrics);
        return factory;
    }
}
