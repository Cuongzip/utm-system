package com.utm.externalais.weather.api.controller;

import com.utm.externalais.weather.api.viewmodel.adsb.AdsbFeedVm;
import com.utm.externalais.weather.application.AirspaceFeedUseCase;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/adsb")
@RequiredArgsConstructor
@Tag(name = "ADS-B", description = "Live manned-aircraft surveillance feed")
public class AdsbController {

    private final AirspaceFeedUseCase airspaceFeedUseCase;

    @GetMapping("/aircraft")
    @PreAuthorize("hasAnyRole('admin', 'atc', 'hub_operator', 'pilot')")
    @Operation(summary = "Get live manned-aircraft ADS-B positions")
    public ResponseEntity<AdsbFeedVm> getAircraft() {
        return ResponseEntity.ok(airspaceFeedUseCase.getAdsbAircraft());
    }
}
