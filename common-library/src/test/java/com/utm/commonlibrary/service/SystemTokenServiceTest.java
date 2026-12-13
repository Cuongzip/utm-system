package com.utm.commonlibrary.service;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("Unit Tests: SystemTokenService (OAuth2 client_credentials M2M)")
class SystemTokenServiceTest {

    @Mock
    private RestClient restClient;

    @Mock
    private RestClient.RequestBodyUriSpec requestBodyUriSpec;

    @Mock
    private RestClient.RequestBodySpec requestBodySpec;

    @Mock
    private RestClient.ResponseSpec responseSpec;

    @Test
    @DisplayName("Uses OAuth2 client_credentials grant with default utm-internal-m2m client when clientId is blank")
    @SuppressWarnings("unchecked")
    void getSystemToken_usesClientCredentialsGrant() {
        SystemTokenService service = new SystemTokenService(
                "http://identity/realms/UTM",
                "",
                "",
                "unit-test-m2m-secret"
        );
        ReflectionTestUtils.setField(service, "authRestClient", restClient);

        doReturn(requestBodyUriSpec).when(restClient).post();
        doReturn(requestBodySpec).when(requestBodyUriSpec).uri(anyString());
        doReturn(requestBodySpec).when(requestBodySpec).contentType(any());
        doReturn(requestBodySpec).when(requestBodySpec).body(any(Object.class));
        doReturn(responseSpec).when(requestBodySpec).retrieve();
        when(responseSpec.body(SystemTokenService.TokenResponse.class))
                .thenReturn(new SystemTokenService.TokenResponse("m2m-access-token", 300L, "Bearer"));

        String token = service.getSystemToken();

        assertThat(token).isEqualTo("m2m-access-token");

        ArgumentCaptor<MultiValueMap<String, String>> bodyCaptor = ArgumentCaptor.forClass(MultiValueMap.class);
        verify(requestBodySpec).body(bodyCaptor.capture());
        MultiValueMap<String, String> form = bodyCaptor.getValue();
        assertThat(form.getFirst("grant_type")).isEqualTo("client_credentials");
        assertThat(form.getFirst("client_id")).isEqualTo("utm-internal-m2m");
        assertThat(form.getFirst("client_secret")).isEqualTo("unit-test-m2m-secret");
        assertThat(form.containsKey("password")).isFalse();
        assertThat(form.containsKey("username")).isFalse();
    }

    @Test
    @DisplayName("Returns null without HTTP call when clientSecret is missing")
    void getSystemToken_missingSecret_returnsNullWithoutHttpCall() {
        SystemTokenService service = new SystemTokenService(
                "http://identity/realms/UTM",
                "",
                "utm-internal-m2m",
                ""
        );
        ReflectionTestUtils.setField(service, "authRestClient", restClient);

        assertThat(service.getSystemToken()).isNull();
        verify(restClient, never()).post();
    }
}
