package com.utm.registry.hub.application;

import com.utm.registry.hub.api.viewmodel.HubListVm;
import com.utm.registry.hub.api.viewmodel.HubOperationalStatusVm;
import com.utm.registry.hub.api.viewmodel.HubPostVm;
import com.utm.registry.hub.api.viewmodel.HubPutVm;
import com.utm.registry.hub.api.viewmodel.HubVm;
import com.utm.registry.hub.domain.model.HubStatus;

import java.util.List;

public interface HubService {

    HubListVm getHubs(String search, HubStatus status, int limit, int offset);

    HubVm getHubById(String id);

    default HubListVm getHubsByIds(List<String> ids) {
        return HubListVm.of(List.of(), 0);
    }

    HubOperationalStatusVm getHubOperationalStatus(String id);

    HubVm createHub(HubPostVm hubPostVm);

    HubVm updateHub(String id, HubPutVm hubPutVm);

    void deactivateHub(String id);
}
