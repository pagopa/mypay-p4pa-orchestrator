package it.gov.pagopa.mypay2pu.orchestrator.connector.pu.migration.client;

import it.gov.pagopa.mypay2pu.orchestrator.connector.pu.auth.PuAuthnService;
import it.gov.pagopa.mypay2pu.orchestrator.connector.pu.migration.PuMigrationService;
import it.gov.pagopa.mypay2pu.orchestrator.connector.pu.migration.PuMigrationServiceImpl;
import it.gov.pagopa.mypay2pu.orchestrator.connector.pu.migration.config.PuMigrationApisHolder;
import it.gov.pagopa.mypay2pu.orchestrator.connector.pu.migration.config.PuMigrationApiClientConfig;
import it.gov.pagopa.mypay2pu.orchestrator.connector.pu.migration.mapper.PuMigrationFileTypeMapper;
import it.gov.pagopa.mypay2pu.orchestrator.exception.InvalidValueException;
import it.gov.pagopa.mypay2pu.orchestrator.exception.InvalidFileException;
import it.gov.pagopa.mypay2pu.extractor.dto.generated.MigrationFileType;
import it.gov.pagopa.pu.migration.controller.generated.MigrationFileApi;
import it.gov.pagopa.pu.migration.dto.generated.IngestionFlowFileStatus;
import it.gov.pagopa.pu.migration.dto.generated.IngestionFlowFileTypeEnum;
import it.gov.pagopa.pu.migration.dto.generated.MigrationFileTypeEnum;
import it.gov.pagopa.pu.migration.dto.generated.UploadDetails;
import it.gov.pagopa.pu.migration.dto.generated.UploadMigrationFileResponseDTO;
import it.gov.pagopa.pu.migration.dto.generated.Uploads;
import it.gov.pagopa.pu.migration.dto.generated.UploadsStatusEnum;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.boot.restclient.RestTemplateBuilder;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.mock.http.client.MockClientHttpResponse;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Collections;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

@ExtendWith(MockitoExtension.class)
class PuMigrationClientTest {

  private static final String ACCESS_TOKEN = "accessToken";

  @Mock
  private PuMigrationApisHolder puMigrationApisHolderMock;
  @Mock
  private MigrationFileApi migrationApiMock;
  @Mock
  private PuMigrationFileClient puMigrationFileClientMock;
  @Mock
  private PuAuthnService puAuthnServiceMock;

  private PuMigrationFileClient puMigrationFileClient;
  private PuMigrationFileTypeMapper puMigrationFileTypeMapper;

  @BeforeEach
  void setUp() {
    puMigrationFileClient = new PuMigrationFileClient(puMigrationApisHolderMock, PuMigrationApiClientConfig.builder().build());
    puMigrationFileTypeMapper = new PuMigrationFileTypeMapper();
  }

  @AfterEach
  void verifyNoMoreInteractions() {
    Mockito.verifyNoMoreInteractions(
      puMigrationApisHolderMock,
      migrationApiMock,
      puMigrationFileClientMock,
      puAuthnServiceMock
    );
  }

  @Test
  void whenUploadMigrationFileThenInvokeWithAccessToken() {
    String orgIpaCode = "orgIpaCode";
    MigrationFileTypeEnum fileType = MigrationFileTypeEnum.ORGANIZATIONS;
    String fileName = "fileName";
    Resource file = new ByteArrayResource(new byte[] {1, 2, 3}) {
      @Override
      public String getFilename() {
        return fileName;
      }
    };
    UploadMigrationFileResponseDTO expectedResult =
      new UploadMigrationFileResponseDTO(123L, "workflowId", "runId");

    Mockito.when(puMigrationApisHolderMock.getMigrationFileApi(ACCESS_TOKEN))
      .thenReturn(migrationApiMock);
    Mockito.when(migrationApiMock.uploadMigrationFile(orgIpaCode, fileType, file))
      .thenReturn(expectedResult);

    UploadMigrationFileResponseDTO result = puMigrationFileClient.uploadMigrationFile(
      orgIpaCode, fileType, file, ACCESS_TOKEN
    );

    Assertions.assertSame(expectedResult, result);
    Assertions.assertEquals("workflowId", result.getWorkflowId());
    Mockito.verify(puMigrationApisHolderMock).getMigrationFileApi(ACCESS_TOKEN);
    Mockito.verify(migrationApiMock).uploadMigrationFile(orgIpaCode, fileType, file);
  }

