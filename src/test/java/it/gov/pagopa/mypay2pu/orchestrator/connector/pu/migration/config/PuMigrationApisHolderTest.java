package it.gov.pagopa.mypay2pu.orchestrator.connector.pu.migration.config;

import it.gov.pagopa.mypay2pu.orchestrator.config.json.JsonConfig;
import it.gov.pagopa.mypay2pu.orchestrator.connector.BaseApiHolderTest;
import it.gov.pagopa.pu.migration.dto.generated.MigrationFileTypeEnum;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.core.io.ByteArrayResource;

@ExtendWith(MockitoExtension.class)
class PuMigrationApisHolderTest extends BaseApiHolderTest {

  private PuMigrationApisHolder puMigrationApisHolder;
  private PuMigrationApiClientConfig apiClientConfig;

  @BeforeEach
  void setUp() {
    apiClientConfig = PuMigrationApiClientConfig.builder()
      .baseUrl("http://example.com")
      .maxAttempts(3)
      .printBodyWhenError(true)
      .build();

    puMigrationApisHolder = new PuMigrationApisHolder(apiClientConfig, restClientBuilder, new JsonConfig().objectMapperJackson3());
    verifyApplicationNameConfiguration(puMigrationApisHolder.getMigrationFileApi(null));
  }

  @Test
  void testRetryConfiguration() {
    assertRetry(apiClientConfig,
      accessToken -> puMigrationApisHolder.getMigrationFileApi(accessToken)
        .uploadMigrationFile("IPACODE", MigrationFileTypeEnum.ORGANIZATIONS, new ByteArrayResource(new byte[0]))
    );
  }

  @Test
  void testClientErrorHandling() {
    assertClientErrorTranscodedWithoutRetry(
      accessToken -> puMigrationApisHolder.getMigrationFileApi(accessToken)
        .uploadMigrationFile("IPACODE", MigrationFileTypeEnum.ORGANIZATIONS, new ByteArrayResource(new byte[0]))
    );
  }

  @Test
  void whenGetAuthnApiThenAuthenticationShouldBeSetInThreadSafeMode() throws InterruptedException {
    assertAuthenticationShouldBeSetInThreadSafeMode(
      accessToken -> puMigrationApisHolder.getMigrationFileApi(accessToken)
        .uploadMigrationFile("IPACODE", MigrationFileTypeEnum.ORGANIZATIONS, new ByteArrayResource(new byte[0])),
      puMigrationApisHolder::unload);
  }

}
