package com.utm.drone.kafka;

import com.utm.commonlibrary.kafka.cdc.config.BaseKafkaListenerConfig;
import com.utm.contracts.event.DeviceLinkContractEvent;
import org.springframework.boot.kafka.autoconfigure.KafkaProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.annotation.EnableKafka;
import org.springframework.kafka.config.ConcurrentKafkaListenerContainerFactory;

@EnableKafka
@Configuration
public class DeviceLinkKafkaListenerConfig extends BaseKafkaListenerConfig<String, DeviceLinkContractEvent> {

    public static final String DEVICE_LINK_LISTENER_CONTAINER_FACTORY = "droneDeviceLinkListenerContainerFactory";

    public DeviceLinkKafkaListenerConfig(KafkaProperties kafkaProperties) {
        super(String.class, DeviceLinkContractEvent.class, kafkaProperties);
    }

    @Bean(name = DEVICE_LINK_LISTENER_CONTAINER_FACTORY)
    @Override
    public ConcurrentKafkaListenerContainerFactory<String, DeviceLinkContractEvent> listenerContainerFactory() {
        return super.kafkaListenerContainerFactory();
    }
}
