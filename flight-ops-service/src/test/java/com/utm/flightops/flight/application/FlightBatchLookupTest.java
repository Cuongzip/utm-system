package com.utm.flightops.flight.application;

import com.utm.flightops.flight.api.controller.FlightController;
import com.utm.flightops.flight.api.viewmodel.flight.FlightBatchLookupVm;
import com.utm.flightops.flight.api.viewmodel.flight.FlightListVm;
import com.utm.flightops.flight.api.viewmodel.flight.FlightVm;
import com.utm.flightops.flight.infrastructure.mapper.FlightMapper;
import com.utm.flightops.flight.infrastructure.persistence.entity.Flight;
import com.utm.flightops.flight.infrastructure.persistence.repository.FlightRepository;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.access.prepost.PreAuthorize;

import java.lang.reflect.Method;
import java.util.List;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyIterable;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("Unit Tests: Flight Batch Lookup Contract & Ordering")
class FlightBatchLookupTest {

    @Mock
    private FlightRepository flightRepository;
    @Mock
    private FlightMapper flightMapper;

    @Test
    @DisplayName("getFlightsByIds deduplicates, trims, preserves requested order, omits missing IDs, and skips DB on empty input")
    void getFlightsByIds_deduplicatesAndPreservesOrder() {
        FlightQueryUseCase useCase = new FlightQueryUseCase(flightRepository, flightMapper);
        assertThat(useCase.getFlightsByIds(null).items()).isEmpty();
        assertThat(useCase.getFlightsByIds(List.of()).items()).isEmpty();
        verifyNoInteractions(flightRepository, flightMapper);

        Flight f1 = Flight.builder().id("f-1").flightNumber("FL-1").build();
        Flight f2 = Flight.builder().id("f-2").flightNumber("FL-2").build();
        FlightVm vm1 = mock(FlightVm.class);
        FlightVm vm2 = mock(FlightVm.class);
        when(flightRepository.findAllById(anyIterable())).thenReturn(List.of(f2, f1));
        when(flightMapper.toVmList(List.of(f1, f2))).thenReturn(List.of(vm1, vm2));

        FlightListVm res = useCase.getFlightsByIds(List.of(" f-1 ", "missing", "f-2", "f-1"));
        assertThat(res.items()).containsExactly(vm1, vm2);
        assertThat(res.total()).isEqualTo(2);
        verify(flightRepository).findAllById(anyIterable());
    }

    @Test
    @DisplayName("FlightBatchLookupVm rejects null, blank IDs, and >200 items; controller matches getFlightById @PreAuthorize")
    void batchLookupValidationAndRbacParity() throws Exception {
        try (var factory = Validation.buildDefaultValidatorFactory()) {
            Validator validator = factory.getValidator();
            assertThat(validator.validate(new FlightBatchLookupVm(null))).isNotEmpty();
            assertThat(validator.validate(new FlightBatchLookupVm(List.of(" ")))).isNotEmpty();
            List<String> overLimit = IntStream.range(0, 201).mapToObj(i -> "f-" + i).toList();
            assertThat(validator.validate(new FlightBatchLookupVm(overLimit))).isNotEmpty();
            assertThat(validator.validate(new FlightBatchLookupVm(List.of("f-1", "f-2")))).isEmpty();
        }
        Method single = FlightController.class.getMethod("getFlightById", String.class);
        Method batch = FlightController.class.getMethod("getFlightsByIds", FlightBatchLookupVm.class);
        assertThat(batch.getAnnotation(PreAuthorize.class).value())
                .isEqualTo(single.getAnnotation(PreAuthorize.class).value());
    }
}
