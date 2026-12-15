package com.utm.registry.airspace.infrastructure.redis;

import com.utm.registry.airspace.api.viewmodel.client.OpenaipFeedClientVm.OpenaipAirspaceItemVm;
import com.utm.contracts.common.DegradedData;

import java.util.List;

public interface OpenaipFeedReader {

    DegradedData<List<OpenaipAirspaceItemVm>> getOpenaipAirspaces();
}
