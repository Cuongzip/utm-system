package com.utm.externalais.weather.application;

import com.utm.externalais.weather.api.viewmodel.openaip.OpenaipFeedVm;

import java.util.Optional;

public interface OpenaipService {

    OpenaipFeedVm getAirspaces(String country);

    Optional<byte[]> getTile(int z, int x, int y);
}
