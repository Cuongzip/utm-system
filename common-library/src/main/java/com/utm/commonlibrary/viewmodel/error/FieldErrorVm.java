package com.utm.commonlibrary.viewmodel.error;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

public record FieldErrorVm(
        String field,
        String code,
        Map<String, Object> params,
        String defaultMessage) {

    public FieldErrorVm {
        code = (code != null && !code.isBlank()) ? code : "INVALID_VALUE";
        params = (params != null) ? Collections.unmodifiableMap(new LinkedHashMap<>(params)) : Collections.emptyMap();
    }

    public FieldErrorVm(String field, String defaultMessage) {
        this(field, "INVALID_VALUE", Collections.emptyMap(), defaultMessage);
    }
}
