package com.utm.weatherais;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

@SpringBootApplication
@ConfigurationPropertiesScan
public class WeatherAisApplication {

    public static void main(String[] args) {
        SpringApplication.run(WeatherAisApplication.class, args);
    }
}
