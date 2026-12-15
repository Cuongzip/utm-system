package com.utm.emergency.application.port;

import com.utm.contracts.common.DegradedData;
import com.utm.emergency.api.viewmodel.client.AdsbAircraftBriefVm;

import java.util.List;

public interface AdsbFeedReader {

    DegradedData<List<AdsbAircraftBriefVm>> getLiveAircraft();
}