  @ParameterizedTest
  @EnumSource(UploadsStatusEnum.class)
  void givenUploadIdWhenGetMigrationUploadThenReturnsUploadStatus(UploadsStatusEnum status) {
    String orgIpaCode = "orgIpaCode";
    Long uploadId = 123L;
    Uploads expectedResponse = new Uploads().uploadId(uploadId).status(status);
    Mockito.when(puMigrationApisHolderMock.getMigrationFileApi(ACCESS_TOKEN))
      .thenReturn(migrationApiMock);
    Mockito.when(migrationApiMock.getMigrationUpload(orgIpaCode, uploadId)).thenReturn(expectedResponse);

    Uploads response = puMigrationFileClient.getMigrationUpload(orgIpaCode, uploadId, ACCESS_TOKEN);

    Assertions.assertSame(expectedResponse, response);
    Mockito.verify(puMigrationApisHolderMock).getMigrationFileApi(ACCESS_TOKEN);
    Mockito.verify(migrationApiMock).getMigrationUpload(orgIpaCode, uploadId);
  }

  @ParameterizedTest
  @MethodSource("invalidUploadResponses")
  void givenNullUploadResponseWhenGetMigrationUploadThenReturnsResponseUnchanged(Uploads upload) {
    String orgIpaCode = "orgIpaCode";
    Long uploadId = 123L;
    Mockito.when(puMigrationApisHolderMock.getMigrationFileApi(ACCESS_TOKEN))
      .thenReturn(migrationApiMock);
    Mockito.when(migrationApiMock.getMigrationUpload(orgIpaCode, uploadId)).thenReturn(upload);

    Uploads response = puMigrationFileClient.getMigrationUpload(orgIpaCode, uploadId, ACCESS_TOKEN);

    Assertions.assertSame(upload, response);
    Mockito.verify(puMigrationApisHolderMock).getMigrationFileApi(ACCESS_TOKEN);
    Mockito.verify(migrationApiMock).getMigrationUpload(orgIpaCode, uploadId);
  }

  static Stream<Arguments> invalidUploadResponses() {
    return Stream.of(Arguments.of((Uploads) null));
  }

  @Test
  void givenUploadWithoutStatusWhenGetMigrationUploadThenReturnsPayloadWithoutFieldValidation() {
    String orgIpaCode = "orgIpaCode";
    Long uploadId = 123L;
    Uploads expectedResponse = new Uploads().uploadId(uploadId);
    Mockito.when(puMigrationApisHolderMock.getMigrationFileApi(ACCESS_TOKEN)).thenReturn(migrationApiMock);
    Mockito.when(migrationApiMock.getMigrationUpload(orgIpaCode, uploadId)).thenReturn(expectedResponse);

    Uploads response = puMigrationFileClient.getMigrationUpload(orgIpaCode, uploadId, ACCESS_TOKEN);

    Assertions.assertSame(expectedResponse, response);
    Mockito.verify(puMigrationApisHolderMock).getMigrationFileApi(ACCESS_TOKEN);
    Mockito.verify(migrationApiMock).getMigrationUpload(orgIpaCode, uploadId);
  }

  @ParameterizedTest
  @EnumSource(IngestionFlowFileStatus.class)
  void givenUploadIdWhenGetMigrationUploadDetailsThenReturnsDetails(IngestionFlowFileStatus status) {
    String orgIpaCode = "orgIpaCode";
    Long uploadId = 123L;
    List<UploadDetails> expectedResponse = List.of(uploadDetail().status(status));
    Mockito.when(puMigrationApisHolderMock.getMigrationFileApi(ACCESS_TOKEN))
      .thenReturn(migrationApiMock);
    Mockito.when(migrationApiMock.getMigrationUploadDetails(orgIpaCode, uploadId))
      .thenReturn(expectedResponse);

    List<UploadDetails> response =
      puMigrationFileClient.getMigrationUploadDetails(orgIpaCode, uploadId, ACCESS_TOKEN);

    Assertions.assertSame(expectedResponse, response);
    Mockito.verify(puMigrationApisHolderMock).getMigrationFileApi(ACCESS_TOKEN);
    Mockito.verify(migrationApiMock).getMigrationUploadDetails(orgIpaCode, uploadId);
  }

