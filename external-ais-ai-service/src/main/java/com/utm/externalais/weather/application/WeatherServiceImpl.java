package com.utm.externalais.weather.application;

import com.utm.externalais.weather.api.viewmodel.weather.CurrentWeatherVm;
import com.utm.externalais.weather.api.viewmodel.weather.MetarReportVm;
import com.utm.externalais.weather.api.viewmodel.weather.SigmetReportVm;
import com.utm.externalais.weather.api.viewmodel.weather.TafReportVm;
import com.utm.externalais.weather.api.viewmodel.weather.WeatherAlertVm;
import com.utm.externalais.weather.api.viewmodel.weather.WeatherForecastVm;
import com.utm.externalais.weather.api.viewmodel.weather.WeatherGoNoGoVm;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
public class WeatherServiceImpl implements WeatherService {

    private final WeatherAssessmentUseCase weatherAssessmentUseCase;

    public WeatherServiceImpl(WeatherAssessmentUseCase weatherAssessmentUseCase) {
        this.weatherAssessmentUseCase = weatherAssessmentUseCase;
    }

    @Override
    public List<MetarReportVm> getMetar(String ids) {
        return weatherAssessmentUseCase.getMetar(ids);
    }

    @Override
    public List<TafReportVm> getTaf(String ids) {
        return weatherAssessmentUseCase.getTaf(ids);
    }

    @Override
    public List<SigmetReportVm> getSigmet(String fir) {
        return weatherAssessmentUseCase.getSigmet(fir);
    }

    @Override
    public CurrentWeatherVm getCurrentWeather(String hubId) {
        return weatherAssessmentUseCase.getCurrentWeather(hubId);
    }

    @Override
    public WeatherForecastVm getForecast(String hubId) {
        return weatherAssessmentUseCase.getForecast(hubId);
    }

    @Override
    public List<WeatherAlertVm> getAlerts(String hubId) {
        return weatherAssessmentUseCase.getAlerts(hubId);
    }

    @Override
    public WeatherGoNoGoVm getGoNoGo(String hubId) {
        return weatherAssessmentUseCase.evaluateGoNoGo(hubId);
    }
}
