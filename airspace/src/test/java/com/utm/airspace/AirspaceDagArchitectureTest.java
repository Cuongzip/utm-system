package com.utm.airspace;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.utm.airspace.infrastructure.config.ServiceUrlConfig;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noMethods;

@DisplayName("ArchUnit DAG Guard: airspace")
class AirspaceDagArchitectureTest {

    private static final JavaClasses CLASSES = new ClassFileImporter()
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
            .importPackages("com.utm.airspace");

    @Test
    @DisplayName("Should forbid reverse HTTP clients from airspace to weather-ais")
    void airspaceMustNotDependOnWeatherAisHttpClient() {
        noClasses()
                .should().haveSimpleNameContaining("WeatherAisClient")
                .check(CLASSES);
        noMethods()
                .that().areDeclaredIn(ServiceUrlConfig.class)
                .should().haveName("getWeatherAisUrl")
                .check(CLASSES);
    }
}
