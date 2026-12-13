package com.utm.connectivity.kafka;

import static com.utm.connectivity.kafka.ConnectivityKafkaConfig.COMMAND_FACTORY;
import static com.utm.connectivity.kafka.ConnectivityKafkaConfig.EMERGENCY_FACTORY;
import static com.utm.connectivity.kafka.ConnectivityKafkaConfig.FLIGHT_FACTORY;

import com.utm.commonlibrary.kafka.cdc.BaseCdcConsumer;
import com.utm.commonlibrary.kafka.cdc.RetrySupportDql;
import com.utm.commonlibrary.kafka.event.DroneCommandEvent;
import com.utm.commonlibrary.kafka.event.EmergencyStateEvent;
import com.utm.connectivity.protocol.ProtocolGatewayService;
import com.utm.connectivity.service.AdaptiveRateService;
import com.utm.connectivity.service.CommandRouterService;
import com.utm.contracts.event.FlightLifecycleContractEvent;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.annotation.DltHandler;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.KafkaHeaders;
import org.springframework.messaging.MessageHeaders;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.messaging.handler.annotation.Headers;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.stereotype.Service;

@Configuration
public class ConnectivityKafkaConsumer {

    @Service
    public static class FlightEventsConsumer extends BaseCdcConsumer<String, FlightLifecycleContractEvent> {

        private final AdaptiveRateService adaptiveRateService;
        private final ProtocolGatewayService protocolGatewayService;
        private final ConnectivityFlightProjectionHandler flightProjectionHandler;

        public FlightEventsConsumer(AdaptiveRateService adaptiveRateService) {
            this(adaptiveRateService, null, null);
        }

        @Autowired
        public FlightEventsConsumer(
                AdaptiveRateService adaptiveRateService,
                @Autowired(required = false) ProtocolGatewayService protocolGatewayService,
                @Autowired(required = false) ConnectivityFlightProjectionHandler flightProjectionHandler) {
            this.adaptiveRateService = adaptiveRateService;
            this.protocolGatewayService = protocolGatewayService;
            this.flightProjectionHandler = flightProjectionHandler;
        }

        @KafkaListener(
                id = "connectivity-flight-events",
                groupId = "${spring.kafka.consumer.group-id:connectivity-service}",
                topics = "${utm.kafka.topic.flight-events:utm.flight.events}",
                containerFactory = FLIGHT_FACTORY
        )
        @RetrySupportDql(listenerContainerFactory = FLIGHT_FACTORY)
        public void onFlightEvent(
                @Header(value = KafkaHeaders.RECEIVED_KEY, required = false) String key,
                @Payload(required = false) FlightLifecycleContractEvent event,
                @Headers MessageHeaders headers) {
            processMessage(key, event, headers, (k, e) -> {
                if (e == null || e.droneId() == null) {
                    return;
                }
                if (flightProjectionHandler != null) {
                    flightProjectionHandler.handle(e);
                }
                if (protocolGatewayService != null) {
                    protocolGatewayService.onFlightLifecycleEvent(e);
                }
                if (FlightLifecycleContractEvent.FLIGHT_STARTED.equals(e.eventType())) {
                    adaptiveRateService.onFlightStarted(e.droneId(), e.flightId(), "Flight started: " + e.flightNumber());
                } else if (FlightLifecycleContractEvent.FLIGHT_EMERGENCY_LANDING.equals(e.eventType())
                        || FlightLifecycleContractEvent.FLIGHT_DIVERTED.equals(e.eventType())) {
                    adaptiveRateService.onFlightContingency(e.droneId(), e.flightId(), e.eventType(),
                            "Flight contingency: " + e.eventType());
                } else if (FlightLifecycleContractEvent.FLIGHT_COMPLETED.equals(e.eventType())
                        || FlightLifecycleContractEvent.FLIGHT_CANCELLED.equals(e.eventType())) {
                    adaptiveRateService.onFlightEnded(e.droneId(), e.flightId(), e.eventType(),
                            "Flight ended: " + e.eventType());
                }
            });
        }

