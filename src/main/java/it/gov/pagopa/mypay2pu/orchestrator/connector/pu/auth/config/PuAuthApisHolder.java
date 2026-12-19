package it.gov.pagopa.mypay2pu.orchestrator.connector.pu.auth.config;

import it.gov.pagopa.mypay2pu.orchestrator.config.rest.HttpClientErrorJsonBodyHandler;
import it.gov.pagopa.pu.auth.controller.generated.AuthnApi;
import it.gov.pagopa.pu.auth.dto.generated.AuthErrorDTO;
import it.gov.pagopa.pu.auth.generated.ApiClient;
import jakarta.annotation.PreDestroy;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.json.JsonMapper;

@Service
public class PuAuthApisHolder {

    private final AuthnApi authnApi;

    private final ThreadLocal<String> bearerTokenHolder = new ThreadLocal<>();

    public PuAuthApisHolder(
            PuAuthApiClientConfig clientConfig,
            RestClient.Builder restClientBuilder,
            JsonMapper jsonMapper
    ) {
        RestClient restClient = clientConfig.buildRestClient(restClientBuilder, new HttpClientErrorJsonBodyHandler<>(jsonMapper, "PU-AUTH", AuthErrorDTO.class, AuthErrorDTO::getCode, AuthErrorDTO::getErrorDescription));

        ApiClient apiClient = new ApiClient(restClient);
        apiClient.setBasePath(clientConfig.getBaseUrl());
        apiClient.setBearerToken(bearerTokenHolder::get);

        this.authnApi = new AuthnApi(apiClient);
    }

    @PreDestroy
    public void unload(){
        bearerTokenHolder.remove();
    }

    /** It will return a {@link AuthnApi} instrumented with the provided accessToken. Use null if auth is not required */
    public AuthnApi getAuthnApi(String accessToken){
        return getApi(accessToken, authnApi);
    }

    private <T> T getApi(String accessToken, T api) {
        bearerTokenHolder.set(accessToken);
        return api;
    }
}
