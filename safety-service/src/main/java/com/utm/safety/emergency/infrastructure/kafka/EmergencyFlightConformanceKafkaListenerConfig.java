package com.utm.safety.emergency.infrastructure.kafka;

import com.utm.commonlibrary.kafka.cdc.config.BaseKafkaListenerConfig;
import com.utm.contracts.event.FlightConformanceBreachedEvent;
import org.springframework.boot.kafka.autoconfigure.KafkaProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.annotation.EnableKafka;
import org.springframework.kafka.config.ConcurrentKafkaListenerContainerFactory;

@EnableKafka
@Configuration
public class EmergencyFlightConformanceKafkaListenerConfig
        extends BaseKafkaListenerConfig<String, FlightConformanceBreachedEvent> {

    public static final String FLIGHT_CONFORMANCE_LISTENER_CONTAINER_FACTORY =
            "emergencyFlightConformanceListenerContainerFactory";

    public EmergencyFlightConformanceKafkaListenerConfig(KafkaProperties kafkaProperties) {
        super(String.class, FlightConformanceBreachedEvent.class, kafkaProperties);
    }

    @Bean(name = FLIGHT_CONFORMANCE_LISTENER_CONTAINER_FACTORY)
    @Override
    public ConcurrentKafkaListenerContainerFactory<String, FlightConformanceBreachedEvent> listenerContainerFactory() {
        return super.kafkaListenerContainerFactory();
    }
}
