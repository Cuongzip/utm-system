package com.utm.commonlibrary.viewmodel.common;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

public record LocalizedMessageVm(
        String code,
        Map<String, Object> params,
        String defaultMessage) {

    public LocalizedMessageVm {
        params = (params != null) ? Collections.unmodifiableMap(new LinkedHashMap<>(params)) : Collections.emptyMap();
    }

    public LocalizedMessageVm(String code, String defaultMessage) {
        this(code, Collections.emptyMap(), defaultMessage);
    }
}
