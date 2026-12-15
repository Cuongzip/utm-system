package com.utm.externalais.weather.application;

import com.utm.externalais.weather.api.viewmodel.weather.CurrentWeatherVm;
import com.utm.externalais.weather.api.viewmodel.weather.MetarReportVm;
import com.utm.externalais.weather.api.viewmodel.weather.SigmetReportVm;
import com.utm.externalais.weather.api.viewmodel.weather.TafReportVm;
import com.utm.externalais.weather.api.viewmodel.weather.WeatherAlertVm;
import com.utm.externalais.weather.api.viewmodel.weather.WeatherForecastVm;
import com.utm.externalais.weather.api.viewmodel.weather.WeatherGoNoGoVm;

import java.util.List;

public interface WeatherService {

    List<MetarReportVm> getMetar(String ids);

    List<TafReportVm> getTaf(String ids);

    List<SigmetReportVm> getSigmet(String fir);

    CurrentWeatherVm getCurrentWeather(String hubId);

    WeatherForecastVm getForecast(String hubId);

    List<WeatherAlertVm> getAlerts(String hubId);

    WeatherGoNoGoVm getGoNoGo(String hubId);
}
