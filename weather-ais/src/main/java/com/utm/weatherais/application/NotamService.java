package com.utm.weatherais.application;

import com.utm.weatherais.api.viewmodel.notam.NotamFeedVm;

public interface NotamService {

    NotamFeedVm getNotams(String icaos);

    NotamFeedVm getNotams(
            String icaos,
            Boolean uasTfrOnly,
            String notamClass,
            Integer minAltFt,
            Integer maxAltFt);
}
