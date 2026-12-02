package it.gov.pagopa.mypay2pu.orchestrator.service;

import it.gov.pagopa.mypay2pu.extractor.dto.generated.MigrationFileType;
import it.gov.pagopa.mypay2pu.orchestrator.config.MigrationTransferProperties;
import it.gov.pagopa.mypay2pu.orchestrator.connector.pu.migration.PuMigrationService;
import it.gov.pagopa.mypay2pu.orchestrator.dto.DiscardFile;
import it.gov.pagopa.mypay2pu.orchestrator.dto.generated.MigrationFileExecutionDetailStatus;
import it.gov.pagopa.mypay2pu.orchestrator.dto.generated.MigrationFileExecutionStatus;
import it.gov.pagopa.mypay2pu.orchestrator.exception.InvalidFileException;
import it.gov.pagopa.mypay2pu.orchestrator.exception.InvalidValueException;
import it.gov.pagopa.mypay2pu.orchestrator.exception.NotFoundException;
import it.gov.pagopa.mypay2pu.orchestrator.model.MigrationFileExecution;
import it.gov.pagopa.mypay2pu.orchestrator.model.MigrationFileExecutionDetail;
import it.gov.pagopa.mypay2pu.orchestrator.repository.MigrationExecutionRepository;
import it.gov.pagopa.mypay2pu.orchestrator.repository.MigrationFileExecutionDetailRepository;
import it.gov.pagopa.mypay2pu.orchestrator.repository.MigrationFileExecutionRepository;
import it.gov.pagopa.mypay2pu.orchestrator.service.file.ZipFileService;
import it.gov.pagopa.mypay2pu.orchestrator.service.mapper.MigrationFileExecutionDetailMapper;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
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
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.AbstractResource;
import org.springframework.core.io.Resource;
import org.springframework.web.client.ResourceAccessException;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class MigrationDiscardFileServiceTest {

  private static final UUID MIGRATION_ID = UUID.fromString("604b4042-a027-4b07-a34e-83026c166701");
  private static final UUID FILE_ID = UUID.fromString("2f980de8-3891-4f69-96b8-f95de4f1d679");
  private static final UUID DETAIL_ID = UUID.fromString("062817d0-849b-4a81-805b-f405ea56bc93");
  private static final UUID SECOND_FILE_ID = UUID.fromString("73cd40a7-c46e-4616-bdf4-3c156cb62fd2");
  private static final UUID SECOND_DETAIL_ID = UUID.fromString("adf388f0-9783-4f8d-bce5-cdca6176d310");
  private static final String DISCARD_NAME = "organizations.errors.csv";
  private static final String CONTENT = "logicalKey;error\nkey-1;Invalid row\n";

  @Mock private MigrationExecutionRepository migrationRepositoryMock;
  @Mock private MigrationFileExecutionRepository fileRepositoryMock;
  @Mock private MigrationFileExecutionDetailRepository detailRepositoryMock;
  @Mock private PuMigrationService puMigrationServiceMock;

  @TempDir private Path sharedFolder;

  private MigrationDiscardFileService service;

  @BeforeEach
  void setUp() {
    service = service(new ZipFileService(10, 4096, 100));
  }

  @AfterEach
  void verifyMocks() {
    verifyNoMoreInteractions(migrationRepositoryMock, fileRepositoryMock, detailRepositoryMock,
      puMigrationServiceMock);
  }

  @Test
  void givenDiscardOutcomeWhenDownloadDiscardFilesThenStoresFilesForLaterRetrieval() throws IOException {
    MigrationFileExecution file = file(FILE_ID, MigrationFileType.ORGANIZATIONS, 42L);
    MigrationFileExecutionDetail detail = detail(DETAIL_ID, FILE_ID, "ipa1", DISCARD_NAME);
    givenSource(List.of(file), List.of(detail));
    when(detailRepositoryMock.findAllByMigrationFileExecutionId(FILE_ID)).thenReturn(List.of(detail));
    when(puMigrationServiceMock.getMigrationErrors(42L)).thenReturn(archive(DISCARD_NAME, CONTENT));

    service.downloadDiscardFiles(file);
    List<DiscardFile> result = service.retrieveDiscardFiles(MIGRATION_ID);

    assertEquals(CONTENT, Files.readString(sharedFolder.resolve("discards").resolve(MIGRATION_ID.toString())
      .resolve("42").resolve(DISCARD_NAME), StandardCharsets.UTF_8));
    assertEquals(1, result.size());
    assertDiscard(result.getFirst(), DETAIL_ID, "ipa1", MigrationFileType.ORGANIZATIONS, DISCARD_NAME, CONTENT);
    verify(detailRepositoryMock).findAllByMigrationFileExecutionId(FILE_ID);
    verifySourceLookups(FILE_ID);
    verify(puMigrationServiceMock).getMigrationErrors(42L);
  }

  @Test
  void givenStoredFilesWhenDownloadDiscardFilesThenReusesFilesAcrossServiceInstances() throws IOException {
    MigrationFileExecution file = file(FILE_ID, MigrationFileType.ORGANIZATIONS, 42L);
    when(detailRepositoryMock.findAllByMigrationFileExecutionId(FILE_ID))
      .thenReturn(List.of(detail(DETAIL_ID, FILE_ID, "ipa1", DISCARD_NAME)));
    when(puMigrationServiceMock.getMigrationErrors(42L)).thenReturn(archive(DISCARD_NAME, CONTENT));

    service.downloadDiscardFiles(file);
    service(new ZipFileService(10, 4096, 100)).downloadDiscardFiles(file);

    verify(detailRepositoryMock, times(2)).findAllByMigrationFileExecutionId(FILE_ID);
    verify(puMigrationServiceMock).getMigrationErrors(42L);
  }

  @Test
  void givenOutcomeWithoutDiscardsWhenDownloadDiscardFilesThenSkipsPuDownload() {
    MigrationFileExecution file = file(FILE_ID, MigrationFileType.ORGANIZATIONS, 42L);
    MigrationFileExecutionDetail detail = detail(DETAIL_ID, FILE_ID, "ipa1", null);
    detail.setNumCorrectlyImportedRows(detail.getNumTotalRows());
    when(detailRepositoryMock.findAllByMigrationFileExecutionId(FILE_ID)).thenReturn(List.of(detail));

    service.downloadDiscardFiles(file);

    verify(detailRepositoryMock).findAllByMigrationFileExecutionId(FILE_ID);
  }

  @Test
  void givenPartialStoredFilesWhenRetrieveDiscardFilesThenDownloadsCompleteSet() throws IOException {
    givenSource(List.of(file(FILE_ID, MigrationFileType.ORGANIZATIONS, 42L)),
      List.of(detail(DETAIL_ID, FILE_ID, "ipa1", DISCARD_NAME),
        detail(SECOND_DETAIL_ID, FILE_ID, "ipa2", "second.errors.csv")));
    Path directory = Files.createDirectories(sharedFolder.resolve("discards").resolve(MIGRATION_ID.toString()).resolve("42"));
    Files.writeString(directory.resolve(DISCARD_NAME), "old content", StandardCharsets.UTF_8);
    when(puMigrationServiceMock.getMigrationErrors(42L))
      .thenReturn(archive(DISCARD_NAME, CONTENT, "second.errors.csv", "second content"));

    List<DiscardFile> result = service.retrieveDiscardFiles(MIGRATION_ID);

    assertEquals(2, result.size());
    assertDiscard(result.getFirst(), DETAIL_ID, "ipa1", MigrationFileType.ORGANIZATIONS, DISCARD_NAME, CONTENT);
    assertDiscard(result.getLast(), SECOND_DETAIL_ID, "ipa2", MigrationFileType.ORGANIZATIONS,
      "second.errors.csv", "second content");
    verifySourceLookups(FILE_ID);
    verify(puMigrationServiceMock).getMigrationErrors(42L);
  }

  @Test
  void givenMultipleDiscardDetailsWhenRetrieveDiscardFilesThenDownloadsOnceAndPreservesAssociations() throws IOException {
    MigrationFileExecution file = file(FILE_ID, MigrationFileType.ORGANIZATIONS, 42L);
    MigrationFileExecutionDetail first = detail(DETAIL_ID, FILE_ID, "ipa1", DISCARD_NAME);
    MigrationFileExecutionDetail second = detail(SECOND_DETAIL_ID, FILE_ID, "ipa2", "second.errors.csv");
    givenSource(List.of(file), List.of(first, second));
    when(puMigrationServiceMock.getMigrationErrors(42L)).thenReturn(
      archive(DISCARD_NAME, CONTENT, "second.errors.csv", "second content"));

    List<DiscardFile> result = service.retrieveDiscardFiles(MIGRATION_ID);

    assertEquals(2, result.size());
    assertDiscard(result.getFirst(), DETAIL_ID, "ipa1", MigrationFileType.ORGANIZATIONS, DISCARD_NAME, CONTENT);
    assertDiscard(result.getLast(), SECOND_DETAIL_ID, "ipa2", MigrationFileType.ORGANIZATIONS,
      "second.errors.csv", "second content");
    assertEquals(MigrationFileExecutionStatus.WARNING, file.getStatus());
    assertEquals(MigrationFileExecutionDetailStatus.PARTIAL, first.getStatus());
    assertEquals(DISCARD_NAME, first.getDiscardFileName());
    assertEquals(2L, first.getNumTotalRows());
    assertEquals(1L, first.getNumCorrectlyImportedRows());
    verifySourceLookups(FILE_ID);
    verify(puMigrationServiceMock).getMigrationErrors(42L);
  }

  @ParameterizedTest
  @ValueSource(strings = {"ORGANIZATIONS", "DEBT_POSITIONS"})
  void givenSameDiscardNameOnDistinctUploadsWhenRetrieveDiscardFilesThenKeepsFilesSeparate(String secondType)
    throws IOException {
    MigrationFileType fileType = MigrationFileType.valueOf(secondType);
    givenSource(List.of(file(FILE_ID, MigrationFileType.ORGANIZATIONS, 42L),
        file(SECOND_FILE_ID, fileType, 43L)),
      List.of(detail(DETAIL_ID, FILE_ID, "ipa1", DISCARD_NAME),
        detail(SECOND_DETAIL_ID, SECOND_FILE_ID, "ipa2", DISCARD_NAME)));
    when(puMigrationServiceMock.getMigrationErrors(42L)).thenReturn(archive(DISCARD_NAME, CONTENT));
    when(puMigrationServiceMock.getMigrationErrors(43L)).thenReturn(archive(DISCARD_NAME, "second content"));

    List<DiscardFile> result = service.retrieveDiscardFiles(MIGRATION_ID);

    assertEquals(2, result.size());
    assertDiscard(result.getFirst(), DETAIL_ID, "ipa1", MigrationFileType.ORGANIZATIONS, DISCARD_NAME, CONTENT);
    assertDiscard(result.getLast(), SECOND_DETAIL_ID, "ipa2", fileType, DISCARD_NAME, "second content");
    verifySourceLookups(FILE_ID, SECOND_FILE_ID);
    verify(puMigrationServiceMock).getMigrationErrors(42L);
    verify(puMigrationServiceMock).getMigrationErrors(43L);
  }

  @ParameterizedTest
  @EnumSource(value = MigrationFileExecutionDetailStatus.class, names = {"PARTIAL", "FAILED", "COMPLETED"})
  void givenDiscardReferenceWhenRetrieveDiscardFilesThenDoesNotInferRejectsFromDetailStatus(
    MigrationFileExecutionDetailStatus status
  ) throws IOException {
    MigrationFileExecutionDetail detail = detail(DETAIL_ID, FILE_ID, "ipa1", DISCARD_NAME);
    detail.setStatus(status);
    detail.setNumTotalRows(null);
    detail.setNumCorrectlyImportedRows(null);
    givenSource(List.of(file(FILE_ID, MigrationFileType.ORGANIZATIONS, 42L)), List.of(detail));
    when(puMigrationServiceMock.getMigrationErrors(42L)).thenReturn(archive(DISCARD_NAME, CONTENT));

    List<DiscardFile> result = service.retrieveDiscardFiles(MIGRATION_ID);

    assertEquals(1, result.size());
    assertDiscard(result.getFirst(), DETAIL_ID, "ipa1", MigrationFileType.ORGANIZATIONS, DISCARD_NAME, CONTENT);
    verifySourceLookups(FILE_ID);
    verify(puMigrationServiceMock).getMigrationErrors(42L);
  }

  @Test
  void givenMissingMigrationIdWhenRetrieveDiscardFilesThenRejectsBeforeLookup() {
    InvalidValueException failure = assertThrows(InvalidValueException.class,
      () -> service.retrieveDiscardFiles(null));

    assertEquals("INVALID_MIGRATION_REQUEST", failure.getCode());
  }

  @Test
  void givenUnknownMigrationWhenRetrieveDiscardFilesThenFailsBeforeDownloading() {
    when(migrationRepositoryMock.existsById(MIGRATION_ID)).thenReturn(false);

    NotFoundException failure = assertThrows(NotFoundException.class, () -> service.retrieveDiscardFiles(MIGRATION_ID));

    assertEquals("MIGRATION_NOT_FOUND", failure.getCode());
    verify(migrationRepositoryMock).existsById(MIGRATION_ID);
  }

  @Test
  void givenMigrationWithoutFilesWhenRetrieveDiscardFilesThenReportsNoDiscards() {
    when(migrationRepositoryMock.existsById(MIGRATION_ID)).thenReturn(true);
    when(fileRepositoryMock.findAllByMigrationIdOrderByCreationDateAscIdAsc(MIGRATION_ID)).thenReturn(List.of());

    NotFoundException failure = assertThrows(NotFoundException.class, () -> service.retrieveDiscardFiles(MIGRATION_ID));

    assertEquals("MIGRATION_DISCARD_FILES_NOT_FOUND", failure.getCode());
    verify(migrationRepositoryMock).existsById(MIGRATION_ID);
    verify(fileRepositoryMock).findAllByMigrationIdOrderByCreationDateAscIdAsc(MIGRATION_ID);
  }

  @Test
  void givenMigrationWithoutDetailsWhenRetrieveDiscardFilesThenReportsNoDiscards() {
    givenSource(List.of(file(FILE_ID, MigrationFileType.ORGANIZATIONS, 42L)), List.of());

    NotFoundException failure = assertThrows(NotFoundException.class, () -> service.retrieveDiscardFiles(MIGRATION_ID));

    assertEquals("MIGRATION_DISCARD_FILES_NOT_FOUND", failure.getCode());
    verifySourceLookups(FILE_ID);
  }

  @ParameterizedTest
  @NullAndEmptySource
  @ValueSource(strings = {" "})
  void givenDetailsWithoutRejectsWhenRetrieveDiscardFilesThenReportsNoDiscards(String discardName) {
    MigrationFileExecutionDetail detail = detail(DETAIL_ID, FILE_ID, "ipa1", discardName);
    detail.setNumCorrectlyImportedRows(detail.getNumTotalRows());
    givenSource(List.of(file(FILE_ID, MigrationFileType.ORGANIZATIONS, 42L)), List.of(detail));

    NotFoundException failure = assertThrows(NotFoundException.class, () -> service.retrieveDiscardFiles(MIGRATION_ID));

    assertEquals("MIGRATION_DISCARD_FILES_NOT_FOUND", failure.getCode());
    verifySourceLookups(FILE_ID);
  }

  @ParameterizedTest
  @NullAndEmptySource
  @ValueSource(strings = {" "})
  void givenRejectedRowsWithoutDiscardNameWhenRetrieveDiscardFilesThenRejectsReference(String discardName) {
    givenSource(List.of(file(FILE_ID, MigrationFileType.ORGANIZATIONS, 42L)),
      List.of(detail(DETAIL_ID, FILE_ID, "ipa1", discardName)));

    InvalidValueException failure = assertThrows(InvalidValueException.class,
      () -> service.retrieveDiscardFiles(MIGRATION_ID));

    assertEquals("MIGRATION_DISCARD_FILE_INVALID_REFERENCE", failure.getCode());
    assertTrue(failure.getMessage().contains(DETAIL_ID.toString()));
    verifySourceLookups(FILE_ID);
  }

  @ParameterizedTest
  @NullAndEmptySource
  @ValueSource(strings = {" "})
  void givenMissingIpaWhenRetrieveDiscardFilesThenRejectsBeforeDownloading(String ipaCode) {
    givenSource(List.of(file(FILE_ID, MigrationFileType.ORGANIZATIONS, 42L)),
      List.of(detail(DETAIL_ID, FILE_ID, ipaCode, DISCARD_NAME)));

    InvalidValueException failure = assertThrows(InvalidValueException.class,
      () -> service.retrieveDiscardFiles(MIGRATION_ID));

    assertEquals("MIGRATION_DISCARD_FILE_INVALID_REFERENCE", failure.getCode());
    assertTrue(failure.getMessage().contains("Missing IPA"));
    verifySourceLookups(FILE_ID);
  }

  @ParameterizedTest
  @MethodSource("invalidUploadIds")
  void givenInvalidUploadIdWhenRetrieveDiscardFilesThenRejectsBeforeDownloading(Long uploadId) {
    givenSource(List.of(file(FILE_ID, MigrationFileType.ORGANIZATIONS, uploadId)),
      List.of(detail(DETAIL_ID, FILE_ID, "ipa1", DISCARD_NAME)));

    InvalidValueException failure = assertThrows(InvalidValueException.class,
      () -> service.retrieveDiscardFiles(MIGRATION_ID));

    assertEquals("MIGRATION_DISCARD_FILE_INVALID_REFERENCE", failure.getCode());
    assertTrue(failure.getMessage().contains("Missing positive uploadId"));
    verifySourceLookups(FILE_ID);
  }

  @Test
  void givenAmbiguousDiscardNamesWhenRetrieveDiscardFilesThenRejectsBeforeDownloading() {
    givenSource(List.of(file(FILE_ID, MigrationFileType.ORGANIZATIONS, 42L)),
      List.of(detail(DETAIL_ID, FILE_ID, "ipa1", DISCARD_NAME),
        detail(SECOND_DETAIL_ID, FILE_ID, "ipa2", DISCARD_NAME)));

    InvalidValueException failure = assertThrows(InvalidValueException.class,
      () -> service.retrieveDiscardFiles(MIGRATION_ID));

    assertEquals("MIGRATION_DISCARD_FILE_INVALID_REFERENCE", failure.getCode());
    assertTrue(failure.getMessage().contains("Ambiguous"));
    verifySourceLookups(FILE_ID);
  }

  @Test
  void givenNoContentFromPuWhenRetrieveDiscardFilesThenReportsMissingArchive() {
    givenDiscardSource();
    when(puMigrationServiceMock.getMigrationErrors(42L)).thenReturn(null);

    NotFoundException failure = assertThrows(NotFoundException.class, () -> service.retrieveDiscardFiles(MIGRATION_ID));

    assertEquals("MIGRATION_DISCARD_FILES_NOT_FOUND", failure.getCode());
    verifySourceLookups(FILE_ID);
    verify(puMigrationServiceMock).getMigrationErrors(42L);
  }

  @Test
  void givenArchiveWithoutExpectedFileWhenRetrieveDiscardFilesThenFailsWithoutPartialResult() throws IOException {
    givenDiscardSource();
    when(puMigrationServiceMock.getMigrationErrors(42L)).thenReturn(archive("another.errors.csv", CONTENT));

    NotFoundException failure = assertThrows(NotFoundException.class, () -> service.retrieveDiscardFiles(MIGRATION_ID));

    assertEquals("MIGRATION_DISCARD_FILE_NOT_FOUND", failure.getCode());
    assertTrue(failure.getMessage().contains(DISCARD_NAME));
    assertTrue(failure.getMessage().contains(DETAIL_ID.toString()));
    verifySourceLookups(FILE_ID);
    verify(puMigrationServiceMock).getMigrationErrors(42L);
  }

  @Test
  void givenUnreferencedDiscardFileWhenRetrieveDiscardFilesThenFailsInsteadOfIgnoringIt() throws IOException {
    givenDiscardSource();
    when(puMigrationServiceMock.getMigrationErrors(42L))
      .thenReturn(archive(DISCARD_NAME, CONTENT, "unknown.errors.csv", CONTENT));

    InvalidValueException failure = assertThrows(InvalidValueException.class,
      () -> service.retrieveDiscardFiles(MIGRATION_ID));

    assertEquals("MIGRATION_DISCARD_FILE_INVALID_REFERENCE", failure.getCode());
    assertTrue(failure.getMessage().contains("unreferenced"));
    assertFalse(Files.exists(sharedFolder.resolve("discards")));
    verifySourceLookups(FILE_ID);
    verify(puMigrationServiceMock).getMigrationErrors(42L);
  }

  @ParameterizedTest
  @ValueSource(strings = {"", "not a ZIP"})
  void givenInvalidArchiveWhenRetrieveDiscardFilesThenReportsInvalidFile(String content) {
    givenDiscardSource();
    when(puMigrationServiceMock.getMigrationErrors(42L))
      .thenReturn(new ByteArrayResource(content.getBytes(StandardCharsets.UTF_8)));

    InvalidFileException failure = assertThrows(InvalidFileException.class,
      () -> service.retrieveDiscardFiles(MIGRATION_ID));

    assertEquals("INVALID_FILE", failure.getCode());
    assertFalse(Files.exists(sharedFolder.resolve("discards")));
    verifySourceLookups(FILE_ID);
    verify(puMigrationServiceMock).getMigrationErrors(42L);
  }

  @ParameterizedTest
  @MethodSource("archiveLimits")
  void givenArchiveExceedingLimitsWhenRetrieveDiscardFilesThenRejectsArchive(
    int maxEntries, long maxSize, double maxRatio, String message
  ) throws IOException {
    givenDiscardSource();
    when(puMigrationServiceMock.getMigrationErrors(42L)).thenReturn(archive(DISCARD_NAME, CONTENT));
    MigrationDiscardFileService limitedService = service(new ZipFileService(maxEntries, maxSize, maxRatio));

    InvalidFileException failure = assertThrows(InvalidFileException.class,
      () -> limitedService.retrieveDiscardFiles(MIGRATION_ID));

    assertTrue(failure.getMessage().contains(message));
    verifySourceLookups(FILE_ID);
    verify(puMigrationServiceMock).getMigrationErrors(42L);
  }

  @Test
  void givenArchiveExactlyAtLimitsWhenRetrieveDiscardFilesThenAcceptsArchive() throws IOException {
    givenDiscardSource();
    when(puMigrationServiceMock.getMigrationErrors(42L)).thenReturn(archive(DISCARD_NAME, CONTENT));
    MigrationDiscardFileService limitedService =
      service(new ZipFileService(1, CONTENT.getBytes(StandardCharsets.UTF_8).length, 100));

    List<DiscardFile> result = limitedService.retrieveDiscardFiles(MIGRATION_ID);

    assertEquals(1, result.size());
    assertDiscard(result.getFirst(), DETAIL_ID, "ipa1", MigrationFileType.ORGANIZATIONS, DISCARD_NAME, CONTENT);
    verifySourceLookups(FILE_ID);
    verify(puMigrationServiceMock).getMigrationErrors(42L);
  }

  @Test
  void givenUnsafeEntryWhenRetrieveDiscardFilesThenRejectsArchive() throws IOException {
    givenDiscardSource();
    when(puMigrationServiceMock.getMigrationErrors(42L)).thenReturn(archive("../errors.csv", CONTENT));

    assertThrows(InvalidFileException.class, () -> service.retrieveDiscardFiles(MIGRATION_ID));

    verifySourceLookups(FILE_ID);
    verify(puMigrationServiceMock).getMigrationErrors(42L);
  }

  @Test
  void givenDuplicateArchiveEntriesWhenRetrieveDiscardFilesThenRejectsInsteadOfOverwriting() throws IOException {
    givenDiscardSource();
    Resource distinctNames = archive("a.csv", CONTENT, "b.csv", CONTENT);
    // ZipOutputStream rejects duplicate names; replace an equal-length name after creating the archive.
    byte[] duplicateNames = new String(distinctNames.getContentAsByteArray(), StandardCharsets.ISO_8859_1)
      .replace("b.csv", "a.csv").getBytes(StandardCharsets.ISO_8859_1);
    when(puMigrationServiceMock.getMigrationErrors(42L)).thenReturn(new ByteArrayResource(duplicateNames));

    InvalidFileException failure = assertThrows(InvalidFileException.class,
      () -> service.retrieveDiscardFiles(MIGRATION_ID));

    assertEquals("Duplicate ZIP entry: a.csv", failure.getMessage());
    verifySourceLookups(FILE_ID);
    verify(puMigrationServiceMock).getMigrationErrors(42L);
  }

  @Test
  void givenDirectoryWithDataExceedingLimitWhenRetrieveDiscardFilesThenRejectsArchive() throws IOException {
    givenDiscardSource();
    when(puMigrationServiceMock.getMigrationErrors(42L)).thenReturn(archive("folder/", CONTENT));
    MigrationDiscardFileService limitedService = service(new ZipFileService(10, 1, 100));

    InvalidFileException failure = assertThrows(InvalidFileException.class,
      () -> limitedService.retrieveDiscardFiles(MIGRATION_ID));

    assertTrue(failure.getMessage().contains("uncompressed size"));
    verifySourceLookups(FILE_ID);
    verify(puMigrationServiceMock).getMigrationErrors(42L);
  }

  @Test
  void givenDirectoriesAndDiscardFilesWhenRetrieveDiscardFilesThenReturnsOnlyDiscardFiles() throws IOException {
    givenDiscardSource();
    when(puMigrationServiceMock.getMigrationErrors(42L)).thenReturn(archive(
      "folder/", "", DISCARD_NAME, CONTENT));

    List<DiscardFile> result = service.retrieveDiscardFiles(MIGRATION_ID);

    assertEquals(1, result.size());
    assertDiscard(result.getFirst(), DETAIL_ID, "ipa1", MigrationFileType.ORGANIZATIONS, DISCARD_NAME, CONTENT);
    verifySourceLookups(FILE_ID);
    verify(puMigrationServiceMock).getMigrationErrors(42L);
  }

  @Test
  void givenOnlyDirectoriesWhenRetrieveDiscardFilesThenReportsNoFiles() throws IOException {
    givenDiscardSource();
    when(puMigrationServiceMock.getMigrationErrors(42L))
      .thenReturn(archive("folder/", ""));

    InvalidFileException failure = assertThrows(InvalidFileException.class,
      () -> service.retrieveDiscardFiles(MIGRATION_ID));

    assertEquals("ZIP archive does not contain any files", failure.getMessage());
    verifySourceLookups(FILE_ID);
    verify(puMigrationServiceMock).getMigrationErrors(42L);
  }

  @Test
  void givenEmptyEntryNameWhenRetrieveDiscardFilesThenRejectsArchive() throws IOException {
    givenDiscardSource();
    when(puMigrationServiceMock.getMigrationErrors(42L)).thenReturn(archive("", CONTENT));

    InvalidFileException failure = assertThrows(InvalidFileException.class,
      () -> service.retrieveDiscardFiles(MIGRATION_ID));

    assertEquals("ZIP entry name must not be empty", failure.getMessage());
    verifySourceLookups(FILE_ID);
    verify(puMigrationServiceMock).getMigrationErrors(42L);
  }

  @Test
  void givenDownloadFailureWhenRetrieveDiscardFilesThenPropagatesOriginalFailure() {
    givenDiscardSource();
    ResourceAccessException cause = new ResourceAccessException("PU unavailable");
    when(puMigrationServiceMock.getMigrationErrors(42L)).thenThrow(cause);

    assertSame(cause, assertThrows(ResourceAccessException.class, () -> service.retrieveDiscardFiles(MIGRATION_ID)));

    verifySourceLookups(FILE_ID);
    verify(puMigrationServiceMock).getMigrationErrors(42L);
  }

  @Test
  void givenUnreadableArchiveWhenRetrieveDiscardFilesThenPreservesIoFailure() {
    givenDiscardSource();
    IOException cause = new IOException("Cannot read error archive");
    Resource unreadable = new AbstractResource() {
      @Override
      public String getDescription() {
        return "Unreadable PU archive";
      }

      @Override
      public InputStream getInputStream() throws IOException {
        throw cause;
      }
    };
    when(puMigrationServiceMock.getMigrationErrors(42L)).thenReturn(unreadable);

    InvalidFileException failure = assertThrows(InvalidFileException.class,
      () -> service.retrieveDiscardFiles(MIGRATION_ID));

    assertSame(cause, failure.getCause());
    verifySourceLookups(FILE_ID);
    verify(puMigrationServiceMock).getMigrationErrors(42L);
  }

  private MigrationDiscardFileService service(ZipFileService zipFileService) {
    return new MigrationDiscardFileService(migrationRepositoryMock, fileRepositoryMock, detailRepositoryMock,
      puMigrationServiceMock, zipFileService, new MigrationFileExecutionDetailMapper(),
      new MigrationToolkitSharedFolderService(
        new MigrationTransferProperties(new MigrationTransferProperties.Storage(sharedFolder.toString()))));
  }

  private void givenDiscardSource() {
    givenSource(List.of(file(FILE_ID, MigrationFileType.ORGANIZATIONS, 42L)),
      List.of(detail(DETAIL_ID, FILE_ID, "ipa1", DISCARD_NAME)));
  }

  private void givenSource(List<MigrationFileExecution> files, List<MigrationFileExecutionDetail> details) {
    when(migrationRepositoryMock.existsById(MIGRATION_ID)).thenReturn(true);
    when(fileRepositoryMock.findAllByMigrationIdOrderByCreationDateAscIdAsc(MIGRATION_ID)).thenReturn(files);
    when(detailRepositoryMock.findAllByMigrationFileExecutionIdIn(
      files.stream().map(MigrationFileExecution::getId).toList())).thenReturn(details);
  }

  private void verifySourceLookups(UUID... fileIds) {
    verify(migrationRepositoryMock).existsById(MIGRATION_ID);
    verify(fileRepositoryMock).findAllByMigrationIdOrderByCreationDateAscIdAsc(MIGRATION_ID);
    verify(detailRepositoryMock).findAllByMigrationFileExecutionIdIn(List.of(fileIds));
  }

  private MigrationFileExecution file(UUID id, MigrationFileType type, Long uploadId) {
    return MigrationFileExecution.builder().id(id).migrationId(MIGRATION_ID).fileType(type)
      .status(MigrationFileExecutionStatus.WARNING).uploadId(uploadId).build();
  }

  private MigrationFileExecutionDetail detail(UUID id, UUID fileId, String ipaCode, String discardName) {
    return MigrationFileExecutionDetail.builder().id(id).migrationFileExecutionId(fileId).ipaCode(ipaCode)
      .fileName("source.csv").discardFileName(discardName).status(MigrationFileExecutionDetailStatus.PARTIAL)
      .numTotalRows(2L).numCorrectlyImportedRows(1L).build();
  }

  private Resource archive(String... namesAndContents) throws IOException {
    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
      for (int index = 0; index < namesAndContents.length; index += 2) {
        zip.putNextEntry(new ZipEntry(namesAndContents[index]));
        zip.write(namesAndContents[index + 1].getBytes(StandardCharsets.UTF_8));
        zip.closeEntry();
      }
    }
    return new ByteArrayResource(bytes.toByteArray());
  }

  private void assertDiscard(DiscardFile file, UUID sourceDetailId, String ipaCode,
                             MigrationFileType fileType, String fileName, String content) throws IOException {
    assertEquals(sourceDetailId, file.sourceDetailId());
    assertEquals(ipaCode, file.ipaCode());
    assertEquals(fileType, file.fileType());
    assertEquals(fileName, file.fileName());
    assertArrayEquals(content.getBytes(StandardCharsets.UTF_8), file.content().getContentAsByteArray());
  }

  private static Stream<Arguments> invalidUploadIds() {
    return Stream.of(Arguments.of((Long) null), Arguments.of(0L), Arguments.of(-1L));
  }

  private static Stream<Arguments> archiveLimits() {
    return Stream.of(
      Arguments.of(0, 4096L, 100.0, "number of entries"),
      Arguments.of(10, 1L, 100.0, "uncompressed size"),
      Arguments.of(10, 4096L, 0.1, "compression ratio")
    );
  }
}
