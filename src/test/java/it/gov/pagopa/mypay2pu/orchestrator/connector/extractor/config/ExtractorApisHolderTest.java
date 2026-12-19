package it.gov.pagopa.mypay2pu.orchestrator.connector.extractor.config;

import it.gov.pagopa.mypay2pu.extractor.dto.generated.ExtractionAcceptedResponse;
import it.gov.pagopa.mypay2pu.extractor.dto.generated.ExtractionRequest;
import it.gov.pagopa.mypay2pu.orchestrator.config.BasicAuthProperties;
import it.gov.pagopa.mypay2pu.orchestrator.config.json.JsonConfig;
import it.gov.pagopa.mypay2pu.orchestrator.connector.BaseApiHolderTest;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.client.ExpectedCount;
import org.springframework.test.web.client.match.MockRestRequestMatchers;
import org.springframework.test.web.client.response.MockRestResponseCreators;

import java.util.List;

import static it.gov.pagopa.mypay2pu.extractor.dto.generated.MigrationFileType.ORGANIZATIONS;

@ExtendWith(MockitoExtension.class)
class ExtractorApisHolderTest extends BaseApiHolderTest {

  private ExtractorApisHolder extractorApisHolder;
  private ExtractorApiClientConfig apiClientConfig;

  private String basicAuthHeaderValue;

  @BeforeEach
  void setUp() {

    apiClientConfig = ExtractorApiClientConfig.builder()
      .baseUrl("http://example.com")
      .maxAttempts(3)
      .printBodyWhenError(true)
      .build();
    BasicAuthProperties basicAuth = new BasicAuthProperties("test-user", "test-password");
    basicAuthHeaderValue = "Basic " + java.util.Base64.getEncoder().encodeToString((basicAuth.username() + ":" + basicAuth.password()).getBytes());

    extractorApisHolder = new ExtractorApisHolder(apiClientConfig, basicAuth, restClientBuilder, new JsonConfig().objectMapperJackson3());
    verifyApplicationNameConfiguration(extractorApisHolder.getExtractApi());
  }

  @Test
  void givenRetryConfigurationWhenCreateExtractionThenRetriesTransientErrors() {
    assertRetry(apiClientConfig,
      ignored -> extractorApisHolder.getExtractApi()
        .createExtraction(new ExtractionRequest().ipaCodes(List.of("IPACODE")).fileTypes(ORGANIZATIONS))
    );
  }

  @Test
  void givenNotRetryableErrorWhenCreateExtractionThenDoesNotRetry() {
    assertClientErrorTranscodedWithoutRetry(
      ignored -> extractorApisHolder.getExtractApi()
        .createExtraction(new ExtractionRequest().ipaCodes(List.of("IPACODE")).fileTypes(ORGANIZATIONS))
    );
  }

  @Test
  void givenBasicCredentialsWhenCreateExtractionThenConfigureAuthentication() {
    // Given
    ExtractionAcceptedResponse expectedResponse = new ExtractionAcceptedResponse()
      .extractionId("12345");

    server.expect(ExpectedCount.once(), MockRestRequestMatchers.requestTo(apiClientConfig.getBaseUrl() + "/extract"))
      .andExpect(MockRestRequestMatchers.header(HttpHeaders.AUTHORIZATION, basicAuthHeaderValue))
      .andRespond(MockRestResponseCreators
        .withStatus(org.springframework.http.HttpStatus.ACCEPTED)
        .body("{\"extractionId\":\"12345\"}")
        .contentType(org.springframework.http.MediaType.APPLICATION_JSON));

    // When
    ExtractionAcceptedResponse result = extractorApisHolder.getExtractApi()
      .createExtraction(new ExtractionRequest().ipaCodes(List.of("IPACODE")).fileTypes(ORGANIZATIONS));

    // Then
    Assertions.assertEquals(expectedResponse, result);
    server.verify();
  }
}
