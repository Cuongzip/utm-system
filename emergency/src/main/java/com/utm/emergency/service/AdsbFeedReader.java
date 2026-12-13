package com.utm.emergency.service;

import com.utm.contracts.common.DegradedData;
import com.utm.emergency.viewmodel.client.AdsbAircraftBriefVm;

import java.util.List;

public interface AdsbFeedReader {

    DegradedData<List<AdsbAircraftBriefVm>> getLiveAircraft();
}
