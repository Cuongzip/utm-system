package com.utm.safety.foresight.infrastructure.client;

import com.utm.commonlibrary.service.SystemTokenService;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;

import java.util.function.Consumer;
import java.util.function.Supplier;

@Component
public class ForesightSystemAuthHeaderSupport {

    private final Supplier<SystemTokenService> tokenServiceSupplier;

    public ForesightSystemAuthHeaderSupport(ObjectProvider<SystemTokenService> systemTokenServiceProvider) {
        this.tokenServiceSupplier = systemTokenServiceProvider != null
                ? systemTokenServiceProvider::getIfAvailable
                : () -> null;
    }

    public static ForesightSystemAuthHeaderSupport of(SystemTokenService tokenService) {
        return new ForesightSystemAuthHeaderSupport(new ObjectProvider<>() {
            @Override
            public SystemTokenService getObject() {
                return tokenService;
            }

            @Override
            public SystemTokenService getIfAvailable() {
                return tokenService;
            }

            @Override
            public SystemTokenService getIfUnique() {
                return tokenService;
            }
        });
    }

    public Consumer<HttpHeaders> systemAuthHeaders() {
        return headers -> {
            SystemTokenService service = tokenServiceSupplier.get();
            if (service != null) {
                String token = service.getSystemToken();
                if (token != null && !token.isBlank()) {
                    headers.setBearerAuth(token);
                }
            }
        };
    }
}
