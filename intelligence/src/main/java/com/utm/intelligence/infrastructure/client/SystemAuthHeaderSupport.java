package com.utm.intelligence.infrastructure.client;

import com.utm.commonlibrary.service.SystemTokenService;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;

import java.util.function.Consumer;
import java.util.function.Supplier;

@Component
public class SystemAuthHeaderSupport {

    private final Supplier<SystemTokenService> tokenServiceSupplier;

    public SystemAuthHeaderSupport(ObjectProvider<SystemTokenService> systemTokenServiceProvider) {
        this.tokenServiceSupplier = systemTokenServiceProvider != null
                ? systemTokenServiceProvider::getIfAvailable
                : () -> null;
    }

    private SystemAuthHeaderSupport(Supplier<SystemTokenService> tokenServiceSupplier) {
        this.tokenServiceSupplier = tokenServiceSupplier;
    }

    public static SystemAuthHeaderSupport of(SystemTokenService tokenService) {
        return new SystemAuthHeaderSupport(() -> tokenService);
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
