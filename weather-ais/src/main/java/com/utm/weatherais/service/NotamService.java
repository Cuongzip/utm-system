package com.utm.weatherais.service;

import com.utm.weatherais.viewmodel.notam.NotamFeedVm;

public interface NotamService {
    NotamFeedVm getNotams(String icaos);

    default NotamFeedVm getNotams(
            String icaos,
            Boolean uasTfrOnly,
            String notamClass,
            Integer minAltFt,
            Integer maxAltFt) {
        return getNotams(icaos);
    }
}
