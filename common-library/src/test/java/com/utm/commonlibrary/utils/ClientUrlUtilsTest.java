package com.utm.commonlibrary.utils;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("Unit Tests: ClientUrlUtils")
class ClientUrlUtilsTest {

    @Test
    @DisplayName("Returns trimmed base URL without trailing slash when contextPath is null or blank")
    void normalizeBaseUrl_blankOrNullContextPath_returnsCleanBaseUrl() {
        assertThat(ClientUrlUtils.normalizeBaseUrl("http://registry-service:8083/", "http://registry-service:8083", ""))
                .isEqualTo("http://registry-service:8083");
        assertThat(ClientUrlUtils.normalizeBaseUrl(null, "http://registry-service:8083///", null))
                .isEqualTo("http://registry-service:8083");
        assertThat(ClientUrlUtils.normalizeBaseUrl("  ", "http://registry-service:8083", "   "))
                .isEqualTo("http://registry-service:8083");
    }

    @Test
    @DisplayName("Appends non-blank contextPath exactly once")
    void normalizeBaseUrl_nonBlankContextPath_appendsOnce() {
        assertThat(ClientUrlUtils.normalizeBaseUrl("http://flight:8086/", "http://flight:8086", "flight"))
                .isEqualTo("http://flight:8086/flight");
        assertThat(ClientUrlUtils.normalizeBaseUrl("http://flight:8086/flight/", "http://flight:8086", "/flight"))
                .isEqualTo("http://flight:8086/flight");
    }
}
