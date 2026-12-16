package com.utm.telemetrygw.telemetry.infrastructure.messaging;

import com.utm.telemetrygw.telemetry.application.port.PreEncodedJson;
import org.apache.kafka.common.header.Headers;
import org.springframework.kafka.support.serializer.JacksonJsonSerializer;

public final class PreEncodedJsonKafkaSerializer extends JacksonJsonSerializer<Object> {

    @Override
    public byte[] serialize(String topic, Headers headers, Object data) {
        if (data instanceof PreEncodedJson preEncoded) {
            return preEncoded.utf8Bytes();
        }
        return super.serialize(topic, headers, data);
    }

    @Override
    public byte[] serialize(String topic, Object data) {
        if (data instanceof PreEncodedJson preEncoded) {
            return preEncoded.utf8Bytes();
        }
        return super.serialize(topic, data);
    }
}