  private static UploadDetails uploadDetail() {
    return new UploadDetails().uploadId(123L).organizationId(1L)
      .ingestionFlowFileType(IngestionFlowFileTypeEnum.ORGANIZATIONS)
      .filePathName("organizations.csv").fileName("organizations.csv")
      .fileSize(500L).status(IngestionFlowFileStatus.PROCESSING);
  }

  @ParameterizedTest
  @MethodSource("detailResponsesWithoutValidation")
  void givenNullBodyOrItemOrMissingRequiredFieldWhenGetMigrationUploadDetailsThenReturnsResponseUnchanged(
    List<UploadDetails> details
  ) {
    String orgIpaCode = "orgIpaCode";
    Long uploadId = 123L;
    Mockito.when(puMigrationApisHolderMock.getMigrationFileApi(ACCESS_TOKEN))
      .thenReturn(migrationApiMock);
    Mockito.when(migrationApiMock.getMigrationUploadDetails(orgIpaCode, uploadId)).thenReturn(details);

    List<UploadDetails> response = puMigrationFileClient.getMigrationUploadDetails(orgIpaCode, uploadId, ACCESS_TOKEN);

    Assertions.assertSame(details, response);
    Mockito.verify(puMigrationApisHolderMock).getMigrationFileApi(ACCESS_TOKEN);
    Mockito.verify(migrationApiMock).getMigrationUploadDetails(orgIpaCode, uploadId);
  }

  static Stream<Arguments> detailResponsesWithoutValidation() {
    return Stream.of(
      Arguments.of((List<UploadDetails>) null),
      Arguments.of(Collections.singletonList(null)),
      Arguments.of(List.of(uploadDetail().uploadId(null))),
      Arguments.of(List.of(uploadDetail().organizationId(null))),
      Arguments.of(List.of(uploadDetail().ingestionFlowFileType(null))),
      Arguments.of(List.of(uploadDetail().filePathName(null))),
      Arguments.of(List.of(uploadDetail().fileName(null))),
      Arguments.of(List.of(uploadDetail().fileSize(null))),
      Arguments.of(List.of(uploadDetail().status(null)))
    );
  }

  @Test
  void givenEmptyDetailResponseWhenGetMigrationUploadDetailsThenReturnsEmptyList() {
    String orgIpaCode = "orgIpaCode";
    Long uploadId = 123L;
    List<UploadDetails> expectedResponse = List.of();
    Mockito.when(puMigrationApisHolderMock.getMigrationFileApi(ACCESS_TOKEN))
      .thenReturn(migrationApiMock);
    Mockito.when(migrationApiMock.getMigrationUploadDetails(orgIpaCode, uploadId)).thenReturn(expectedResponse);

    List<UploadDetails> response =
      puMigrationFileClient.getMigrationUploadDetails(orgIpaCode, uploadId, ACCESS_TOKEN);

    Assertions.assertSame(expectedResponse, response);
    Mockito.verify(puMigrationApisHolderMock).getMigrationFileApi(ACCESS_TOKEN);
    Mockito.verify(migrationApiMock).getMigrationUploadDetails(orgIpaCode, uploadId);
  }

  @Test
  void givenOpenApiValidDetailWithoutDomainRequirementsWhenGetMigrationUploadDetailsThenReturnsPayload() {
    String orgIpaCode = "orgIpaCode";
    Long uploadId = 123L;
    List<UploadDetails> expectedResponse = List.of(uploadDetail().fileName(" "));
    Mockito.when(puMigrationApisHolderMock.getMigrationFileApi(ACCESS_TOKEN))
      .thenReturn(migrationApiMock);
    Mockito.when(migrationApiMock.getMigrationUploadDetails(orgIpaCode, uploadId)).thenReturn(expectedResponse);

    List<UploadDetails> response =
      puMigrationFileClient.getMigrationUploadDetails(orgIpaCode, uploadId, ACCESS_TOKEN);

    Assertions.assertSame(expectedResponse, response);
    Assertions.assertNull(response.getFirst().getUploadDetailId());
    Assertions.assertEquals(" ", response.getFirst().getFileName());
    Mockito.verify(puMigrationApisHolderMock).getMigrationFileApi(ACCESS_TOKEN);
    Mockito.verify(migrationApiMock).getMigrationUploadDetails(orgIpaCode, uploadId);
  }

