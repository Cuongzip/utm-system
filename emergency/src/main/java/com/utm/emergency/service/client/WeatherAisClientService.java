package com.utm.emergency.service.client;

import com.utm.emergency.viewmodel.client.AdsbAircraftBriefVm;

import java.util.List;

public interface WeatherAisClientService {

    List<AdsbAircraftBriefVm> getLiveAircraft();
}
