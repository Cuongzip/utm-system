package com.utm.backofficebff.controller;

import com.utm.backofficebff.infrastructure.BffAccessTokenResolver;
import com.utm.backofficebff.service.BffAuthenticatedUserExtractor;
import com.utm.backofficebff.service.BffCapabilityMatrix;
import com.utm.backofficebff.service.DashboardSnapshotService;
import com.utm.backofficebff.service.FlightReplayDossierService;
import com.utm.backofficebff.service.LiveAlertsFeedService;
import com.utm.backofficebff.viewmodel.AuthCapabilitiesVm;
import com.utm.backofficebff.viewmodel.AuthenticatedUser;
import com.utm.backofficebff.viewmodel.DashboardSnapshotVm;
import com.utm.backofficebff.viewmodel.FlightReplayDossierVm;
import com.utm.backofficebff.viewmodel.LiveAlertsFeedVm;
import com.utm.contracts.security.UtmRole;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.core.user.OAuth2User;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

@RestController
@Tag(
        name = "BFF Aggregation & Capabilities",
        description = "Reactive WebFlux aggregation endpoints and single-source RBAC capability resolution")
public class BffAggregationController {

    private final BffAccessTokenResolver tokenResolver;
    private final LiveAlertsFeedService liveAlertsFeedService;
    private final FlightReplayDossierService flightReplayDossierService;
    private final DashboardSnapshotService dashboardSnapshotService;
    private final BffAuthenticatedUserExtractor userExtractor;
    private final BffCapabilityMatrix capabilityMatrix;

    public BffAggregationController(
            BffAccessTokenResolver tokenResolver,
            LiveAlertsFeedService liveAlertsFeedService,
            FlightReplayDossierService flightReplayDossierService,
            DashboardSnapshotService dashboardSnapshotService,
            BffAuthenticatedUserExtractor userExtractor,
            BffCapabilityMatrix capabilityMatrix) {
        this.tokenResolver = tokenResolver;
        this.liveAlertsFeedService = liveAlertsFeedService;
        this.flightReplayDossierService = flightReplayDossierService;
        this.dashboardSnapshotService = dashboardSnapshotService;
        this.userExtractor = userExtractor;
        this.capabilityMatrix = capabilityMatrix;
    }

    @GetMapping(
            value = {"/api/v1/bff/alerts/live-feed", "/api/api/v1/bff/alerts/live-feed"},
            produces = MediaType.APPLICATION_JSON_VALUE)
    @Operation(
            summary = "Get aggregated live alerts feed",
            description = "Concurrently fetches active alerts, active/pending emergency incidents, and resolves only referenced flight/drone/hub business codes.")
    @ApiResponses(value = {
            @ApiResponse(
                    responseCode = "200",
                    description = "Live alerts feed assembled successfully",
                    content = @Content(
                            mediaType = MediaType.APPLICATION_JSON_VALUE,
                            schema = @Schema(implementation = LiveAlertsFeedVm.class))),
            @ApiResponse(responseCode = "401", description = "Unauthorized - valid BFF session required", content = @Content)
    })
    public Mono<LiveAlertsFeedVm> getLiveAlertsFeed(ServerWebExchange exchange) {
        String acceptLanguage = exchange.getRequest().getHeaders().getFirst(HttpHeaders.ACCEPT_LANGUAGE);
        return tokenResolver.resolveBearerToken(exchange)
                .flatMap(token -> liveAlertsFeedService.getLiveFeed(token, acceptLanguage));
    }

