package com.utm.externalais.weather.application;

import com.utm.externalais.weather.api.viewmodel.adsb.AdsbFeedVm;
import com.utm.externalais.weather.api.viewmodel.dagr.DagrConfigVm;
import com.utm.externalais.weather.api.viewmodel.dagr.DagrConfigVm.DagrCheckPointsResponseVm;
import com.utm.externalais.weather.api.viewmodel.dagr.DagrConfigVm.DagrPointVm;
import com.utm.externalais.weather.api.viewmodel.notam.NotamFeedVm;
import com.utm.externalais.weather.api.viewmodel.openaip.OpenaipFeedVm;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;
import java.util.Optional;

@Service
public class AirspaceFeedUseCase {

    private final AdsbService adsbService;
    private final NotamService notamService;
    private final OpenaipService openaipService;
    private final DagrService dagrService;

    public AirspaceFeedUseCase(
            AdsbService adsbService,
            NotamService notamService,
            OpenaipService openaipService,
            DagrService dagrService) {
        this.adsbService = adsbService;
        this.notamService = notamService;
        this.openaipService = openaipService;
        this.dagrService = dagrService;
    }

    public AdsbFeedVm getAdsbAircraft() {
        return adsbService.getAircraft();
    }

    public NotamFeedVm getNotams(
            String icaos,
            Boolean uasTfrOnly,
            String notamClass,
            Integer minAltFt,
            Integer maxAltFt) {
        return notamService.getNotams(icaos, uasTfrOnly, notamClass, minAltFt, maxAltFt);
    }

    public OpenaipFeedVm getOpenaipAirspaces(String country) {
        return openaipService.getAirspaces(country);
    }

    public Optional<byte[]> getOpenaipTile(int z, int x, int y) {
        return openaipService.getTile(z, x, y);
    }

    public DagrConfigVm getDagrConfig() {
        return dagrService.getConfig();
    }

    public Map<String, Object> getDagrFeatureInfo(Map<String, String> queryParams) {
        return dagrService.getFeatureInfo(queryParams);
    }

    public DagrCheckPointsResponseVm checkDagrPoints(List<DagrPointVm> points) {
        return dagrService.checkPoints(points);
    }
}