  @Test
  void givenUploadIdWhenGetMigrationErrorsThenReturnsErrorsResource() {
    String orgIpaCode = "orgIpaCode";
    Long uploadId = 123L;
    Resource expectedResponse = new ByteArrayResource(new byte[] {1, 2, 3});
    Mockito.when(puMigrationApisHolderMock.getMigrationFileApi(ACCESS_TOKEN))
      .thenReturn(migrationApiMock);
    Mockito.when(migrationApiMock.getMigrationErrors(orgIpaCode, uploadId)).thenReturn(expectedResponse);

    Resource response = puMigrationFileClient.getMigrationErrors(orgIpaCode, uploadId, ACCESS_TOKEN);

    Assertions.assertSame(expectedResponse, response);
    Mockito.verify(puMigrationApisHolderMock).getMigrationFileApi(ACCESS_TOKEN);
    Mockito.verify(migrationApiMock).getMigrationErrors(orgIpaCode, uploadId);
  }

  @Test
  void givenNotFoundWhenGetMigrationErrorsThenReturnsNull() {
    String orgIpaCode = "orgIpaCode";
    Long uploadId = 123L;
    HttpClientErrorException cause = HttpClientErrorException.create(
      HttpStatus.NOT_FOUND, "Not Found", HttpHeaders.EMPTY, new byte[0], null);
    Mockito.when(puMigrationApisHolderMock.getMigrationFileApi(ACCESS_TOKEN))
      .thenReturn(migrationApiMock);
    Mockito.when(migrationApiMock.getMigrationErrors(orgIpaCode, uploadId)).thenThrow(cause);

    Assertions.assertNull(puMigrationFileClient.getMigrationErrors(orgIpaCode, uploadId, ACCESS_TOKEN));

    Mockito.verify(puMigrationApisHolderMock).getMigrationFileApi(ACCESS_TOKEN);
    Mockito.verify(migrationApiMock).getMigrationErrors(orgIpaCode, uploadId);
  }

  @Test
  void givenBadRequestWhenGetMigrationErrorsThenPropagatesHttpError() {
    String orgIpaCode = "orgIpaCode";
    Long uploadId = 123L;
    HttpClientErrorException cause = HttpClientErrorException.create(
      HttpStatus.BAD_REQUEST, "Bad Request", HttpHeaders.EMPTY, new byte[0], null);
    Mockito.when(puMigrationApisHolderMock.getMigrationFileApi(ACCESS_TOKEN))
      .thenReturn(migrationApiMock);
    Mockito.when(migrationApiMock.getMigrationErrors(orgIpaCode, uploadId)).thenThrow(cause);

    Assertions.assertSame(cause, Assertions.assertThrows(
      HttpClientErrorException.class,
      () -> puMigrationFileClient.getMigrationErrors(orgIpaCode, uploadId, ACCESS_TOKEN)
    ));

    Mockito.verify(puMigrationApisHolderMock).getMigrationFileApi(ACCESS_TOKEN);
    Mockito.verify(migrationApiMock).getMigrationErrors(orgIpaCode, uploadId);
  }

  @Test
  void givenFileTypeWhenServiceUploadsMigrationFileThenInvokeClientWithMappedType() {
    String orgIpaCode = "orgIpaCode";
    Resource file = new ByteArrayResource(new byte[] {1, 2, 3});
    String accessToken = "accessToken";
    UploadMigrationFileResponseDTO expectedResponse =
      new UploadMigrationFileResponseDTO(123L, "workflowId", "runId");
    Mockito.when(puMigrationFileClientMock.uploadMigrationFile(
      orgIpaCode, MigrationFileTypeEnum.ORGANIZATIONS, file, accessToken
    )).thenReturn(expectedResponse);
    PuMigrationService service = migrationService(orgIpaCode);

    UploadMigrationFileResponseDTO response =
      service.uploadMigrationFile(MigrationFileType.ORGANIZATIONS, file);

    Assertions.assertSame(expectedResponse, response);
    Mockito.verify(puMigrationFileClientMock).uploadMigrationFile(
      orgIpaCode, MigrationFileTypeEnum.ORGANIZATIONS, file, accessToken
    );
    Mockito.verify(puAuthnServiceMock).getAccessToken();
  }

