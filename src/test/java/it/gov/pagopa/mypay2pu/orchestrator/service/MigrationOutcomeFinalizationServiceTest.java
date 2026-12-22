package it.gov.pagopa.mypay2pu.orchestrator.service;

import it.gov.pagopa.mypay2pu.extractor.dto.generated.MigrationFileType;
import it.gov.pagopa.mypay2pu.orchestrator.dto.generated.MigrationFileExecutionDetailStatus;
import it.gov.pagopa.mypay2pu.orchestrator.dto.generated.MigrationFileExecutionStatus;
import it.gov.pagopa.mypay2pu.orchestrator.exception.InvalidValueException;
import it.gov.pagopa.mypay2pu.orchestrator.model.MigrationFileExecution;
import it.gov.pagopa.mypay2pu.orchestrator.model.MigrationFileExecutionDetail;
import it.gov.pagopa.mypay2pu.orchestrator.repository.MigrationFileExecutionDetailRepository;
import it.gov.pagopa.mypay2pu.orchestrator.repository.MigrationFileExecutionRepository;
import it.gov.pagopa.pu.migration.dto.generated.UploadsStatusEnum;
import java.time.LocalDateTime;
import java.time.Month;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class MigrationOutcomeFinalizationServiceTest {

  @Mock
  private MigrationFileExecutionRepository fileRepositoryMock;
  @Mock
  private MigrationFileExecutionDetailRepository detailRepositoryMock;

  private final UUID migrationId = UUID.randomUUID();
  private UUID fileExecutionId;
  private MigrationOutcomeFinalizationService service;

  @BeforeEach
  void setUp() {
    service = new MigrationOutcomeFinalizationService(fileRepositoryMock, detailRepositoryMock);
  }

  @AfterEach
  void verifyMocks() {
    verifyNoMoreInteractions(fileRepositoryMock, detailRepositoryMock);
  }

  @Test
  void givenPuUploadErrorAndWarningDetailsWhenFinalizeNodeThenKeepsWarningAndNormalizesUploadStatus() {
    MigrationFileExecution file = fileExecution();
    file.setUploadStatus(UploadsStatusEnum.ERROR);
    List<MigrationFileExecutionDetail> details = List.of(
      detail(MigrationFileExecutionDetailStatus.PARTIAL, 10L, 8L)
    );
    when(fileRepositoryMock.findAllByMigrationIdAndFileTypeOrderByCreationDateAscIdAsc(
      migrationId, MigrationFileType.ORGANIZATIONS)).thenReturn(List.of(file));
    when(detailRepositoryMock.findAllByMigrationFileExecutionId(file.getId())).thenReturn(details);
    when(fileRepositoryMock.saveAll(List.of(file))).thenReturn(List.of(file));

    List<MigrationFileExecution> result = service.finalizeNode(migrationId, MigrationFileType.ORGANIZATIONS);

    assertEquals(MigrationFileExecutionStatus.WARNING, result.get(0).getStatus());
    assertEquals(UploadsStatusEnum.COMPLETED, result.get(0).getUploadStatus());
    verify(fileRepositoryMock).findAllByMigrationIdAndFileTypeOrderByCreationDateAscIdAsc(
      migrationId, MigrationFileType.ORGANIZATIONS);
    verify(detailRepositoryMock).findAllByMigrationFileExecutionId(file.getId());
    verify(fileRepositoryMock).saveAll(List.of(file));
  }

  @Test
  void givenPuUploadErrorAndCompletedDetailsWhenFinalizeNodeThenMarksFileFailed() {
    MigrationFileExecution file = fileExecution();
    file.setUploadStatus(UploadsStatusEnum.ERROR);
    List<MigrationFileExecutionDetail> details = List.of(
      detail(MigrationFileExecutionDetailStatus.COMPLETED, 10L, 10L)
    );
    when(fileRepositoryMock.findAllByMigrationIdAndFileTypeOrderByCreationDateAscIdAsc(
      migrationId, MigrationFileType.ORGANIZATIONS)).thenReturn(List.of(file));
    when(detailRepositoryMock.findAllByMigrationFileExecutionId(file.getId())).thenReturn(details);
    when(fileRepositoryMock.saveAll(List.of(file))).thenReturn(List.of(file));

    List<MigrationFileExecution> result = service.finalizeNode(migrationId, MigrationFileType.ORGANIZATIONS);

    assertEquals(MigrationFileExecutionStatus.FAILED, result.get(0).getStatus());
    assertEquals(UploadsStatusEnum.ERROR, result.get(0).getUploadStatus());
    verify(fileRepositoryMock).findAllByMigrationIdAndFileTypeOrderByCreationDateAscIdAsc(
      migrationId, MigrationFileType.ORGANIZATIONS);
    verify(detailRepositoryMock).findAllByMigrationFileExecutionId(file.getId());
    verify(fileRepositoryMock).saveAll(List.of(file));
  }

  @Test
  void givenPuUploadErrorAndFullyRejectedDetailWhenFinalizeNodeThenFailsFileButCompletesUpload() {
    MigrationFileExecution file = fileExecution();
    file.setUploadStatus(UploadsStatusEnum.ERROR);
    List<MigrationFileExecutionDetail> details = List.of(
      detail(MigrationFileExecutionDetailStatus.COMPLETED, 1L, 1L),
      detail(MigrationFileExecutionDetailStatus.COMPLETED, 100L, 0L)
    );
    when(fileRepositoryMock.findAllByMigrationIdAndFileTypeOrderByCreationDateAscIdAsc(
      migrationId, MigrationFileType.ORGANIZATIONS)).thenReturn(List.of(file));
    when(detailRepositoryMock.findAllByMigrationFileExecutionId(file.getId())).thenReturn(details);
    when(fileRepositoryMock.saveAll(List.of(file))).thenReturn(List.of(file));

    List<MigrationFileExecution> result = service.finalizeNode(migrationId, MigrationFileType.ORGANIZATIONS);

    assertEquals(MigrationFileExecutionStatus.FAILED, result.get(0).getStatus());
    assertEquals(UploadsStatusEnum.COMPLETED, result.get(0).getUploadStatus());
    verify(fileRepositoryMock).findAllByMigrationIdAndFileTypeOrderByCreationDateAscIdAsc(
      migrationId, MigrationFileType.ORGANIZATIONS);
    verify(detailRepositoryMock).findAllByMigrationFileExecutionId(file.getId());
    verify(fileRepositoryMock).saveAll(List.of(file));
  }

  @Test
  void givenPartialDetailWithoutRejectedRowsWhenFinalizeNodeThenReturnsWarning() {
    MigrationFileExecution file = fileExecution();
    List<MigrationFileExecutionDetail> details = List.of(
      detail(MigrationFileExecutionDetailStatus.PARTIAL, 10L, 10L)
    );
    when(fileRepositoryMock.findAllByMigrationIdAndFileTypeOrderByCreationDateAscIdAsc(
      migrationId, MigrationFileType.ORGANIZATIONS)).thenReturn(List.of(file));
    when(detailRepositoryMock.findAllByMigrationFileExecutionId(file.getId())).thenReturn(details);
    when(fileRepositoryMock.saveAll(List.of(file))).thenReturn(List.of(file));

    List<MigrationFileExecution> result = service.finalizeNode(migrationId, MigrationFileType.ORGANIZATIONS);

    assertEquals(MigrationFileExecutionStatus.WARNING, result.get(0).getStatus());
    verify(fileRepositoryMock).findAllByMigrationIdAndFileTypeOrderByCreationDateAscIdAsc(
      migrationId, MigrationFileType.ORGANIZATIONS);
    verify(detailRepositoryMock).findAllByMigrationFileExecutionId(file.getId());
    verify(fileRepositoryMock).saveAll(List.of(file));
  }

  @Test
  void givenIncompleteDetailsWhenFinalizeNodeThenRejectsOutcome() {
    MigrationFileExecution file = fileExecution();
    List<MigrationFileExecutionDetail> details = List.of(
      detail(MigrationFileExecutionDetailStatus.WAITING_PU, null, null)
    );
    when(fileRepositoryMock.findAllByMigrationIdAndFileTypeOrderByCreationDateAscIdAsc(
      migrationId, MigrationFileType.ORGANIZATIONS)).thenReturn(List.of(file));
    when(detailRepositoryMock.findAllByMigrationFileExecutionId(file.getId())).thenReturn(details);

    InvalidValueException failure = assertThrows(
      InvalidValueException.class,
      () -> service.finalizeNode(migrationId, MigrationFileType.ORGANIZATIONS)
    );

    assertEquals("TRANSFER_OUTCOME_INVALID_RESPONSE", failure.getCode());
    verify(fileRepositoryMock).findAllByMigrationIdAndFileTypeOrderByCreationDateAscIdAsc(
      migrationId, MigrationFileType.ORGANIZATIONS);
    verify(detailRepositoryMock).findAllByMigrationFileExecutionId(file.getId());
  }

  @Test
  void givenMissingDetailCountsWhenFinalizeNodeThenRejectsOutcome() {
    MigrationFileExecution file = fileExecution();
    List<MigrationFileExecutionDetail> details = List.of(
      detail(MigrationFileExecutionDetailStatus.COMPLETED, null, null)
    );
    when(fileRepositoryMock.findAllByMigrationIdAndFileTypeOrderByCreationDateAscIdAsc(
      migrationId, MigrationFileType.ORGANIZATIONS)).thenReturn(List.of(file));
    when(detailRepositoryMock.findAllByMigrationFileExecutionId(file.getId())).thenReturn(details);

    InvalidValueException failure = assertThrows(
      InvalidValueException.class,
      () -> service.finalizeNode(migrationId, MigrationFileType.ORGANIZATIONS)
    );

    assertEquals("TRANSFER_OUTCOME_INVALID_RESPONSE", failure.getCode());
    verify(fileRepositoryMock).findAllByMigrationIdAndFileTypeOrderByCreationDateAscIdAsc(
      migrationId, MigrationFileType.ORGANIZATIONS);
    verify(detailRepositoryMock).findAllByMigrationFileExecutionId(file.getId());
  }

  @Test
  void givenCompletedExtractionWithoutTransferDetailsWhenFinalizeNodeThenKeepsCompleted() {
    MigrationFileExecution file = fileExecution();
    file.setStatus(MigrationFileExecutionStatus.COMPLETED);
    file.setExtractionCompletedAt(LocalDateTime.of(2026, Month.OCTOBER, 27, 16, 30));
    when(fileRepositoryMock.findAllByMigrationIdAndFileTypeOrderByCreationDateAscIdAsc(
      migrationId, MigrationFileType.ORGANIZATIONS)).thenReturn(List.of(file));
    when(detailRepositoryMock.findAllByMigrationFileExecutionId(file.getId())).thenReturn(List.of());
    when(fileRepositoryMock.saveAll(List.of(file))).thenReturn(List.of(file));

    List<MigrationFileExecution> result = service.finalizeNode(migrationId, MigrationFileType.ORGANIZATIONS);

    assertEquals(MigrationFileExecutionStatus.COMPLETED, result.get(0).getStatus());
    verify(fileRepositoryMock).findAllByMigrationIdAndFileTypeOrderByCreationDateAscIdAsc(
      migrationId, MigrationFileType.ORGANIZATIONS);
    verify(detailRepositoryMock).findAllByMigrationFileExecutionId(file.getId());
    verify(fileRepositoryMock).saveAll(List.of(file));
  }

  @Test
  void givenPuUploadErrorWithoutDetailsWhenFinalizeNodeThenMarksFileFailed() {
    MigrationFileExecution file = fileExecution();
    file.setStatus(MigrationFileExecutionStatus.COMPLETED);
    file.setUploadStatus(UploadsStatusEnum.ERROR);
    file.setExtractionCompletedAt(LocalDateTime.of(2026, Month.OCTOBER, 27, 16, 30));
    when(fileRepositoryMock.findAllByMigrationIdAndFileTypeOrderByCreationDateAscIdAsc(
      migrationId, MigrationFileType.ORGANIZATIONS)).thenReturn(List.of(file));
    when(detailRepositoryMock.findAllByMigrationFileExecutionId(file.getId())).thenReturn(List.of());
    when(fileRepositoryMock.saveAll(List.of(file))).thenReturn(List.of(file));

    List<MigrationFileExecution> result = service.finalizeNode(migrationId, MigrationFileType.ORGANIZATIONS);

    assertEquals(MigrationFileExecutionStatus.FAILED, result.get(0).getStatus());
    verify(fileRepositoryMock).findAllByMigrationIdAndFileTypeOrderByCreationDateAscIdAsc(
      migrationId, MigrationFileType.ORGANIZATIONS);
    verify(detailRepositoryMock).findAllByMigrationFileExecutionId(file.getId());
    verify(fileRepositoryMock).saveAll(List.of(file));
  }

  private MigrationFileExecution fileExecution() {
    fileExecutionId = UUID.randomUUID();
    return MigrationFileExecution.builder()
      .id(fileExecutionId)
      .migrationId(migrationId)
      .fileType(MigrationFileType.ORGANIZATIONS)
      .status(MigrationFileExecutionStatus.WAITING_PU)
      .build();
  }

  private MigrationFileExecutionDetail detail(
    MigrationFileExecutionDetailStatus status,
    Long totalRows,
    Long acceptedRows
  ) {
    return MigrationFileExecutionDetail.builder()
      .id(UUID.randomUUID())
      .migrationFileExecutionId(fileExecutionId)
      .status(status)
      .numTotalRows(totalRows)
      .numCorrectlyImportedRows(acceptedRows)
      .build();
  }
}
