package com.utm.starter.utils;

import com.utm.contracts.utils.MessagesUtils;

import com.utm.contracts.constants.MessageCode;
import com.utm.contracts.exception.NotFoundException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.context.i18n.LocaleContextHolder;

import java.lang.reflect.Modifier;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("Unit Tests: MessagesUtils & LocaleUtils Localization")
class MessagesUtilsLocaleTest {

    @BeforeEach
    void setUp() {
        LocaleContextHolder.resetLocaleContext();
    }

    @AfterEach
    void tearDown() {
        LocaleContextHolder.resetLocaleContext();
    }

    @Test
    @DisplayName("Should return deterministic English messages when LocaleContext is unset or English")
    void getCleanMessage_englishOrDefaultLocale_returnsEnglishMessages() {
        assertThat(LocaleUtils.isVietnamese()).isFalse();
        assertThat(LocaleUtils.currentLanguageTag()).isEqualTo("en");
        assertThat(MessagesUtils.getCleanMessage(MessageCode.HUB_NOT_FOUND))
                .isEqualTo("Hub / Vertiport is not found");

        LocaleContextHolder.setLocale(Locale.ENGLISH);
        assertThat(LocaleUtils.isVietnamese()).isFalse();
        assertThat(MessagesUtils.getCleanMessage(MessageCode.FLIGHT_REJECTED))
                .isEqualTo("Flight was rejected by ATC");
        assertThat(MessagesUtils.getCleanMessage(MessageCode.API_KEY_INVALID_OR_REVOKED))
                .isEqualTo("Invalid, expired, or revoked X-API-Key");
    }

    @Test
    @DisplayName("Should always return English default messages even when LocaleContext is vi or vi-VN")
    void getCleanMessage_vietnameseLocale_returnsEnglishDefaultMessages() {
        LocaleContextHolder.setLocale(Locale.forLanguageTag("vi"));

        assertThat(LocaleUtils.isVietnamese()).isTrue();
        assertThat(LocaleUtils.currentLanguageTag()).isEqualTo("vi");
        assertThat(MessagesUtils.getCleanMessage(MessageCode.HUB_NOT_FOUND))
                .isEqualTo("Hub / Vertiport is not found");
        assertThat(MessagesUtils.getCleanMessage(MessageCode.FLIGHT_REJECTED))
                .isEqualTo("Flight was rejected by ATC");
        assertThat(MessagesUtils.getCleanMessage(MessageCode.API_KEY_INVALID_OR_REVOKED))
                .isEqualTo("Invalid, expired, or revoked X-API-Key");

        LocaleContextHolder.setLocale(Locale.of("vi", "VN"));
        NotFoundException ex = new NotFoundException(MessageCode.DRONE_NOT_FOUND, "id", "drn-01");
        assertThat(ex.getMessage()).isEqualTo("Drone is not found");
    }

    @Test
    @DisplayName("Should propagate and restore LocaleContext across async CompletableFuture threads")
    void withLocale_completableFuture_propagatesAndRestoresLocaleContext() {
        Locale viLocale = Locale.forLanguageTag("vi");

        String asyncLangTag = CompletableFuture.supplyAsync(
                LocaleUtils.withLocale(viLocale, LocaleUtils::currentLanguageTag)
        ).join();

        assertThat(asyncLangTag).isEqualTo("vi");
        assertThat(LocaleUtils.isVietnamese()).isFalse();
        assertThat(MessagesUtils.getCleanMessage(MessageCode.HUB_NOT_FOUND))
                .isEqualTo("Hub / Vertiport is not found");
    }

    @Test
    @DisplayName("Should resolve every MessageCode constant to an English message in messages.properties")
    void getCleanMessage_allMessageCodes_haveEnglishMessage() {
        List<String> codes = Arrays.stream(MessageCode.class.getDeclaredFields())
                .filter(f -> Modifier.isPublic(f.getModifiers())
                        && Modifier.isStatic(f.getModifiers())
                        && f.getType() == String.class)
                .map(f -> {
                    try {
                        return (String) f.get(null);
                    } catch (IllegalAccessException ex) {
                        throw new IllegalStateException(ex);
                    }
                })
                .toList();

        LocaleContextHolder.setLocale(Locale.forLanguageTag("vi"));
        assertThat(codes).isNotEmpty().allSatisfy(code ->
                assertThat(MessagesUtils.getCleanMessage(code))
                        .as("English message for %s", code)
                        .isNotBlank()
                        .isNotEqualTo(code));
    }
}
