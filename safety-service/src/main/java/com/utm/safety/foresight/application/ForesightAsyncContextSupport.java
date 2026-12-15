package com.utm.safety.foresight.application;

import com.utm.commonlibrary.utils.LocaleUtils;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

import java.time.Instant;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.function.Supplier;

public final class ForesightAsyncContextSupport {

    private ForesightAsyncContextSupport() {
    }

    public static <T> Supplier<T> withExecutionContext(
            SecurityContext securityContext,
            Locale locale,
            Supplier<T> delegate) {
        return LocaleUtils.withLocale(locale, withSecurityContext(securityContext, delegate));
    }

    public static <T> Supplier<T> withSecurityContext(SecurityContext context, Supplier<T> delegate) {
        return () -> {
            SecurityContext previous = SecurityContextHolder.getContext();
            try {
                if (context != null) {
                    SecurityContextHolder.setContext(context);
                } else {
                    SecurityContextHolder.clearContext();
                }
                return delegate.get();
            } finally {
                if (previous == null || previous.getAuthentication() == null) {
                    SecurityContextHolder.clearContext();
                } else {
                    SecurityContextHolder.setContext(previous);
                }
            }
        };
    }

    public static <T> T joinUnchecked(CompletableFuture<T> future) {
        try {
            return future.join();
        } catch (CompletionException ex) {
            if (ex.getCause() instanceof RuntimeException runtimeException) {
                throw runtimeException;
            }
            throw ex;
        }
    }

    public static void runWithFallbackAuth(Authentication callerAuth, Runnable action) {
        boolean injected = false;
        if (callerAuth != null && SecurityContextHolder.getContext().getAuthentication() == null) {
            boolean isExpiredJwt = false;
            if (callerAuth instanceof JwtAuthenticationToken jwtAuth && jwtAuth.getToken() != null) {
                Instant expiresAt = jwtAuth.getToken().getExpiresAt();
                if (expiresAt != null && !expiresAt.isAfter(Instant.now().plusSeconds(10))) {
                    isExpiredJwt = true;
                }
            }
            if (!isExpiredJwt) {
                SecurityContextHolder.getContext().setAuthentication(callerAuth);
                injected = true;
            }
        }
        try {
            action.run();
        } finally {
            if (injected) {
                SecurityContextHolder.clearContext();
            }
        }
    }
}
