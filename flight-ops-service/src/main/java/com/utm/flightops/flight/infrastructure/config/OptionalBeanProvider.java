package com.utm.flightops.flight.infrastructure.config;

import org.springframework.beans.factory.ObjectProvider;

public final class OptionalBeanProvider {

    private OptionalBeanProvider() {
    }

    public static <T> ObjectProvider<T> of(T value) {
        return new ObjectProvider<>() {
            @Override
            public T getObject() {
                return value;
            }

            @Override
            public T getObject(Object... args) {
                return value;
            }

            @Override
            public T getIfAvailable() {
                return value;
            }

            @Override
            public T getIfUnique() {
                return value;
            }
        };
    }

    public static <T> ObjectProvider<T> empty() {
        return of(null);
    }
}