        @DltHandler
        public void onFlightEventDlt(
                @Payload(required = false) FlightLifecycleContractEvent event,
                @Header(value = KafkaHeaders.RECEIVED_TOPIC, required = false) String topic) {
            LOGGER.warn("Consumed and discarded flight DLT event from {}: {}", topic, event);
        }
    }

    @Service
    @RequiredArgsConstructor
    public static class EmergencyEventsConsumer extends BaseCdcConsumer<String, EmergencyStateEvent> {

        private final AdaptiveRateService adaptiveRateService;

        @KafkaListener(
                id = "connectivity-emergency-events",
                groupId = "${spring.kafka.consumer.group-id:connectivity-service}",
                topics = "${utm.kafka.topic.emergency-events:utm.emergency.events}",
                containerFactory = EMERGENCY_FACTORY
        )
        @RetrySupportDql(listenerContainerFactory = EMERGENCY_FACTORY)
        public void onEmergencyEvent(
                @Header(value = KafkaHeaders.RECEIVED_KEY, required = false) String key,
                @Payload(required = false) EmergencyStateEvent event,
                @Headers MessageHeaders headers) {
            processMessage(key, event, headers, (k, e) -> {
                if (e == null || e.droneId() == null) {
                    return;
                }
                String incidentLeaseKey = resolveIncidentLeaseKey(e);
                if (EmergencyStateEvent.INCIDENT_CREATED.equals(e.eventType())) {
                    adaptiveRateService.onEmergencyCreated(e.droneId(), incidentLeaseKey,
                            "Emergency incident " + e.incidentNumber() + ": " + e.emergencyType());
                } else if (EmergencyStateEvent.INCIDENT_RESOLVED.equals(e.eventType())) {
                    adaptiveRateService.onEmergencyResolved(e.droneId(), incidentLeaseKey,
                            "Emergency incident resolved: " + e.incidentNumber());
                }
            });
        }

        private static String resolveIncidentLeaseKey(EmergencyStateEvent event) {
            if (event.incidentId() != null && !event.incidentId().isBlank()) {
                return event.incidentId().trim();
            }
            if (event.incidentNumber() != null && !event.incidentNumber().isBlank()) {
                return event.incidentNumber().trim();
            }
            return event.emergencyType() != null && !event.emergencyType().isBlank()
                    ? event.emergencyType().trim()
                    : "default";
        }

        @DltHandler
        public void onEmergencyEventDlt(
                @Payload(required = false) EmergencyStateEvent event,
                @Header(value = KafkaHeaders.RECEIVED_TOPIC, required = false) String topic) {
            LOGGER.warn("Consumed and discarded emergency DLT event from {}: {}", topic, event);
        }
    }

    @Service
    @RequiredArgsConstructor
    public static class DroneCommandsConsumer extends BaseCdcConsumer<String, DroneCommandEvent> {

        private final CommandRouterService commandRouterService;

        @KafkaListener(
                id = "connectivity-command-router",
                groupId = "${spring.kafka.consumer.group-id:connectivity-service}",
                topics = "${utm.kafka.topic.drone-commands:utm.drone.commands}",
                containerFactory = COMMAND_FACTORY
        )
        @RetrySupportDql(listenerContainerFactory = COMMAND_FACTORY)
        public void onCommandEvent(
                @Header(value = KafkaHeaders.RECEIVED_KEY, required = false) String key,
                @Payload(required = false) DroneCommandEvent event,
                @Headers MessageHeaders headers) {
            processMessage(key, event, headers, (k, e) -> commandRouterService.routeCommand(e));
        }

        @DltHandler
        public void onCommandEventDlt(
                @Payload(required = false) DroneCommandEvent event,
                @Header(value = KafkaHeaders.RECEIVED_TOPIC, required = false) String topic) {
            LOGGER.warn("Consumed and discarded command DLT event from {}: {}", topic, event);
        }
    }
}