    @GetMapping(
            value = {"/api/v1/bff/flights/{id}/replay-dossier", "/api/api/v1/bff/flights/{id}/replay-dossier"},
            produces = MediaType.APPLICATION_JSON_VALUE)
    @Operation(
            summary = "Get aggregated flight replay dossier",
            description = "Aggregates flight detail, conformance, telemetry history, C2 commands, active airspace zones, conflicts, emergency incidents, and referenced drone/hub metadata.")
    @ApiResponses(value = {
            @ApiResponse(
                    responseCode = "200",
                    description = "Flight replay dossier assembled successfully",
                    content = @Content(
                            mediaType = MediaType.APPLICATION_JSON_VALUE,
                            schema = @Schema(implementation = FlightReplayDossierVm.class))),
            @ApiResponse(responseCode = "401", description = "Unauthorized - valid BFF session required", content = @Content),
            @ApiResponse(responseCode = "403", description = "Forbidden - caller lacks access to flight", content = @Content),
            @ApiResponse(responseCode = "404", description = "Flight not found", content = @Content)
    })
    public Mono<FlightReplayDossierVm> getFlightReplayDossier(
            @Parameter(description = "Flight UUID", required = true) @PathVariable String id,
            ServerWebExchange exchange) {
        String acceptLanguage = exchange.getRequest().getHeaders().getFirst(HttpHeaders.ACCEPT_LANGUAGE);
        return tokenResolver.resolveBearerToken(exchange)
                .flatMap(token -> flightReplayDossierService.getReplayDossier(id, token, acceptLanguage));
    }

    @GetMapping(
            value = {"/api/v1/bff/dashboard/snapshot", "/api/api/v1/bff/dashboard/snapshot"},
            produces = MediaType.APPLICATION_JSON_VALUE)
    @Operation(
            summary = "Get aggregated dashboard snapshot",
            description = "Concurrently aggregates hubs, drones, airspace zones, flights, active conflicts/emergencies/alerts, and aviation weather advisories.")
    @ApiResponses(value = {
            @ApiResponse(
                    responseCode = "200",
                    description = "Dashboard snapshot assembled successfully",
                    content = @Content(
                            mediaType = MediaType.APPLICATION_JSON_VALUE,
                            schema = @Schema(implementation = DashboardSnapshotVm.class))),
            @ApiResponse(responseCode = "401", description = "Unauthorized - valid BFF session required", content = @Content)
    })
    public Mono<DashboardSnapshotVm> getDashboardSnapshot(ServerWebExchange exchange) {
        String acceptLanguage = exchange.getRequest().getHeaders().getFirst(HttpHeaders.ACCEPT_LANGUAGE);
        return tokenResolver.resolveBearerToken(exchange)
                .flatMap(token -> dashboardSnapshotService.getSnapshot(token, acceptLanguage));
    }

    @GetMapping(
            value = {"/api/v1/bff/auth/capabilities", "/api/api/v1/bff/auth/capabilities"},
            produces = MediaType.APPLICATION_JSON_VALUE)
    @Operation(
            summary = "Get authenticated user RBAC capabilities",
            description = "Returns the authenticated operator identity, canonical 4-role UTM role list, and authoritative capability map backed by UtmRole.")
    @ApiResponses(value = {
            @ApiResponse(
                    responseCode = "200",
                    description = "Capabilities resolved successfully",
                    content = @Content(
                            mediaType = MediaType.APPLICATION_JSON_VALUE,
                            schema = @Schema(implementation = AuthCapabilitiesVm.class))),
            @ApiResponse(responseCode = "401", description = "Unauthorized - valid BFF session required", content = @Content)
    })
    public Mono<AuthCapabilitiesVm> getAuthCapabilities(@AuthenticationPrincipal OAuth2User principal) {
        if (principal == null) {
            return Mono.error(new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Authentication required"));
        }
        Set<UtmRole> canonicalRoles = userExtractor.extractCanonicalRoles(principal);
        List<String> roleNames = userExtractor.toCanonicalRoleNames(canonicalRoles);
        AuthenticatedUser rawUser = userExtractor.extractUser(principal);
        AuthenticatedUser canonicalUser = new AuthenticatedUser(
                rawUser.username(),
                rawUser.email(),
                rawUser.fullName(),
                roleNames,
                rawUser.orgId());
        return Mono.just(new AuthCapabilitiesVm(
                canonicalUser,
                roleNames,
                capabilityMatrix.evaluate(canonicalRoles),
                Instant.now()));
    }
}
