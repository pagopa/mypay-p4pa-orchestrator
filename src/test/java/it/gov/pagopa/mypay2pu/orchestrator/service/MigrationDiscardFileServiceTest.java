package it.gov.pagopa.mypay2pu.orchestrator.service;

import it.gov.pagopa.mypay2pu.orchestrator.connector.pu.migration.PuMigrationService;
import it.gov.pagopa.mypay2pu.orchestrator.exception.InvalidFileException;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.ResourceAccessException;

import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class MigrationDiscardFileServiceTest {

  private static final UUID MIGRATION_ID = UUID.fromString("604b4042-a027-4b07-a34e-83026c166701");
  private static final Long UPLOAD_ID = 42L;

  @Mock private PuMigrationService puMigrationService;
  @Mock private MigrationDiscardFileStorageService storageService;

  private MigrationDiscardFileService service;

  @BeforeEach
  void setUp() {
    service = new MigrationDiscardFileService(puMigrationService, storageService);
  }

  @AfterEach
  void verifyMocks() {
    verifyNoMoreInteractions(puMigrationService, storageService);
  }

  @Test
  void givenArchiveWhenDownloadAndStoreDiscardFilesThenDelegatesDownloadAndStorage() {
    Resource archive = new ByteArrayResource(new byte[] {1, 2, 3});
    List<Path> stored = List.of(Path.of("discards", "errors.csv"));
    when(puMigrationService.getMigrationErrors(UPLOAD_ID)).thenReturn(archive);
    when(storageService.storeArchive(MIGRATION_ID, UPLOAD_ID, archive)).thenReturn(stored);

    List<Path> result = service.downloadAndStoreDiscardFiles(MIGRATION_ID, UPLOAD_ID);

    assertSame(stored, result);
    verify(puMigrationService).getMigrationErrors(UPLOAD_ID);
    verify(storageService).storeArchive(MIGRATION_ID, UPLOAD_ID, archive);
  }

  @Test
  void givenNoContentWhenDownloadAndStoreDiscardFilesThenSkipsStorage() {
    when(puMigrationService.getMigrationErrors(UPLOAD_ID)).thenReturn(null);

    assertTrue(service.downloadAndStoreDiscardFiles(MIGRATION_ID, UPLOAD_ID).isEmpty());

    verify(puMigrationService).getMigrationErrors(UPLOAD_ID);
  }

  @Test
  void givenNotFoundWhenDownloadAndStoreDiscardFilesThenSkipsStorage() {
    HttpClientErrorException missing = HttpClientErrorException.create(
      HttpStatus.NOT_FOUND, "Not Found", HttpHeaders.EMPTY, new byte[0], null);
    when(puMigrationService.getMigrationErrors(UPLOAD_ID)).thenThrow(missing);

    assertTrue(service.downloadAndStoreDiscardFiles(MIGRATION_ID, UPLOAD_ID).isEmpty());

    verify(puMigrationService).getMigrationErrors(UPLOAD_ID);
  }

  @Test
  void givenDownloadFailureWhenDownloadAndStoreDiscardFilesThenPropagatesFailure() {
    ResourceAccessException failure = new ResourceAccessException("PU unavailable");
    when(puMigrationService.getMigrationErrors(UPLOAD_ID)).thenThrow(failure);

    assertSame(failure, assertThrows(ResourceAccessException.class,
      () -> service.downloadAndStoreDiscardFiles(MIGRATION_ID, UPLOAD_ID)));

    verify(puMigrationService).getMigrationErrors(UPLOAD_ID);
  }

  @Test
  void givenStorageFailureWhenDownloadAndStoreDiscardFilesThenPropagatesFailure() {
    Resource archive = new ByteArrayResource(new byte[] {1, 2, 3});
    InvalidFileException failure = new InvalidFileException("Cannot save archive");
    when(puMigrationService.getMigrationErrors(UPLOAD_ID)).thenReturn(archive);
    when(storageService.storeArchive(MIGRATION_ID, UPLOAD_ID, archive)).thenThrow(failure);

    assertSame(failure, assertThrows(InvalidFileException.class,
      () -> service.downloadAndStoreDiscardFiles(MIGRATION_ID, UPLOAD_ID)));

    verify(puMigrationService).getMigrationErrors(UPLOAD_ID);
    verify(storageService).storeArchive(MIGRATION_ID, UPLOAD_ID, archive);
  }
}
