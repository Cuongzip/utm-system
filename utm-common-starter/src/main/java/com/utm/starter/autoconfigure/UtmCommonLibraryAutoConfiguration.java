package com.utm.starter.autoconfigure;

import com.utm.starter.ai.LlmReasoningClient;
import com.utm.starter.config.CommonJacksonConfig;
import com.utm.starter.config.CommonRestClientConfig;
import com.utm.starter.config.CorsConfig;
import com.utm.starter.config.JwtDecoderConfig;
import com.utm.starter.config.WebMvcConfig;
import com.utm.starter.exception.ApiExceptionHandler;
import com.utm.starter.service.SystemTokenService;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Import;

@AutoConfiguration
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@Import({
        CommonJacksonConfig.class,
        CommonRestClientConfig.class,
        CorsConfig.class,
        JwtDecoderConfig.class,
        WebMvcConfig.class,
        ApiExceptionHandler.class,
        SystemTokenService.class,
        LlmReasoningClient.class
})
public class UtmCommonLibraryAutoConfiguration {
}
