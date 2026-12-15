package com.utm.simulation.demo.infrastructure.client;

import com.utm.starter.service.SystemTokenService;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;

import java.util.function.Consumer;
import java.util.function.Supplier;

@Component
public class DemoSystemAuthHeaderSupport {

    private final Supplier<SystemTokenService> tokenServiceSupplier;

    public DemoSystemAuthHeaderSupport(ObjectProvider<SystemTokenService> systemTokenServiceProvider) {
        this.tokenServiceSupplier = systemTokenServiceProvider != null
                ? systemTokenServiceProvider::getIfAvailable
                : () -> null;
    }

    public static DemoSystemAuthHeaderSupport of(SystemTokenService tokenService) {
        return new DemoSystemAuthHeaderSupport(new ObjectProvider<>() {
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
