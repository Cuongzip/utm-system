package com.utm.safety.alert.infrastructure.kafka;

import com.utm.commonlibrary.kafka.cdc.config.BaseKafkaListenerConfig;
import com.utm.safety.alert.api.viewmodel.alert.AlertPostVm;
import org.springframework.boot.kafka.autoconfigure.KafkaProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.annotation.EnableKafka;
import org.springframework.kafka.config.ConcurrentKafkaListenerContainerFactory;

@EnableKafka
@Configuration
public class AlertEventsKafkaListenerConfig extends BaseKafkaListenerConfig<String, AlertPostVm> {

    public static final String ALERT_EVENTS_LISTENER_CONTAINER_FACTORY = "alertEventsListenerContainerFactory";

    public AlertEventsKafkaListenerConfig(KafkaProperties kafkaProperties) {
        super(String.class, AlertPostVm.class, kafkaProperties);
    }

    @Bean(name = ALERT_EVENTS_LISTENER_CONTAINER_FACTORY)
    @Override
    public ConcurrentKafkaListenerContainerFactory<String, AlertPostVm> listenerContainerFactory() {
        return super.kafkaListenerContainerFactory();
    }
}
