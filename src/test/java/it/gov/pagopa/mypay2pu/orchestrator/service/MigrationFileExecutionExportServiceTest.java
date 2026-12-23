package it.gov.pagopa.mypay2pu.orchestrator.service;

import it.gov.pagopa.mypay2pu.extractor.dto.generated.ArchiveFile;
import it.gov.pagopa.mypay2pu.extractor.dto.generated.MigrationFileType;
import it.gov.pagopa.mypay2pu.orchestrator.dto.generated.MigrationFileExecutionStatus;
import it.gov.pagopa.mypay2pu.orchestrator.exception.ConflictException;
import it.gov.pagopa.mypay2pu.orchestrator.exception.InvalidValueException;
import it.gov.pagopa.mypay2pu.orchestrator.exception.NotFoundException;
import it.gov.pagopa.mypay2pu.orchestrator.model.MigrationFileExecution;
import it.gov.pagopa.mypay2pu.orchestrator.repository.MigrationFileExecutionRepository;
import it.gov.pagopa.mypay2pu.orchestrator.repository.MigrationFileExecutionDetailRepository;
import it.gov.pagopa.mypay2pu.orchestrator.service.mapper.MigrationFileExecutionDetailMapper;
import it.gov.pagopa.mypay2pu.orchestrator.model.MigrationFileExecutionDetail;
import it.gov.pagopa.mypay2pu.orchestrator.dto.generated.MigrationFileExecutionDetailStatus;
import it.gov.pagopa.mypay2pu.orchestrator.validation.MigrationFileExecutionExportValidator;
import java.time.LocalDateTime;
import java.time.Month;
import java.util.Optional;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class MigrationFileExecutionExportServiceTest {

  private static final UUID MIGRATION_ID = UUID.randomUUID();
  private static final UUID FILE_EXECUTION_ID = UUID.randomUUID();
  private static final MigrationFileType FILE_TYPE = MigrationFileType.ORGANIZATIONS;
  private static final LocalDateTime STARTED_AT = LocalDateTime.of(2026, Month.OCTOBER, 27, 16, 0);
  private static final LocalDateTime COMPLETED_AT = LocalDateTime.of(2026, Month.OCTOBER, 27, 16, 30);
  private static final List<ArchiveFile> ARCHIVES =
    List.of(new ArchiveFile("archive/organizations.zip", List.of("IPA_TEST_2-organizations.csv")));

  @Mock
  private MigrationFileExecutionRepository migrationFileExecutionRepositoryMock;
  @Mock
  private MigrationFileExecutionDetailRepository detailRepositoryMock;
  @Mock
  private MigrationFileExecutionDetailMapper detailMapperMock;

  private MigrationFileExecutionExportService service;

  @BeforeEach
  void setUp() {
    service = new MigrationFileExecutionExportService(
      migrationFileExecutionRepositoryMock, new MigrationFileExecutionExportValidator(),
      detailRepositoryMock, detailMapperMock
    );
  }

  @AfterEach
  void verifyMocks() {
    verifyNoMoreInteractions(
      migrationFileExecutionRepositoryMock, detailRepositoryMock, detailMapperMock
    );
  }

  @Test
  void givenExportedExecutionWhenMarkExportingThenRejectsRestartWithoutChangingResult() {
    MigrationFileExecution execution = newMigrationFileExecution(MigrationFileExecutionStatus.EXPORTED);
    execution.setExtractionId("extractor-123");
    execution.setFilePath("archive/organizations.zip");
    execution.setExtractionCompletedAt(COMPLETED_AT);
    when(migrationFileExecutionRepositoryMock.findById(FILE_EXECUTION_ID))
      .thenReturn(Optional.of(execution));

    assertThrows(ConflictException.class, () -> service.markExporting(FILE_EXECUTION_ID, STARTED_AT));

    assertEquals(MigrationFileExecutionStatus.EXPORTED, execution.getStatus());
    assertEquals("extractor-123", execution.getExtractionId());
    assertEquals("archive/organizations.zip", execution.getFilePath());
    assertEquals(COMPLETED_AT, execution.getExtractionCompletedAt());
    verify(migrationFileExecutionRepositoryMock).findById(FILE_EXECUTION_ID);
  }

  @Test
  void givenExportingExecutionWhenRecordExtractionAcceptedThenKeepsExportingStatus() {
    MigrationFileExecution execution = newMigrationFileExecution(MigrationFileExecutionStatus.EXPORTING);
    when(migrationFileExecutionRepositoryMock.findById(FILE_EXECUTION_ID))
      .thenReturn(Optional.of(execution));
    when(migrationFileExecutionRepositoryMock.save(execution)).thenReturn(execution);

    MigrationFileExecution result = service.recordExtractionAccepted(FILE_EXECUTION_ID, "extractor-123");

    assertEquals(MigrationFileExecutionStatus.EXPORTING, result.getStatus());
    assertEquals("extractor-123", result.getExtractionId());
    verify(migrationFileExecutionRepositoryMock).findById(FILE_EXECUTION_ID);
    verify(migrationFileExecutionRepositoryMock).save(execution);
  }

  @Test
  void givenNoFileExecutionWhenEnsurePendingThenCreatesPendingRow() {
    MigrationFileExecution pending = MigrationFileExecution.builder()
      .migrationId(MIGRATION_ID)
      .fileType(FILE_TYPE)
      .status(MigrationFileExecutionStatus.PENDING)
      .build();
    when(migrationFileExecutionRepositoryMock.findByMigrationIdAndFileType(MIGRATION_ID, FILE_TYPE))
      .thenReturn(Optional.empty());
    when(migrationFileExecutionRepositoryMock.save(pending)).thenReturn(pending);

    MigrationFileExecution result = service.ensurePending(MIGRATION_ID, FILE_TYPE);

    assertEquals(MIGRATION_ID, result.getMigrationId());
    assertEquals(FILE_TYPE, result.getFileType());
    assertEquals(MigrationFileExecutionStatus.PENDING, result.getStatus());
    verify(migrationFileExecutionRepositoryMock).findByMigrationIdAndFileType(MIGRATION_ID, FILE_TYPE);
    verify(migrationFileExecutionRepositoryMock).save(pending);
  }

  @Test
  void givenExistingFileExecutionWhenEnsurePendingThenReturnsExistingRow() {
    MigrationFileExecution existing = newMigrationFileExecution(MigrationFileExecutionStatus.EXPORTING);
    existing.setExtractionId("extractor-123");
    existing.setExtractionStartedAt(STARTED_AT);
    when(migrationFileExecutionRepositoryMock.findByMigrationIdAndFileType(MIGRATION_ID, FILE_TYPE))
      .thenReturn(Optional.of(existing));

    MigrationFileExecution result = service.ensurePending(MIGRATION_ID, FILE_TYPE);

    assertSame(existing, result);
    assertEquals(MigrationFileExecutionStatus.EXPORTING, result.getStatus());
    assertEquals("extractor-123", result.getExtractionId());
    assertEquals(STARTED_AT, result.getExtractionStartedAt());
    verify(migrationFileExecutionRepositoryMock).findByMigrationIdAndFileType(MIGRATION_ID, FILE_TYPE);
  }

  @Test
  void givenPendingFileExecutionWhenExportLifecycleCompletesThenPersistsEachTransition() {
    MigrationFileExecution execution = newMigrationFileExecution(MigrationFileExecutionStatus.PENDING);
    execution.setUploadId(42L);
    execution.setUploadErrorCode("UPLOAD_ERROR");
    execution.setUploadErrorMsg("Previous upload failure");
    execution.setUploadStartedAt(STARTED_AT);
    execution.setUploadCompletedAt(COMPLETED_AT);
    when(migrationFileExecutionRepositoryMock.findById(FILE_EXECUTION_ID))
      .thenReturn(Optional.of(execution));
    when(migrationFileExecutionRepositoryMock.save(execution)).thenReturn(execution);
    List<MigrationFileExecutionDetail> expectedDetails = List.of(MigrationFileExecutionDetail.builder()
      .migrationFileExecutionId(execution.getId())
      .fileName("IPA_TEST_2-organizations.csv")
      .ipaCode("IPA_TEST_2")
      .fileSize(0L)
      .status(MigrationFileExecutionDetailStatus.EXPORTED)
      .build());
    when(detailMapperMock.toMigrationFileExecutionDetails(execution.getId(), ARCHIVES))
      .thenReturn(expectedDetails);

    MigrationFileExecution exporting = service.markExporting(FILE_EXECUTION_ID, STARTED_AT);
    MigrationFileExecution accepted = service.recordExtractionAccepted(FILE_EXECUTION_ID, "extractor-123");
    MigrationFileExecution exported = service.markExported(
      FILE_EXECUTION_ID, ARCHIVES, COMPLETED_AT, null
    );

    assertSame(execution, exporting);
    assertSame(execution, accepted);
    assertSame(execution, exported);
    assertEquals(MigrationFileExecutionStatus.EXPORTED, exported.getStatus());
    assertEquals("extractor-123", exported.getExtractionId());
    assertEquals("archive/organizations.zip", exported.getFilePath());
    assertEquals(STARTED_AT, exported.getExtractionStartedAt());
    assertEquals(COMPLETED_AT, exported.getExtractionCompletedAt());
    assertEquals(42L, exported.getUploadId());
    assertEquals("UPLOAD_ERROR", exported.getUploadErrorCode());
    assertEquals("Previous upload failure", exported.getUploadErrorMsg());
    assertEquals(STARTED_AT, exported.getUploadStartedAt());
    assertEquals(COMPLETED_AT, exported.getUploadCompletedAt());
    verify(migrationFileExecutionRepositoryMock, times(3)).findById(FILE_EXECUTION_ID);
    verify(migrationFileExecutionRepositoryMock, times(3)).save(execution);
    verify(detailMapperMock).toMigrationFileExecutionDetails(execution.getId(), ARCHIVES);
    verify(detailRepositoryMock).saveAll(expectedDetails);
  }

  @Test
  void givenPendingFileExecutionWithExtractionIdWhenMarkExportingThenRejectsTransition() {
    MigrationFileExecution execution = newMigrationFileExecution(MigrationFileExecutionStatus.PENDING);
    execution.setExtractionId("extractor-123");
    when(migrationFileExecutionRepositoryMock.findById(FILE_EXECUTION_ID))
      .thenReturn(Optional.of(execution));

    assertThrows(
      ConflictException.class,
      () -> service.markExporting(FILE_EXECUTION_ID, STARTED_AT)
    );
    verify(migrationFileExecutionRepositoryMock).findById(FILE_EXECUTION_ID);
  }

  @Test
  void givenExportingFileExecutionWhenRecordExtractionAcceptedThenKeepsSameExtractionId() {
    MigrationFileExecution execution = newMigrationFileExecution(MigrationFileExecutionStatus.EXPORTING);
    execution.setExtractionId("extractor-123");
    when(migrationFileExecutionRepositoryMock.findById(FILE_EXECUTION_ID))
      .thenReturn(Optional.of(execution));
    when(migrationFileExecutionRepositoryMock.save(execution)).thenReturn(execution);

    MigrationFileExecution result = service.recordExtractionAccepted(FILE_EXECUTION_ID, "extractor-123");

    assertSame(execution, result);
    assertEquals("extractor-123", result.getExtractionId());
    verify(migrationFileExecutionRepositoryMock).findById(FILE_EXECUTION_ID);
    verify(migrationFileExecutionRepositoryMock).save(execution);
  }

  @Test
  void givenExportingFileExecutionWithExtractionIdWhenRecordExtractionAcceptedThenRejectsDifferentId() {
    MigrationFileExecution execution = newMigrationFileExecution(MigrationFileExecutionStatus.EXPORTING);
    execution.setExtractionId("extractor-123");
    when(migrationFileExecutionRepositoryMock.findById(FILE_EXECUTION_ID))
      .thenReturn(Optional.of(execution));

    assertThrows(
      ConflictException.class,
      () -> service.recordExtractionAccepted(FILE_EXECUTION_ID, "extractor-456")
    );
    verify(migrationFileExecutionRepositoryMock).findById(FILE_EXECUTION_ID);
  }

  @Test
  void givenNullExtractionIdWhenRecordExtractionAcceptedThenRejectsBeforeRepositoryLookup() {
    assertThrows(
      InvalidValueException.class,
      () -> service.recordExtractionAccepted(FILE_EXECUTION_ID, null)
    );
  }

  @Test
  void givenExportedFileExecutionWithMatchingResultWhenMarkExportedThenKeepsExistingResult() {
    MigrationFileExecution execution = newMigrationFileExecution(MigrationFileExecutionStatus.EXPORTED);
    execution.setFilePath("archive/organizations.zip");
    execution.setExtractionCompletedAt(COMPLETED_AT);
    when(migrationFileExecutionRepositoryMock.findById(FILE_EXECUTION_ID))
      .thenReturn(Optional.of(execution));
    when(migrationFileExecutionRepositoryMock.save(execution)).thenReturn(execution);

    MigrationFileExecution result = service.markExported(
      FILE_EXECUTION_ID, ARCHIVES, COMPLETED_AT, null
    );

    assertSame(execution, result);
    assertEquals("archive/organizations.zip", result.getFilePath());
    assertEquals(COMPLETED_AT, result.getExtractionCompletedAt());
    verify(migrationFileExecutionRepositoryMock).findById(FILE_EXECUTION_ID);
    verify(migrationFileExecutionRepositoryMock).save(execution);
  }

  @Test
  void givenExportedFileExecutionWithDifferentFilePathWhenMarkExportedThenRejectsTransition() {
    MigrationFileExecution execution = newMigrationFileExecution(MigrationFileExecutionStatus.EXPORTED);
    execution.setFilePath("archive/previous.zip");
    execution.setExtractionCompletedAt(COMPLETED_AT);
    when(migrationFileExecutionRepositoryMock.findById(FILE_EXECUTION_ID))
      .thenReturn(Optional.of(execution));

    assertThrows(
      ConflictException.class,
      () -> service.markExported(FILE_EXECUTION_ID, ARCHIVES, COMPLETED_AT, null)
    );
    verify(migrationFileExecutionRepositoryMock).findById(FILE_EXECUTION_ID);
  }

  @Test
  void givenExportedFileExecutionWithDifferentCompletionTimeWhenMarkExportedThenRejectsTransition() {
    MigrationFileExecution execution = newMigrationFileExecution(MigrationFileExecutionStatus.EXPORTED);
    execution.setFilePath("archive/organizations.zip");
    execution.setExtractionCompletedAt(STARTED_AT);
    when(migrationFileExecutionRepositoryMock.findById(FILE_EXECUTION_ID))
      .thenReturn(Optional.of(execution));

    assertThrows(
      ConflictException.class,
      () -> service.markExported(FILE_EXECUTION_ID, ARCHIVES, COMPLETED_AT, null)
    );
    verify(migrationFileExecutionRepositoryMock).findById(FILE_EXECUTION_ID);
  }

  @Test
  void givenExportingFileExecutionWithoutExtractionIdWhenMarkExportedThenRejectsTransition() {
    MigrationFileExecution execution = newMigrationFileExecution(MigrationFileExecutionStatus.EXPORTING);
    when(migrationFileExecutionRepositoryMock.findById(FILE_EXECUTION_ID))
      .thenReturn(Optional.of(execution));
    when(detailMapperMock.toMigrationFileExecutionDetails(FILE_EXECUTION_ID, ARCHIVES))
      .thenReturn(List.of(MigrationFileExecutionDetail.builder().build()));

    assertThrows(
      ConflictException.class,
      () -> service.markExported(FILE_EXECUTION_ID, ARCHIVES, COMPLETED_AT, null)
    );
    verify(migrationFileExecutionRepositoryMock).findById(FILE_EXECUTION_ID);
  }

  @Test
  void givenExportingFileExecutionWithBlankExtractionIdWhenMarkExportedThenRejectsTransition() {
    MigrationFileExecution execution = newMigrationFileExecution(MigrationFileExecutionStatus.EXPORTING);
    execution.setExtractionId(" ");
    when(migrationFileExecutionRepositoryMock.findById(FILE_EXECUTION_ID))
      .thenReturn(Optional.of(execution));
    when(detailMapperMock.toMigrationFileExecutionDetails(FILE_EXECUTION_ID, ARCHIVES))
      .thenReturn(List.of(MigrationFileExecutionDetail.builder().build()));

    assertThrows(
      ConflictException.class,
      () -> service.markExported(FILE_EXECUTION_ID, ARCHIVES, COMPLETED_AT, null)
    );
    verify(migrationFileExecutionRepositoryMock).findById(FILE_EXECUTION_ID);
  }

  @Test
  void givenAcceptedExtractionWhenMarkExtractionFailedThenPersistsFailureDetails() {
    MigrationFileExecution execution = newMigrationFileExecution(MigrationFileExecutionStatus.EXPORTING);
    execution.setExtractionId("extractor-123");
    when(migrationFileExecutionRepositoryMock.findById(FILE_EXECUTION_ID))
      .thenReturn(Optional.of(execution));
    when(migrationFileExecutionRepositoryMock.save(execution)).thenReturn(execution);

    MigrationFileExecution result = service.markExtractionFailed(FILE_EXECUTION_ID, "EXTRACTOR_ERROR", "Extraction failed");

    assertEquals(MigrationFileExecutionStatus.FAILED, result.getStatus());
    assertEquals("EXTRACTOR_ERROR", result.getExtractionErrorCode());
    assertEquals("Extraction failed", result.getExtractionErrorMsg());
    verify(migrationFileExecutionRepositoryMock).findById(FILE_EXECUTION_ID);
    verify(migrationFileExecutionRepositoryMock).save(execution);
  }

  @Test
  void givenFailedFileExecutionWithMatchingErrorsWhenMarkExtractionFailedThenKeepsExistingFailure() {
    MigrationFileExecution execution = newMigrationFileExecution(MigrationFileExecutionStatus.FAILED);
    execution.setExtractionErrorCode("EXTRACTOR_ERROR");
    execution.setExtractionErrorMsg("Extraction failed");
    when(migrationFileExecutionRepositoryMock.findById(FILE_EXECUTION_ID))
      .thenReturn(Optional.of(execution));
    when(migrationFileExecutionRepositoryMock.save(execution)).thenReturn(execution);

    MigrationFileExecution result = service.markExtractionFailed(
      FILE_EXECUTION_ID, "EXTRACTOR_ERROR", "Extraction failed"
    );

    assertSame(execution, result);
    assertEquals(MigrationFileExecutionStatus.FAILED, result.getStatus());
    verify(migrationFileExecutionRepositoryMock).findById(FILE_EXECUTION_ID);
    verify(migrationFileExecutionRepositoryMock).save(execution);
  }

  @Test
  void givenPendingFileExecutionWhenMarkExtractionFailedThenPersistsFailureDetails() {
    MigrationFileExecution execution = newMigrationFileExecution(MigrationFileExecutionStatus.PENDING);
    when(migrationFileExecutionRepositoryMock.findById(FILE_EXECUTION_ID))
      .thenReturn(Optional.of(execution));
    when(migrationFileExecutionRepositoryMock.save(execution)).thenReturn(execution);

    MigrationFileExecution result = service.markExtractionFailed(
      FILE_EXECUTION_ID, "EXTRACTOR_ERROR", "Extraction failed"
    );

    assertEquals(MigrationFileExecutionStatus.FAILED, result.getStatus());
    assertEquals("EXTRACTOR_ERROR", result.getExtractionErrorCode());
    assertEquals("Extraction failed", result.getExtractionErrorMsg());
    verify(migrationFileExecutionRepositoryMock).findById(FILE_EXECUTION_ID);
    verify(migrationFileExecutionRepositoryMock).save(execution);
  }

  @Test
  void givenFailedFileExecutionWithDifferentErrorCodeWhenMarkExtractionFailedThenRejectsTransition() {
    MigrationFileExecution execution = newMigrationFileExecution(MigrationFileExecutionStatus.FAILED);
    execution.setExtractionErrorCode("PREVIOUS_ERROR");
    execution.setExtractionErrorMsg("Extraction failed");
    when(migrationFileExecutionRepositoryMock.findById(FILE_EXECUTION_ID))
      .thenReturn(Optional.of(execution));

    assertThrows(
      ConflictException.class,
      () -> service.markExtractionFailed(FILE_EXECUTION_ID, "EXTRACTOR_ERROR", "Extraction failed")
    );
    verify(migrationFileExecutionRepositoryMock).findById(FILE_EXECUTION_ID);
  }

  @Test
  void givenFailedFileExecutionWithDifferentErrorMessageWhenMarkExtractionFailedThenRejectsTransition() {
    MigrationFileExecution execution = newMigrationFileExecution(MigrationFileExecutionStatus.FAILED);
    execution.setExtractionErrorCode("EXTRACTOR_ERROR");
    execution.setExtractionErrorMsg("Previous message");
    when(migrationFileExecutionRepositoryMock.findById(FILE_EXECUTION_ID))
      .thenReturn(Optional.of(execution));

    assertThrows(
      ConflictException.class,
      () -> service.markExtractionFailed(FILE_EXECUTION_ID, "EXTRACTOR_ERROR", "Extraction failed")
    );
    verify(migrationFileExecutionRepositoryMock).findById(FILE_EXECUTION_ID);
  }

  @Test
  void givenExportedFileExecutionWhenMarkExtractionFailedThenRejectsInvalidTransition() {
    MigrationFileExecution execution = newMigrationFileExecution(MigrationFileExecutionStatus.EXPORTED);
    when(migrationFileExecutionRepositoryMock.findById(FILE_EXECUTION_ID))
      .thenReturn(Optional.of(execution));

    assertThrows(
      ConflictException.class,
      () -> service.markExtractionFailed(FILE_EXECUTION_ID, "EXTRACTOR_ERROR", "Extraction failed")
    );
    verify(migrationFileExecutionRepositoryMock).findById(FILE_EXECUTION_ID);
  }

  @Test
  void givenExportingFileExecutionWhenMarkExportingThenRejectsInvalidStatus() {
    MigrationFileExecution execution = newMigrationFileExecution(MigrationFileExecutionStatus.EXPORTING);
    when(migrationFileExecutionRepositoryMock.findById(FILE_EXECUTION_ID))
      .thenReturn(Optional.of(execution));

    assertThrows(
      ConflictException.class,
      () -> service.markExporting(FILE_EXECUTION_ID, STARTED_AT)
    );
    verify(migrationFileExecutionRepositoryMock).findById(FILE_EXECUTION_ID);
  }

  @Test
  void givenMissingFileExecutionWhenMarkExportingThenThrowsNotFoundException() {
    when(migrationFileExecutionRepositoryMock.findById(FILE_EXECUTION_ID))
      .thenReturn(Optional.empty());

    NotFoundException exception = assertThrows(
      NotFoundException.class,
      () -> service.markExporting(FILE_EXECUTION_ID, STARTED_AT)
    );
    assertEquals("MIGRATION_FILE_EXECUTION_NOT_FOUND", exception.getCode());
    verify(migrationFileExecutionRepositoryMock).findById(FILE_EXECUTION_ID);
  }

  @Test
  void givenBlankExtractionIdWhenRecordExtractionAcceptedThenRejectsBeforeRepositoryLookup() {
    assertThrows(
      InvalidValueException.class,
      () -> service.recordExtractionAccepted(FILE_EXECUTION_ID, " ")
    );
  }

  @Test
  void givenNullArchivesWhenMarkExportedThenRejectsBeforeRepositoryLookup() {
    InvalidValueException exception = assertThrows(
      InvalidValueException.class,
      () -> service.markExported(FILE_EXECUTION_ID, null, COMPLETED_AT, null)
    );

    assertEquals("EXTRACTOR_INVALID_FILE_DETAILS", exception.getCode());
  }

  @Test
  void givenNoMigrationArchivesWhenMarkExportedThenCompletesWithoutTransferDetails() {
    MigrationFileExecution execution = newMigrationFileExecution(MigrationFileExecutionStatus.EXPORTING);
    execution.setExtractionId("extractor-123");
    when(migrationFileExecutionRepositoryMock.findById(FILE_EXECUTION_ID))
      .thenReturn(Optional.of(execution));
    when(migrationFileExecutionRepositoryMock.save(execution)).thenReturn(execution);
    when(detailMapperMock.toMigrationFileExecutionDetails(FILE_EXECUTION_ID, List.of())).thenReturn(List.of());

    MigrationFileExecution result = service.markExported(FILE_EXECUTION_ID, List.of(), COMPLETED_AT, null);

    assertEquals(MigrationFileExecutionStatus.COMPLETED, result.getStatus());
    assertEquals("", result.getFilePath());
    assertEquals(COMPLETED_AT, result.getExtractionCompletedAt());
    verify(migrationFileExecutionRepositoryMock).findById(FILE_EXECUTION_ID);
    verify(migrationFileExecutionRepositoryMock).save(execution);
  }

  @Test
  void givenArchiveWithoutGeneratedFilesWhenMarkExportedThenCompletesWithoutTransferDetails() {
    MigrationFileExecution execution = newMigrationFileExecution(MigrationFileExecutionStatus.EXPORTING);
    execution.setExtractionId("extractor-123");
    when(migrationFileExecutionRepositoryMock.findById(FILE_EXECUTION_ID))
      .thenReturn(Optional.of(execution));
    when(migrationFileExecutionRepositoryMock.save(execution)).thenReturn(execution);
    ArchiveFile archiveWithoutFiles = new ArchiveFile("archive/organizations.zip", List.of());
    List<ArchiveFile> archives = List.of(archiveWithoutFiles);
    when(detailMapperMock.toMigrationFileExecutionDetails(FILE_EXECUTION_ID, archives)).thenReturn(List.of());

    MigrationFileExecution result = service.markExported(FILE_EXECUTION_ID, archives, COMPLETED_AT, null);

    assertEquals(MigrationFileExecutionStatus.COMPLETED, result.getStatus());
    assertEquals("archive/organizations.zip", result.getFilePath());
    assertEquals(COMPLETED_AT, result.getExtractionCompletedAt());
    verify(migrationFileExecutionRepositoryMock).findById(FILE_EXECUTION_ID);
    verify(detailMapperMock).toMigrationFileExecutionDetails(FILE_EXECUTION_ID, archives);
    verify(migrationFileExecutionRepositoryMock).save(execution);
  }

  @Test
  void givenOnlyErrorArchiveWhenMarkExportedThenCompletesWithoutTransferDetails() {
    MigrationFileExecution execution = newMigrationFileExecution(MigrationFileExecutionStatus.EXPORTING);
    execution.setExtractionId("extractor-123");
    when(migrationFileExecutionRepositoryMock.findById(FILE_EXECUTION_ID))
      .thenReturn(Optional.of(execution));
    when(migrationFileExecutionRepositoryMock.save(execution)).thenReturn(execution);
    List<ArchiveFile> errorArchives = List.of(new ArchiveFile("archive/organizations.errors.zip", List.of()));
    when(detailMapperMock.toMigrationFileExecutionDetails(FILE_EXECUTION_ID, errorArchives)).thenReturn(List.of());

    MigrationFileExecution result = service.markExported(FILE_EXECUTION_ID, errorArchives, COMPLETED_AT, null);

    assertEquals(MigrationFileExecutionStatus.COMPLETED, result.getStatus());
    assertEquals("archive/organizations.errors.zip", result.getFilePath());
    assertEquals(COMPLETED_AT, result.getExtractionCompletedAt());
    verify(migrationFileExecutionRepositoryMock).findById(FILE_EXECUTION_ID);
    verify(migrationFileExecutionRepositoryMock).save(execution);
  }

  @Test
  void givenDeclaredFilesWithoutArchiveAccessWhenMarkExportedThenPersistsDetailsWithZeroSize() {
    MigrationFileExecution execution = newMigrationFileExecution(MigrationFileExecutionStatus.EXPORTING);
    execution.setExtractionId("extractor-123");
    when(migrationFileExecutionRepositoryMock.findById(FILE_EXECUTION_ID))
      .thenReturn(Optional.of(execution));
    when(migrationFileExecutionRepositoryMock.save(execution)).thenReturn(execution);
    List<MigrationFileExecutionDetail> expectedDetails = List.of(MigrationFileExecutionDetail.builder()
      .migrationFileExecutionId(execution.getId())
      .fileName("IPA_TEST_2-organizations.csv")
      .ipaCode("IPA_TEST_2")
      .fileSize(0L)
      .status(MigrationFileExecutionDetailStatus.EXPORTED)
      .build());
    MigrationFileExecutionExportService exportService = new MigrationFileExecutionExportService(
      migrationFileExecutionRepositoryMock, new MigrationFileExecutionExportValidator(),
      detailRepositoryMock, new MigrationFileExecutionDetailMapper()
    );

    MigrationFileExecution result = exportService.markExported(FILE_EXECUTION_ID, ARCHIVES, COMPLETED_AT, null);

    assertEquals(MigrationFileExecutionStatus.EXPORTED, result.getStatus());
    assertEquals("archive/organizations.zip", result.getFilePath());
    assertEquals(COMPLETED_AT, result.getExtractionCompletedAt());
    verify(migrationFileExecutionRepositoryMock).findById(FILE_EXECUTION_ID);
    verify(detailRepositoryMock).saveAll(expectedDetails);
    verify(migrationFileExecutionRepositoryMock).save(execution);
  }

  @Test
  void givenInvalidFileMetadataWhenMarkExportedThenDoesNotPersistDetailsOrCompletion() {
    MigrationFileExecution execution = newMigrationFileExecution(MigrationFileExecutionStatus.EXPORTING);
    execution.setExtractionId("extractor-123");
    when(migrationFileExecutionRepositoryMock.findById(FILE_EXECUTION_ID))
      .thenReturn(Optional.of(execution));
    InvalidValueException failure = new InvalidValueException("EXTRACTOR_INVALID_FILE_DETAILS", "Invalid file metadata");
    when(detailMapperMock.toMigrationFileExecutionDetails(execution.getId(), ARCHIVES)).thenThrow(failure);

    InvalidValueException result = assertThrows(
      InvalidValueException.class,
      () -> service.markExported(FILE_EXECUTION_ID, ARCHIVES, COMPLETED_AT, null)
    );

    assertSame(failure, result);
    assertEquals(MigrationFileExecutionStatus.EXPORTING, execution.getStatus());
    verify(migrationFileExecutionRepositoryMock).findById(FILE_EXECUTION_ID);
    verify(detailMapperMock).toMigrationFileExecutionDetails(execution.getId(), ARCHIVES);
  }

  private MigrationFileExecution newMigrationFileExecution(MigrationFileExecutionStatus status) {
    return MigrationFileExecution.builder()
      .id(FILE_EXECUTION_ID)
      .migrationId(MIGRATION_ID)
      .fileType(FILE_TYPE)
      .status(status)
      .build();
  }

}
