package it.gov.pagopa.mypay2pu.orchestrator.connector.pu.auth.config;

import it.gov.pagopa.mypay2pu.orchestrator.config.json.JsonConfig;
import it.gov.pagopa.mypay2pu.orchestrator.connector.BaseApiHolderTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class PuAuthApisHolderTest extends BaseApiHolderTest {

  private PuAuthApisHolder puAuthApisHolder;
  private PuAuthApiClientConfig apiClientConfig;

  @BeforeEach
  void setUp() {
    apiClientConfig = PuAuthApiClientConfig.builder()
      .baseUrl("http://example.com")
      .maxAttempts(3)
      .printBodyWhenError(true)
      .build();

    puAuthApisHolder = new PuAuthApisHolder(apiClientConfig, restClientBuilder, new JsonConfig().objectMapperJackson3());

    verifyApplicationNameConfiguration(puAuthApisHolder.getAuthnApi(null));
  }

  @Test
  void testRetryConfiguration() {
    assertRetry(apiClientConfig,
      accessToken -> puAuthApisHolder.getAuthnApi(accessToken)
        .getUserInfo()
    );
  }

  @Test
  void testClientErrorHandling() {
    assertClientErrorTranscodedWithoutRetry(
      accessToken -> puAuthApisHolder.getAuthnApi(accessToken)
        .getUserInfo()
    );
  }

  @Test
  void whenGetAuthnApiThenAuthenticationShouldBeSetInThreadSafeMode() throws InterruptedException {
    assertAuthenticationShouldBeSetInThreadSafeMode(
      accessToken -> puAuthApisHolder.getAuthnApi(accessToken)
        .getUserInfo(),
      puAuthApisHolder::unload);
  }
}