  @Nested
  class DownloadMigrationErrorsTest {

    private static final String URL = "http://localhost/migration/organization/IPA/migrations/42/errors";
    @TempDir private Path directory;
    private MockRestServiceServer server;
    private PuMigrationApisHolder holder;
    private PuMigrationApiClientConfig config;
    private PuMigrationFileClient client;

    @BeforeEach
    void setUp() {
      config = PuMigrationApiClientConfig.builder()
        .baseUrl("http://localhost/migration").maxAttempts(2).waitTimeMillis(0).build();
      RestTemplateBuilder builder = new RestTemplateBuilder().additionalCustomizers(
        template -> server = MockRestServiceServer.bindTo(template).build());
      holder = new PuMigrationApisHolder(config, builder, JsonMapper.builder().build());
      client = new PuMigrationFileClient(holder, config);
    }

    @AfterEach
    void verifyRequests() {
      server.verify();
      holder.unload();
    }

    @Test
    void givenUploadIdWhenDownloadMigrationErrorsThenUsesConfiguredRestTemplateAndReturnsSuccess() throws IOException {
      Mockito.when(puMigrationApisHolderMock.getRestTemplate()).thenReturn(holder.getRestTemplate());
      PuMigrationFileClient configuredClient = new PuMigrationFileClient(puMigrationApisHolderMock, config);
      server.expect(requestTo(URL)).andRespond(withSuccess(new byte[]{1, 2, 3}, null));
      Path target = directory.resolve("errors.zip");

      assertTrue(configuredClient.downloadMigrationErrors("IPA", 42L, ACCESS_TOKEN, target));

      assertArrayEquals(new byte[]{1, 2, 3}, Files.readAllBytes(target));
      Mockito.verify(puMigrationApisHolderMock).getRestTemplate();
    }

    @Test
    void givenLargeResponseWhenDownloadMigrationErrorsThenStreamsToDiskWithBoundedReads() throws IOException {
      long size = 32L * 1024 * 1024;
      AtomicBoolean closed = new AtomicBoolean();
      InputStream input = new InputStream() {
        private long remaining = size;

        @Override
        public int read() {
          if (remaining == 0) {
            return -1;
          }
          remaining--;
          return 1;
        }

        @Override
        public int read(byte[] buffer, int offset, int length) {
          assertTrue(length <= 64 * 1024, "Download must use bounded buffers");
          if (remaining == 0) {
            return -1;
          }
          int count = (int) Math.min(length, remaining);
          Arrays.fill(buffer, offset, offset + count, (byte) 1);
          remaining -= count;
          return count;
        }

        @Override
        public byte[] readAllBytes() {
          throw new AssertionError("Download must not materialize the HTTP response");
        }

        @Override
        public void close() {
          closed.set(true);
        }
      };
      server.expect(requestTo(URL)).andExpect(method(HttpMethod.GET))
        .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer download-token"))
        .andExpect(header(HttpHeaders.ACCEPT, "application/octet-stream"))
        .andRespond(request -> new MockClientHttpResponse(input, HttpStatus.OK));
      Path target = directory.resolve("errors.zip");

      assertTrue(client.downloadMigrationErrors("IPA", 42L, "download-token", target));

      assertEquals(size, Files.size(target));
      try (InputStream stored = Files.newInputStream(target)) {
        assertEquals(1, stored.read());
        assertEquals(size - 1, stored.skip(size - 1));
        assertEquals(-1, stored.read());
      }
      assertTrue(closed.get());
    }

