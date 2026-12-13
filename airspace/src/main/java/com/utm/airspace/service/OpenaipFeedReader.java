package com.utm.airspace.service;

import com.utm.airspace.viewmodel.client.OpenaipFeedClientVm.OpenaipAirspaceItemVm;
import com.utm.contracts.common.DegradedData;

import java.util.List;

public interface OpenaipFeedReader {

    DegradedData<List<OpenaipAirspaceItemVm>> getOpenaipAirspaces();
}
