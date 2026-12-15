package com.utm.registry.hub.infrastructure.kafka;

import com.utm.commonlibrary.kafka.cdc.config.BaseKafkaListenerConfig;
import com.utm.contracts.event.FlightLifecycleContractEvent;
import org.springframework.boot.kafka.autoconfigure.KafkaProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.annotation.EnableKafka;
import org.springframework.kafka.config.ConcurrentKafkaListenerContainerFactory;

@EnableKafka
@Configuration
public class HubFlightKafkaListenerConfig extends BaseKafkaListenerConfig<String, FlightLifecycleContractEvent> {

    public static final String HUB_FLIGHT_LISTENER_CONTAINER_FACTORY = "hubFlightLifecycleListenerContainerFactory";

    public HubFlightKafkaListenerConfig(KafkaProperties kafkaProperties) {
        super(String.class, FlightLifecycleContractEvent.class, kafkaProperties);
    }

    @Bean(name = HUB_FLIGHT_LISTENER_CONTAINER_FACTORY)
    @Override
    public ConcurrentKafkaListenerContainerFactory<String, FlightLifecycleContractEvent> listenerContainerFactory() {
        return super.kafkaListenerContainerFactory();
    }
}