    @ParameterizedTest
    @EnumSource(value = HttpStatus.class, names = {"NOT_FOUND", "NO_CONTENT"})
    void givenAbsentArchiveWhenDownloadMigrationErrorsThenReturnsFalseWithoutCreatingFile(HttpStatus status) {
      server.expect(requestTo(URL)).andRespond(withStatus(status));
      Path target = directory.resolve("errors.zip");

      assertFalse(client.downloadMigrationErrors("IPA", 42L, "download-token", target));

      assertFalse(Files.exists(target));
    }

    @ParameterizedTest
    @EnumSource(value = HttpStatus.class, names = {"TOO_MANY_REQUESTS", "INTERNAL_SERVER_ERROR"})
    void givenTransientErrorWhenDownloadMigrationErrorsThenRetriesUsingConfiguredAttempts(HttpStatus status)
      throws IOException {
      server.expect(requestTo(URL)).andRespond(withStatus(status));
      server.expect(requestTo(URL)).andRespond(withSuccess(new byte[]{1, 2, 3}, null));
      Path target = directory.resolve("errors.zip");

      assertTrue(client.downloadMigrationErrors("IPA", 42L, "download-token", target));

      assertArrayEquals(new byte[]{1, 2, 3}, Files.readAllBytes(target));
    }

    @Test
    void givenEmptyResponseWhenDownloadMigrationErrorsThenReturnsFalse() throws IOException {
      server.expect(requestTo(URL)).andRespond(withSuccess());
      Path target = directory.resolve("errors.zip");

      assertFalse(client.downloadMigrationErrors("IPA", 42L, "download-token", target));

      assertEquals(0, Files.size(target));
    }

    @Test
    void givenExhaustedRetriesWhenDownloadMigrationErrorsThenPropagatesFailure() {
      server.expect(requestTo(URL)).andRespond(withServerError());
      server.expect(requestTo(URL)).andRespond(withServerError());
      Path target = directory.resolve("errors.zip");

      assertThrows(HttpServerErrorException.class,
        () -> client.downloadMigrationErrors("IPA", 42L, "download-token", target));
    }

    @Test
    void givenInterruptedRetryWhenDownloadMigrationErrorsThenRestoresInterruptAndStops() {
      server.expect(requestTo(URL)).andRespond(withServerError());
      Path target = directory.resolve("errors.zip");
      Thread.currentThread().interrupt();
      try {
        InvalidFileException failure = assertThrows(InvalidFileException.class,
          () -> client.downloadMigrationErrors("IPA", 42L, "download-token", target));

        assertInstanceOf(InterruptedException.class, failure.getCause());
        assertTrue(Thread.currentThread().isInterrupted());
      } finally {
        Thread.interrupted();
      }
    }

    @Test
    void givenUnwritableTargetWhenDownloadMigrationErrorsThenPropagatesIoFailure() {
      server.expect(requestTo(URL)).andRespond(withSuccess(new byte[]{1}, null));

      ResourceAccessException failure = assertThrows(ResourceAccessException.class,
        () -> client.downloadMigrationErrors("IPA", 42L, "download-token", directory));

      assertInstanceOf(IOException.class, failure.getCause());
    }
  }

  @Test
  void whenServiceGetsMigrationUploadThenInvokeClient() {
    String orgIpaCode = "orgIpaCode";
    Long uploadId = 123L;
    String accessToken = "accessToken";
    Uploads expectedResponse = new Uploads().uploadId(uploadId).status(UploadsStatusEnum.PROCESSING);
    Mockito.when(puMigrationFileClientMock.getMigrationUpload(
      orgIpaCode, uploadId, accessToken
    )).thenReturn(expectedResponse);
    PuMigrationService service = migrationService(orgIpaCode);

    Uploads response = service.getMigrationUpload(uploadId);

    Assertions.assertSame(expectedResponse, response);
    Mockito.verify(puMigrationFileClientMock).getMigrationUpload(
      orgIpaCode, uploadId, accessToken
    );
    Mockito.verify(puAuthnServiceMock).getAccessToken();
  }

