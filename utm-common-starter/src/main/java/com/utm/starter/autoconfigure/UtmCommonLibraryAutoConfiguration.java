package com.utm.starter.autoconfigure;

import com.utm.commonlibrary.ai.LlmReasoningClient;
import com.utm.commonlibrary.config.CommonJacksonConfig;
import com.utm.commonlibrary.config.CommonRestClientConfig;
import com.utm.commonlibrary.config.CorsConfig;
import com.utm.commonlibrary.config.JwtDecoderConfig;
import com.utm.commonlibrary.config.WebMvcConfig;
import com.utm.commonlibrary.exception.ApiExceptionHandler;
import com.utm.commonlibrary.service.SystemTokenService;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Import;

@AutoConfiguration
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@ConditionalOnClass(name = "com.utm.commonlibrary.exception.ApiExceptionHandler")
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
