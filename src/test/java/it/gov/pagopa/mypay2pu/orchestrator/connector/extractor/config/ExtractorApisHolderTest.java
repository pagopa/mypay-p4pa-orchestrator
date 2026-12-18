package it.gov.pagopa.mypay2pu.orchestrator.connector.extractor.config;

import it.gov.pagopa.mypay2pu.extractor.dto.generated.ExtractionRequest;
import it.gov.pagopa.mypay2pu.orchestrator.config.BasicAuthProperties;
import it.gov.pagopa.mypay2pu.orchestrator.config.json.JsonConfig;
import it.gov.pagopa.mypay2pu.orchestrator.connector.BaseApiHolderTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static it.gov.pagopa.mypay2pu.extractor.dto.generated.MigrationFileType.ORGANIZATIONS;

@ExtendWith(MockitoExtension.class)
class ExtractorApisHolderTest extends BaseApiHolderTest {

  private ExtractorApisHolder extractorApisHolder;
  private ExtractorApiClientConfig apiClientConfig;

  @BeforeEach
  void setUp() {

    apiClientConfig = ExtractorApiClientConfig.builder()
      .baseUrl("http://example.com")
      .maxAttempts(3)
      .printBodyWhenError(true)
      .build();
    BasicAuthProperties basicAuth = new BasicAuthProperties("test-user", "test-password");

    extractorApisHolder = new ExtractorApisHolder(apiClientConfig, basicAuth, restTemplateBuilderMock, new JsonConfig().objectMapperJackson3());
    verifyApplicationNameConfiguration(extractorApisHolder.getExtractApi());
  }

  @AfterEach
  void verifyNoMoreInteractions() {
    Mockito.verifyNoMoreInteractions(restTemplateBuilderMock, restTemplateMock);
  }

  @Test
  void givenRetryConfigurationWhenCreateExtractionThenRetriesTransientErrors() {
    assertRetry(apiClientConfig,
      ignored -> extractorApisHolder.getExtractApi()
        .createExtraction(new ExtractionRequest().ipaCodes(List.of("IPACODE")).fileTypes(ORGANIZATIONS))
    );
  }

  @Test
  void givenBasicCredentialsWhenCreateExtractionThenAuthenticationIsThreadSafe() throws InterruptedException {
    assertAuthenticationShouldBeSetInThreadSafeMode(
      basic -> extractorApisHolder.getExtractApi()
        .createExtraction(new ExtractionRequest().ipaCodes(List.of("IPACODE")).fileTypes(ORGANIZATIONS)),
      null,
      AUTH_TYPE.BASIC
    );
  }
}
