package com.utm.registry.org.application;

import com.utm.registry.org.api.viewmodel.OrganizationListVm;
import com.utm.registry.org.api.viewmodel.OrganizationPostVm;
import com.utm.registry.org.api.viewmodel.OrganizationPutVm;
import com.utm.registry.org.api.viewmodel.OrganizationVm;
import com.utm.registry.org.domain.model.OrganizationStatus;
import com.utm.registry.org.domain.model.OrganizationType;

public interface OrganizationService {

    OrganizationListVm getOrganizations(
            String search,
            OrganizationType type,
            OrganizationStatus status,
            int limit,
            int offset
    );

    OrganizationVm getOrganizationById(String id);

    OrganizationVm createOrganization(OrganizationPostVm organizationPostVm);

    OrganizationVm updateOrganization(String id, OrganizationPutVm organizationPutVm);

    void deleteOrganization(String id);
}
