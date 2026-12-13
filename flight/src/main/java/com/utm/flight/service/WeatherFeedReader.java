package com.utm.flight.service;

import com.utm.contracts.ais.WeatherGoNoGoSnapshot;
import com.utm.contracts.common.DegradedData;

public interface WeatherFeedReader {

    DegradedData<WeatherGoNoGoSnapshot> getWeatherGoNoGo(String hubId);
}
