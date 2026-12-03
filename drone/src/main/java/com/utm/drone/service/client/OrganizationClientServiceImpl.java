package com.utm.drone.service.client;

import com.utm.drone.config.ServiceUrlConfig;
import com.utm.drone.viewmodel.client.OrganizationBriefVm;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import java.util.Optional;

@Service
@RequiredArgsConstructor
@Slf4j
public class OrganizationClientServiceImpl implements OrganizationClientService {

    private final RestClient restClient;
    private final ServiceUrlConfig serviceUrlConfig;

    @Override
    public Optional<OrganizationBriefVm> getOrganizationById(String organizationId) {
        if (organizationId == null || organizationId.isBlank()) {
            return Optional.empty();
        }

        String orgUrl = serviceUrlConfig.getOrganizationUrl();
        try {
            OrganizationBriefVm org = restClient.get()
                    .uri(orgUrl + "/api/v1/organizations/{id}", organizationId.trim())
                    .retrieve()
                    .body(OrganizationBriefVm.class);
            return Optional.ofNullable(org);
        } catch (Exception e) {
            log.warn("Failed to fetch organization ID {} at url {}: {}", organizationId, orgUrl, e.getMessage());
            return Optional.empty();
        }
    }
}
