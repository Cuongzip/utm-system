package com.utm.weatherais.application;

import com.utm.weatherais.api.viewmodel.openaip.OpenaipFeedVm;

import java.util.Optional;

public interface OpenaipService {

    OpenaipFeedVm getAirspaces(String country);

    Optional<byte[]> getTile(int z, int x, int y);
}
