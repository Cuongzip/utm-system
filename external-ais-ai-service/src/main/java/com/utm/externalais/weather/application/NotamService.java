package com.utm.externalais.weather.application;

import com.utm.externalais.weather.api.viewmodel.notam.NotamFeedVm;

public interface NotamService {

    NotamFeedVm getNotams(String icaos);

    NotamFeedVm getNotams(
            String icaos,
            Boolean uasTfrOnly,
            String notamClass,
            Integer minAltFt,
            Integer maxAltFt);
}