  @Test
  void whenServiceGetsMigrationUploadDetailsThenInvokeClient() {
    String orgIpaCode = "orgIpaCode";
    Long uploadId = 123L;
    String accessToken = "accessToken";
    List<UploadDetails> expectedResponse = List.of(uploadDetail());
    Mockito.when(puMigrationFileClientMock.getMigrationUploadDetails(
      orgIpaCode, uploadId, accessToken
    )).thenReturn(expectedResponse);
    PuMigrationService service = migrationService(orgIpaCode);

    List<UploadDetails> response =
      service.getMigrationUploadDetails(uploadId);

    Assertions.assertSame(expectedResponse, response);
    Mockito.verify(puMigrationFileClientMock).getMigrationUploadDetails(
      orgIpaCode, uploadId, accessToken
    );
    Mockito.verify(puAuthnServiceMock).getAccessToken();
  }

  @Test
  void givenUploadIdAndTargetWhenDownloadMigrationErrorsThenInvokesClientWithAccessTokenAndReturnsSuccess() {
    String orgIpaCode = "orgIpaCode";
    Long uploadId = 123L;
    String accessToken = "accessToken";
    Path target = Path.of("errors.zip");
    Mockito.when(puMigrationFileClientMock.downloadMigrationErrors(
      orgIpaCode, uploadId, accessToken, target
    )).thenReturn(true);
    PuMigrationService service = migrationService(orgIpaCode);

    boolean response = service.downloadMigrationErrors(uploadId, target);

    Assertions.assertTrue(response);
    Mockito.verify(puMigrationFileClientMock).downloadMigrationErrors(
      orgIpaCode, uploadId, accessToken, target
    );
    Mockito.verify(puAuthnServiceMock).getAccessToken();
  }

  @Test
  void givenNoContentWhenGetMigrationErrorsThenReturnsNoArchive() {
    String brokerIpaCode = "broker-ipa";
    Long uploadId = 42L;
    Mockito.when(puMigrationFileClientMock.getMigrationErrors(
      brokerIpaCode, uploadId, ACCESS_TOKEN
    )).thenReturn(null);
    PuMigrationService service = migrationService(brokerIpaCode);

    Assertions.assertNull(service.getMigrationErrors(uploadId));

    Mockito.verify(puAuthnServiceMock).getAccessToken();
    Mockito.verify(puMigrationFileClientMock).getMigrationErrors(
      brokerIpaCode, uploadId, ACCESS_TOKEN
    );
  }

  @Test
  void givenTranscodedClientErrorWhenGetMigrationErrorsThenPropagatesBusinessException() {
    String brokerIpaCode = "broker-ipa";
    Long uploadId = 42L;
    InvalidValueException cause = new InvalidValueException("PU_MIGRATION_ERROR", "PU returned an error");
    Mockito.when(puMigrationFileClientMock.getMigrationErrors(
      brokerIpaCode, uploadId, ACCESS_TOKEN
    )).thenThrow(cause);
    PuMigrationService service = migrationService(brokerIpaCode);

    Assertions.assertSame(cause, Assertions.assertThrows(
      InvalidValueException.class,
      () -> service.getMigrationErrors(uploadId)
    ));

    Mockito.verify(puAuthnServiceMock).getAccessToken();
    Mockito.verify(puMigrationFileClientMock).getMigrationErrors(
      brokerIpaCode, uploadId, ACCESS_TOKEN
    );
  }

  @ParameterizedTest
  @NullAndEmptySource
  @ValueSource(strings = {" ", "\t"})
  void givenInvalidBrokerIpaCodeWhenConstructThenThrowsInvalidValueException(String brokerIpaCode) {
    InvalidValueException exception = Assertions.assertThrows(
      InvalidValueException.class,
      () -> new PuMigrationServiceImpl(
        puMigrationFileClientMock, brokerIpaCode, puAuthnServiceMock, puMigrationFileTypeMapper
      )
    );

    Assertions.assertEquals("TRANSFER_BROKER_IPA_CODE_MISSING", exception.getCode());
  }

  private PuMigrationService migrationService(String brokerIpaCode) {
    Mockito.when(puAuthnServiceMock.getAccessToken()).thenReturn(ACCESS_TOKEN);
    return new PuMigrationServiceImpl(
      puMigrationFileClientMock,
      brokerIpaCode,
      puAuthnServiceMock,
      puMigrationFileTypeMapper
    );
  }

}
