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
import java.nio.file.StandardCopyOption;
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
import org.springframework.core.io.FileSystemResource;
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
    givenArchive(42L, archive(DISCARD_NAME, CONTENT));

    service.downloadDiscardFiles(file);
    List<DiscardFile> result = service.retrieveDiscardFiles(MIGRATION_ID);

    assertEquals(CONTENT, Files.readString(sharedFolder.resolve("discards").resolve(MIGRATION_ID.toString())
      .resolve("42").resolve(DISCARD_NAME), StandardCharsets.UTF_8));
    assertEquals(1, result.size());
    assertDiscard(result.getFirst(), DETAIL_ID, "ipa1", MigrationFileType.ORGANIZATIONS, DISCARD_NAME, CONTENT);
    verify(detailRepositoryMock).findAllByMigrationFileExecutionId(FILE_ID);
    verifySourceLookups(FILE_ID);
    verifyDownload(42L);
  }

  @Test
  void givenStoredFilesWhenDownloadDiscardFilesThenReusesFilesAcrossServiceInstances() throws IOException {
    MigrationFileExecution file = file(FILE_ID, MigrationFileType.ORGANIZATIONS, 42L);
    when(detailRepositoryMock.findAllByMigrationFileExecutionId(FILE_ID))
      .thenReturn(List.of(detail(DETAIL_ID, FILE_ID, "ipa1", DISCARD_NAME)));
    givenArchive(42L, archive(DISCARD_NAME, CONTENT));

    service.downloadDiscardFiles(file);
    service(new ZipFileService(10, 4096, 100)).downloadDiscardFiles(file);

    verify(detailRepositoryMock, times(2)).findAllByMigrationFileExecutionId(FILE_ID);
    verifyDownload(42L);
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
  void givenPartialStoredFilesWhenRetrieveDiscardFilesThenPreservesCachedFilesAndStoresMissingFiles() throws IOException {
    givenSource(List.of(file(FILE_ID, MigrationFileType.ORGANIZATIONS, 42L)),
      List.of(detail(DETAIL_ID, FILE_ID, "ipa1", DISCARD_NAME),
        detail(SECOND_DETAIL_ID, FILE_ID, "ipa2", "second.errors.csv")));
    Path directory = Files.createDirectories(sharedFolder.resolve("discards").resolve(MIGRATION_ID.toString()).resolve("42"));
    Files.writeString(directory.resolve(DISCARD_NAME), "old content", StandardCharsets.UTF_8);
    givenArchive(42L, archive(DISCARD_NAME, CONTENT, "second.errors.csv", "second content"));

    List<DiscardFile> result = service.retrieveDiscardFiles(MIGRATION_ID);

    assertEquals(2, result.size());
    assertDiscard(result.getFirst(), DETAIL_ID, "ipa1", MigrationFileType.ORGANIZATIONS, DISCARD_NAME, "old content");
    assertDiscard(result.getLast(), SECOND_DETAIL_ID, "ipa2", MigrationFileType.ORGANIZATIONS,
      "second.errors.csv", "second content");
    verifySourceLookups(FILE_ID);
    verifyDownload(42L);
  }

  @Test
  void givenMultipleDiscardDetailsWhenRetrieveDiscardFilesThenDownloadsOnceAndPreservesAssociations() throws IOException {
    MigrationFileExecution file = file(FILE_ID, MigrationFileType.ORGANIZATIONS, 42L);
    MigrationFileExecutionDetail first = detail(DETAIL_ID, FILE_ID, "ipa1", DISCARD_NAME);
    MigrationFileExecutionDetail second = detail(SECOND_DETAIL_ID, FILE_ID, "ipa2", "second.errors.csv");
    givenSource(List.of(file), List.of(first, second));
    givenArchive(42L, archive(DISCARD_NAME, CONTENT, "second.errors.csv", "second content"));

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
    verifyDownload(42L);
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
    givenArchive(42L, archive(DISCARD_NAME, CONTENT));
    givenArchive(43L, archive(DISCARD_NAME, "second content"));

    List<DiscardFile> result = service.retrieveDiscardFiles(MIGRATION_ID);

    assertEquals(2, result.size());
    assertDiscard(result.getFirst(), DETAIL_ID, "ipa1", MigrationFileType.ORGANIZATIONS, DISCARD_NAME, CONTENT);
    assertDiscard(result.getLast(), SECOND_DETAIL_ID, "ipa2", fileType, DISCARD_NAME, "second content");
    verifySourceLookups(FILE_ID, SECOND_FILE_ID);
    verifyDownload(42L);
    verifyDownload(43L);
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
    givenArchive(42L, archive(DISCARD_NAME, CONTENT));

    List<DiscardFile> result = service.retrieveDiscardFiles(MIGRATION_ID);

    assertEquals(1, result.size());
    assertDiscard(result.getFirst(), DETAIL_ID, "ipa1", MigrationFileType.ORGANIZATIONS, DISCARD_NAME, CONTENT);
    verifySourceLookups(FILE_ID);
    verifyDownload(42L);
  }

  @Test
  void givenMissingMigrationIdWhenRetrieveDiscardFilesThenReportsMigrationNotFoundAfterLookup() {
    NotFoundException failure = assertThrows(NotFoundException.class,
      () -> service.retrieveDiscardFiles(null));

    assertEquals("MIGRATION_NOT_FOUND", failure.getCode());
    verify(migrationRepositoryMock).existsById(null);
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

    assertTrue(service.retrieveDiscardFiles(MIGRATION_ID).isEmpty());
    verify(migrationRepositoryMock).existsById(MIGRATION_ID);
    verify(fileRepositoryMock).findAllByMigrationIdOrderByCreationDateAscIdAsc(MIGRATION_ID);
    verify(detailRepositoryMock).findAllByMigrationFileExecutionIdIn(List.of());
  }

  @Test
  void givenMigrationWithoutDetailsWhenRetrieveDiscardFilesThenReportsNoDiscards() {
    givenSource(List.of(file(FILE_ID, MigrationFileType.ORGANIZATIONS, 42L)), List.of());

    assertTrue(service.retrieveDiscardFiles(MIGRATION_ID).isEmpty());
    verifySourceLookups(FILE_ID);
  }

  @ParameterizedTest
  @NullAndEmptySource
  @ValueSource(strings = {" "})
  void givenDetailsWithoutRejectsWhenRetrieveDiscardFilesThenReportsNoDiscards(String discardName) {
    MigrationFileExecutionDetail detail = detail(DETAIL_ID, FILE_ID, "ipa1", discardName);
    detail.setNumCorrectlyImportedRows(detail.getNumTotalRows());
    givenSource(List.of(file(FILE_ID, MigrationFileType.ORGANIZATIONS, 42L)), List.of(detail));

    assertTrue(service.retrieveDiscardFiles(MIGRATION_ID).isEmpty());
    verifySourceLookups(FILE_ID);
  }

  @ParameterizedTest
  @NullAndEmptySource
  @ValueSource(strings = {" "})
  void givenRejectedRowsWithoutDiscardNameWhenRetrieveDiscardFilesThenReturnsEmptyList(String discardName) {
    givenSource(List.of(file(FILE_ID, MigrationFileType.ORGANIZATIONS, 42L)),
      List.of(detail(DETAIL_ID, FILE_ID, "ipa1", discardName)));

    assertTrue(service.retrieveDiscardFiles(MIGRATION_ID).isEmpty());
    verifySourceLookups(FILE_ID);
  }

  @ParameterizedTest
  @NullAndEmptySource
  @ValueSource(strings = {" "})
  void givenMissingIpaWhenRetrieveDiscardFilesThenDownloadsDiscardsWithoutChangingIpa(String ipaCode) throws IOException {
    givenSource(List.of(file(FILE_ID, MigrationFileType.ORGANIZATIONS, 42L)),
      List.of(detail(DETAIL_ID, FILE_ID, ipaCode, DISCARD_NAME)));

    givenArchive(42L, archive(DISCARD_NAME, CONTENT));

    List<DiscardFile> result = service.retrieveDiscardFiles(MIGRATION_ID);

    assertEquals(1, result.size());
    assertEquals(ipaCode, result.getFirst().ipaCode());
    verifySourceLookups(FILE_ID);
    verifyDownload(42L);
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
  void givenDuplicateDiscardNamesWhenRetrieveDiscardFilesThenDownloadsOnceAndPreservesDetailAssociations() throws IOException {
    givenSource(List.of(file(FILE_ID, MigrationFileType.ORGANIZATIONS, 42L)),
      List.of(detail(DETAIL_ID, FILE_ID, "ipa1", DISCARD_NAME),
        detail(SECOND_DETAIL_ID, FILE_ID, "ipa2", DISCARD_NAME)));

    givenArchive(42L, archive(DISCARD_NAME, CONTENT));

    List<DiscardFile> result = service.retrieveDiscardFiles(MIGRATION_ID);

    assertEquals(2, result.size());
    assertDiscard(result.getFirst(), DETAIL_ID, "ipa1", MigrationFileType.ORGANIZATIONS, DISCARD_NAME, CONTENT);
    assertDiscard(result.getLast(), SECOND_DETAIL_ID, "ipa2", MigrationFileType.ORGANIZATIONS, DISCARD_NAME, CONTENT);
    verifySourceLookups(FILE_ID);
    verifyDownload(42L);
  }

  @Test
  void givenNoContentFromPuWhenRetrieveDiscardFilesThenReturnsEmptyList() {
    givenDiscardSource();
    givenArchive(42L, null);

    assertTrue(service.retrieveDiscardFiles(MIGRATION_ID).isEmpty());
    verifySourceLookups(FILE_ID);
    verifyDownload(42L);
  }

  @Test
  void givenArchiveWithoutExpectedFileWhenRetrieveDiscardFilesThenReturnsEmptyList() throws IOException {
    givenDiscardSource();
    givenArchive(42L, archive("another.errors.csv", CONTENT));

    assertTrue(service.retrieveDiscardFiles(MIGRATION_ID).isEmpty());
    verifySourceLookups(FILE_ID);
    verifyDownload(42L);
  }

  @Test
  void givenUnreferencedDiscardFileWhenRetrieveDiscardFilesThenIgnoresItAndReturnsReferencedFiles() throws IOException {
    givenDiscardSource();
    givenArchive(42L, archive(DISCARD_NAME, CONTENT, "unknown.errors.csv", CONTENT));

    List<DiscardFile> result = service.retrieveDiscardFiles(MIGRATION_ID);

    assertEquals(1, result.size());
    assertDiscard(result.getFirst(), DETAIL_ID, "ipa1", MigrationFileType.ORGANIZATIONS, DISCARD_NAME, CONTENT);
    verifySourceLookups(FILE_ID);
    verifyDownload(42L);
  }

  @ParameterizedTest
  @ValueSource(strings = {"", "not a ZIP"})
  void givenInvalidArchiveWhenRetrieveDiscardFilesThenReportsInvalidFile(String content) {
    givenDiscardSource();
    givenArchive(42L, new ByteArrayResource(content.getBytes(StandardCharsets.UTF_8)));

    InvalidFileException failure = assertThrows(InvalidFileException.class,
      () -> service.retrieveDiscardFiles(MIGRATION_ID));

    assertEquals("INVALID_FILE", failure.getCode());
    assertFalse(Files.exists(sharedFolder.resolve("discards")));
    verifySourceLookups(FILE_ID);
    verifyDownload(42L);
  }

  @ParameterizedTest
  @MethodSource("archiveLimits")
  void givenArchiveExceedingLimitsWhenRetrieveDiscardFilesThenRejectsArchive(
    int maxEntries, long maxSize, double maxRatio, String message
  ) throws IOException {
    givenDiscardSource();
    givenArchive(42L, archive(DISCARD_NAME, CONTENT));
    MigrationDiscardFileService limitedService = service(new ZipFileService(maxEntries, maxSize, maxRatio));

    InvalidFileException failure = assertThrows(InvalidFileException.class,
      () -> limitedService.retrieveDiscardFiles(MIGRATION_ID));

    assertTrue(failure.getMessage().contains(message));
    verifySourceLookups(FILE_ID);
    verifyDownload(42L);
  }

  @Test
  void givenArchiveExactlyAtLimitsWhenRetrieveDiscardFilesThenAcceptsArchive() throws IOException {
    givenDiscardSource();
    givenArchive(42L, archive(DISCARD_NAME, CONTENT));
    MigrationDiscardFileService limitedService =
      service(new ZipFileService(1, CONTENT.getBytes(StandardCharsets.UTF_8).length, 100));

    List<DiscardFile> result = limitedService.retrieveDiscardFiles(MIGRATION_ID);

    assertEquals(1, result.size());
    assertDiscard(result.getFirst(), DETAIL_ID, "ipa1", MigrationFileType.ORGANIZATIONS, DISCARD_NAME, CONTENT);
    verifySourceLookups(FILE_ID);
    verifyDownload(42L);
  }

  @Test
  void givenUnsafeEntryWhenRetrieveDiscardFilesThenRejectsArchive() throws IOException {
    givenDiscardSource();
    givenArchive(42L, archive("../errors.csv", CONTENT));

    assertThrows(InvalidFileException.class, () -> service.retrieveDiscardFiles(MIGRATION_ID));

    verifySourceLookups(FILE_ID);
    verifyDownload(42L);
  }

  @Test
  void givenDuplicateArchiveEntriesWhenRetrieveDiscardFilesThenRejectsInsteadOfOverwriting() throws IOException {
    givenDiscardSource();
    Resource distinctNames = archive("a.csv", CONTENT, "b.csv", CONTENT);
    // ZipOutputStream rejects duplicate names; replace an equal-length name after creating the archive.
    byte[] duplicateNames = new String(distinctNames.getContentAsByteArray(), StandardCharsets.ISO_8859_1)
      .replace("b.csv", "a.csv").getBytes(StandardCharsets.ISO_8859_1);
    givenArchive(42L, new ByteArrayResource(duplicateNames));

    InvalidFileException failure = assertThrows(InvalidFileException.class,
      () -> service.retrieveDiscardFiles(MIGRATION_ID));

    assertEquals("Duplicate ZIP entry: a.csv", failure.getMessage());
    verifySourceLookups(FILE_ID);
    verifyDownload(42L);
  }

  @Test
  void givenDirectoryWithDataExceedingLimitWhenRetrieveDiscardFilesThenRejectsArchive() throws IOException {
    givenDiscardSource();
    givenArchive(42L, archive("folder/", CONTENT));
    MigrationDiscardFileService limitedService = service(new ZipFileService(10, 1, 100));

    InvalidFileException failure = assertThrows(InvalidFileException.class,
      () -> limitedService.retrieveDiscardFiles(MIGRATION_ID));

    assertTrue(failure.getMessage().contains("uncompressed size"));
    verifySourceLookups(FILE_ID);
    verifyDownload(42L);
  }

  @Test
  void givenDirectoriesAndDiscardFilesWhenRetrieveDiscardFilesThenReturnsOnlyDiscardFiles() throws IOException {
    givenDiscardSource();
    givenArchive(42L, archive("folder/", "", DISCARD_NAME, CONTENT));

    List<DiscardFile> result = service.retrieveDiscardFiles(MIGRATION_ID);

    assertEquals(1, result.size());
    assertDiscard(result.getFirst(), DETAIL_ID, "ipa1", MigrationFileType.ORGANIZATIONS, DISCARD_NAME, CONTENT);
    verifySourceLookups(FILE_ID);
    verifyDownload(42L);
  }

  @Test
  void givenOnlyDirectoriesWhenRetrieveDiscardFilesThenReportsNoFiles() throws IOException {
    givenDiscardSource();
    givenArchive(42L, archive("folder/", ""));

    InvalidFileException failure = assertThrows(InvalidFileException.class,
      () -> service.retrieveDiscardFiles(MIGRATION_ID));

    assertEquals("ZIP archive does not contain any files", failure.getMessage());
    verifySourceLookups(FILE_ID);
    verifyDownload(42L);
  }

  @Test
  void givenEmptyEntryNameWhenRetrieveDiscardFilesThenRejectsArchive() throws IOException {
    givenDiscardSource();
    givenArchive(42L, archive("", CONTENT));

    InvalidFileException failure = assertThrows(InvalidFileException.class,
      () -> service.retrieveDiscardFiles(MIGRATION_ID));

    assertEquals("ZIP entry name must not be empty", failure.getMessage());
    verifySourceLookups(FILE_ID);
    verifyDownload(42L);
  }

  @Test
  void givenDownloadFailureWhenRetrieveDiscardFilesThenPropagatesOriginalFailure() {
    givenDiscardSource();
    ResourceAccessException cause = new ResourceAccessException("PU unavailable");
    when(puMigrationServiceMock.downloadMigrationErrors(eq(42L), argThat(this::isArchiveTarget))).thenThrow(cause);

    assertSame(cause, assertThrows(ResourceAccessException.class, () -> service.retrieveDiscardFiles(MIGRATION_ID)));

    verifySourceLookups(FILE_ID);
    verifyDownload(42L);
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
    givenArchive(42L, unreadable);

    InvalidFileException failure = assertThrows(InvalidFileException.class,
      () -> service.retrieveDiscardFiles(MIGRATION_ID));

    assertSame(cause, failure.getCause());
    verifySourceLookups(FILE_ID);
    verifyDownload(42L);
  }

  private MigrationDiscardFileService service(ZipFileService zipFileService) {
    return new MigrationDiscardFileService(migrationRepositoryMock, fileRepositoryMock, detailRepositoryMock,
      puMigrationServiceMock, zipFileService, new MigrationFileExecutionDetailMapper(),
      new MigrationToolkitSharedFolderService(
        new MigrationTransferProperties(new MigrationTransferProperties.Storage(sharedFolder.toString()))));
  }

  private void givenArchive(Long uploadId, Resource archive) {
    when(puMigrationServiceMock.downloadMigrationErrors(eq(uploadId), argThat(this::isArchiveTarget)))
      .thenAnswer(invocation -> {
        if (archive == null) {
          return false;
        }
        Path target = invocation.getArgument(1);
        try (InputStream input = archive.getInputStream()) {
          Files.copy(input, target, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException failure) {
          throw new InvalidFileException("Cannot download discard archive", failure);
        }
        return true;
      });
  }

  @Test
  void givenPartiallyMissingArchiveWhenRetrieveDiscardFilesThenReturnsAvailableFileAndRemovesStaging()
    throws IOException {
    givenSource(List.of(file(FILE_ID, MigrationFileType.ORGANIZATIONS, 42L)),
      List.of(detail(DETAIL_ID, FILE_ID, "ipa1", DISCARD_NAME),
        detail(SECOND_DETAIL_ID, FILE_ID, "ipa2", "missing.csv")));
    givenArchive(42L, archive(DISCARD_NAME, CONTENT));

    List<DiscardFile> result = service.retrieveDiscardFiles(MIGRATION_ID);

    assertEquals(1, result.size());
    assertInstanceOf(FileSystemResource.class, result.getFirst().content());
    assertDiscard(result.getFirst(), DETAIL_ID, "ipa1", MigrationFileType.ORGANIZATIONS, DISCARD_NAME, CONTENT);
    assertNoStagingDirectories();
    verifySourceLookups(FILE_ID);
    verifyDownload(42L);
  }

  @Test
  void givenPartialCacheAndAbsentArchiveWhenRetrieveDiscardFilesThenPreservesAvailableContent() throws IOException {
    givenSource(List.of(file(FILE_ID, MigrationFileType.ORGANIZATIONS, 42L)),
      List.of(detail(DETAIL_ID, FILE_ID, "ipa1", DISCARD_NAME),
        detail(SECOND_DETAIL_ID, FILE_ID, "ipa2", "missing.csv")));
    Path directory = Files.createDirectories(sharedFolder.resolve("discards").resolve(MIGRATION_ID.toString()).resolve("42"));
    Files.writeString(directory.resolve(DISCARD_NAME), CONTENT, StandardCharsets.UTF_8);
    givenArchive(42L, null);

    List<DiscardFile> result = service.retrieveDiscardFiles(MIGRATION_ID);

    assertEquals(1, result.size());
    assertDiscard(result.getFirst(), DETAIL_ID, "ipa1", MigrationFileType.ORGANIZATIONS, DISCARD_NAME, CONTENT);
    assertNoStagingDirectories();
    verifySourceLookups(FILE_ID);
    verifyDownload(42L);
  }

  @Test
  void givenLateInvalidEntryWhenRetrieveDiscardFilesThenCleansStagingWithoutPublishingPartialArchive()
    throws IOException {
    givenDiscardSource();
    givenArchive(42L, archive(DISCARD_NAME, CONTENT, "../unsafe.csv", CONTENT));

    assertThrows(InvalidFileException.class, () -> service.retrieveDiscardFiles(MIGRATION_ID));

    assertFalse(Files.exists(sharedFolder.resolve("discards")));
    assertNoStagingDirectories();
    verifySourceLookups(FILE_ID);
    verifyDownload(42L);
  }

  private void assertNoStagingDirectories() throws IOException {
    try (Stream<Path> paths = Files.list(sharedFolder)) {
      assertTrue(paths.noneMatch(path -> path.getFileName().toString().startsWith("discard-")));
    }
  }

  private boolean isArchiveTarget(Path target) {
    return target != null && target.startsWith(sharedFolder)
      && target.getFileName().toString().equals("discards.zip");
  }

  private void verifyDownload(Long uploadId) {
    verify(puMigrationServiceMock).downloadMigrationErrors(eq(uploadId), argThat(this::isArchiveTarget));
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
