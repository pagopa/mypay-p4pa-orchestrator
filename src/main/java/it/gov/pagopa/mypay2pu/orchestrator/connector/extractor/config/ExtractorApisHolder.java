package it.gov.pagopa.mypay2pu.orchestrator.connector.extractor.config;

import it.gov.pagopa.mypay2pu.extractor.client.generated.ExtractApi;
import it.gov.pagopa.mypay2pu.extractor.dto.generated.ErrorDTO;
import it.gov.pagopa.mypay2pu.extractor.generated.ApiClient;
import it.gov.pagopa.mypay2pu.orchestrator.config.BasicAuthProperties;
import it.gov.pagopa.mypay2pu.orchestrator.config.rest.HttpClientErrorJsonBodyHandler;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.json.JsonMapper;

@Service
public class ExtractorApisHolder {
  private final ExtractApi extractApi;

  public ExtractorApisHolder(ExtractorApiClientConfig clientConfig,
                             BasicAuthProperties basicAuth,
                             RestClient.Builder restClientBuilder,
                             JsonMapper jsonMapper) {
    RestClient restClient = clientConfig.buildRestClient(restClientBuilder, new HttpClientErrorJsonBodyHandler<>(jsonMapper, "EXTRACTOR",
        ErrorDTO.class, errorDTO -> errorDTO.getCategory().getValue(), ErrorDTO::getMessage));

    ApiClient apiClient = new ApiClient(restClient);
    apiClient.setBasePath(clientConfig.getBaseUrl());
    apiClient.setUsername(basicAuth.username());
    apiClient.setPassword(basicAuth.password());

    this.extractApi = new ExtractApi(apiClient);
  }

  public ExtractApi getExtractApi() {
    return extractApi;
  }
}
