package it.gov.pagopa.mypay2pu.orchestrator.service;

import it.gov.pagopa.mypay2pu.extractor.dto.generated.MigrationFileType;
import it.gov.pagopa.mypay2pu.orchestrator.dto.generated.MigrationAction;
import it.gov.pagopa.mypay2pu.orchestrator.dto.generated.MigrationExecutionStatus;
import it.gov.pagopa.mypay2pu.orchestrator.dto.generated.MigrationRequestDto;
import it.gov.pagopa.mypay2pu.orchestrator.dto.generated.OrchestrationMode;
import it.gov.pagopa.mypay2pu.orchestrator.exception.ConflictException;
import it.gov.pagopa.mypay2pu.orchestrator.model.MigrationExecution;
import it.gov.pagopa.mypay2pu.orchestrator.repository.MigrationExecutionRepository;
import it.gov.pagopa.mypay2pu.orchestrator.repository.MigrationFileExecutionDetailRepository;
import it.gov.pagopa.mypay2pu.orchestrator.repository.MigrationFileExecutionRepository;
import it.gov.pagopa.mypay2pu.orchestrator.model.MigrationFileExecution;
import it.gov.pagopa.mypay2pu.orchestrator.model.MigrationFileExecutionDetail;
import it.gov.pagopa.mypay2pu.orchestrator.dto.generated.MigrationFileExecutionStatus;
import it.gov.pagopa.mypay2pu.orchestrator.dto.generated.MigrationFileExecutionDetailStatus;
import java.time.LocalDateTime;
import java.time.Month;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.*;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class MigrationActionExecutorTest {

  @Mock
  private MigrationFacadeService migrationFacadeServiceMock;
  @Mock
  private MigrationExecutionRepository migrationExecutionRepositoryMock;
  @Mock
  private MigrationFileExecutionRepository migrationFileExecutionRepositoryMock;
  @Mock
  private MigrationFileExecutionDetailRepository migrationFileExecutionDetailRepositoryMock;

  private MigrationActionExecutor executor;

  @BeforeEach
  void setUp() {
    executor = new MigrationActionExecutor(migrationFacadeServiceMock, migrationExecutionRepositoryMock,
      migrationFileExecutionRepositoryMock, migrationFileExecutionDetailRepositoryMock, new MigrationStatusResolver());
  }

  @AfterEach
  void verifyMocks() {
    verifyNoMoreInteractions(
      migrationFacadeServiceMock,
      migrationExecutionRepositoryMock,
      migrationFileExecutionRepositoryMock,
      migrationFileExecutionDetailRepositoryMock
    );
  }

  @ParameterizedTest
  @EnumSource(MigrationAction.class)
  void givenSuccessfulActionWhenExecuteThenPersistsCompletedMigration(MigrationAction action) {
    MigrationRequestDto request = new MigrationRequestDto().action(action);
    MigrationExecution execution = execution(action);
    if (action != MigrationAction.EXPORT) {
      when(migrationFileExecutionRepositoryMock.findAllByMigrationIdOrderByCreationDateAscIdAsc(execution.getId()))
        .thenReturn(List.of(transferOutcomeFile(MigrationFileExecutionStatus.COMPLETED)));
    }

    assertTrue(executor.execute(request, execution).isDone());

    assertEquals(MigrationExecutionStatus.COMPLETED, execution.getStatus());
    assertEquals(1, execution.getFileTypeCountCompleted());
    assertNull(execution.getErrorCode());
    assertNull(execution.getErrorMsg());
    assertEquals(execution.getId(), request.getMigrationId());
    assertEquals(action == MigrationAction.TRANSFER ? null : execution.getDateTo(),
      execution.getLastSuccessfulExtractionAt());
    verify(migrationFacadeServiceMock).execute(same(request));
    verify(migrationExecutionRepositoryMock).save(same(execution));
    if (action != MigrationAction.EXPORT) {
      verify(migrationFileExecutionRepositoryMock).findAllByMigrationIdOrderByCreationDateAscIdAsc(execution.getId());
    }
  }

  @ParameterizedTest
  @EnumSource(MigrationAction.class)
  void givenActionFailureWhenExecuteThenPersistsFailureAndPropagates(MigrationAction action) {
    MigrationRequestDto request = new MigrationRequestDto().action(action);
    MigrationExecution execution = execution(action);
    IllegalStateException failure = new IllegalStateException("operation failed");
    doThrow(failure).when(migrationFacadeServiceMock).execute(same(request));
    if (action != MigrationAction.EXPORT) {
      when(migrationFileExecutionRepositoryMock.findAllByMigrationIdOrderByCreationDateAscIdAsc(execution.getId()))
        .thenReturn(List.of(transferOutcomeFile(MigrationFileExecutionStatus.COMPLETED)));
    }

    assertSame(failure, assertThrows(IllegalStateException.class, () -> executor.execute(request, execution)));

    assertEquals(MigrationExecutionStatus.FAILED, execution.getStatus());
    assertEquals(action + "_FAILED", execution.getErrorCode());
    assertEquals("operation failed", execution.getErrorMsg());
    verify(migrationFacadeServiceMock).execute(same(request));
    verify(migrationExecutionRepositoryMock).save(same(execution));
    if (action != MigrationAction.EXPORT) {
      verify(migrationFileExecutionRepositoryMock).findAllByMigrationIdOrderByCreationDateAscIdAsc(execution.getId());
    }
  }

  @ParameterizedTest
  @EnumSource(value = MigrationAction.class, names = {"EXPORT", "COMPLETE"})
  void givenSuccessfulDeltaWhenExecuteThenPersistsExclusiveEndAsCheckpoint(MigrationAction action) {
    MigrationRequestDto request = new MigrationRequestDto().action(action);
    MigrationExecution execution = execution(action);
    execution.setOrchestrationMode(OrchestrationMode.DELTA);
    if (action != MigrationAction.EXPORT) {
      when(migrationFileExecutionRepositoryMock.findAllByMigrationIdOrderByCreationDateAscIdAsc(execution.getId()))
        .thenReturn(List.of(transferOutcomeFile(MigrationFileExecutionStatus.COMPLETED)));
    }

    executor.execute(request, execution);

    assertEquals(execution.getDateTo(), execution.getLastSuccessfulExtractionAt());
    verify(migrationFacadeServiceMock).execute(same(request));
    verify(migrationExecutionRepositoryMock).save(same(execution));
    if (action != MigrationAction.EXPORT) {
      verify(migrationFileExecutionRepositoryMock).findAllByMigrationIdOrderByCreationDateAscIdAsc(execution.getId());
    }
  }

  @Test
  void givenFailedBoundedExportWhenExecuteThenDoesNotAdvanceCheckpoint() {
    MigrationRequestDto request = new MigrationRequestDto().action(MigrationAction.EXPORT);
    MigrationExecution execution = execution(MigrationAction.EXPORT);
    IllegalStateException failure = new IllegalStateException("failed");
    doThrow(failure).when(migrationFacadeServiceMock).execute(same(request));

    assertThrows(IllegalStateException.class, () -> executor.execute(request, execution));

    assertNull(execution.getLastSuccessfulExtractionAt());
    verify(migrationFacadeServiceMock).execute(same(request));
    verify(migrationExecutionRepositoryMock).save(same(execution));
  }

  @Test
  void givenTerminalSaveFailureWhenExecuteThenRestoresCheckpointBeforeSavingFailure() {
    MigrationRequestDto request = new MigrationRequestDto().action(MigrationAction.EXPORT);
    MigrationExecution execution = execution(MigrationAction.EXPORT);
    LocalDateTime previousCheckpoint = execution.getDateTo().minusDays(1);
    execution.setLastSuccessfulExtractionAt(previousCheckpoint);
    IllegalStateException failure = new IllegalStateException("save failed");
    when(migrationExecutionRepositoryMock.save(same(execution))).thenThrow(failure).thenReturn(execution);

    assertThrows(IllegalStateException.class, () -> executor.execute(request, execution));

    assertEquals(previousCheckpoint, execution.getLastSuccessfulExtractionAt());
    assertEquals(MigrationExecutionStatus.FAILED, execution.getStatus());
    verify(migrationFacadeServiceMock).execute(same(request));
    verify(migrationExecutionRepositoryMock, times(2)).save(same(execution));
  }

  @ParameterizedTest
  @EnumSource(value = OrchestrationMode.class, names = {"FULL", "DELTA"})
  void givenTransferWithCheckpointWhenExecuteThenPreservesCheckpoint(OrchestrationMode mode) {
    MigrationRequestDto request = new MigrationRequestDto().action(MigrationAction.TRANSFER);
    MigrationExecution execution = execution(MigrationAction.TRANSFER);
    execution.setOrchestrationMode(mode);
    LocalDateTime previousCheckpoint = execution.getDateTo().minusDays(1);
    execution.setLastSuccessfulExtractionAt(previousCheckpoint);
    when(migrationFileExecutionRepositoryMock.findAllByMigrationIdOrderByCreationDateAscIdAsc(execution.getId()))
      .thenReturn(List.of(transferOutcomeFile(MigrationFileExecutionStatus.COMPLETED)));

    executor.execute(request, execution);

    assertEquals(previousCheckpoint, execution.getLastSuccessfulExtractionAt());
    verify(migrationFacadeServiceMock).execute(request);
    verify(migrationExecutionRepositoryMock).save(execution);
    verify(migrationFileExecutionRepositoryMock).findAllByMigrationIdOrderByCreationDateAscIdAsc(execution.getId());
  }

  @Test
  void givenRejectsOnlyCompleteWhenExecuteThenDoesNotAcquireCheckpoint() {
    MigrationRequestDto request = new MigrationRequestDto().action(MigrationAction.COMPLETE);
    MigrationExecution execution = execution(MigrationAction.COMPLETE);
    execution.setOrchestrationMode(OrchestrationMode.REJECTS_ONLY);
    execution.setDateTo(null);
    when(migrationFileExecutionRepositoryMock.findAllByMigrationIdOrderByCreationDateAscIdAsc(execution.getId()))
      .thenReturn(List.of(transferOutcomeFile(MigrationFileExecutionStatus.COMPLETED)));

    executor.execute(request, execution);

    assertEquals(MigrationExecutionStatus.COMPLETED, execution.getStatus());
    assertNull(execution.getLastSuccessfulExtractionAt());
    verify(migrationFacadeServiceMock).execute(request);
    verify(migrationExecutionRepositoryMock).save(execution);
    verify(migrationFileExecutionRepositoryMock).findAllByMigrationIdOrderByCreationDateAscIdAsc(execution.getId());
  }

  @ParameterizedTest
  @NullAndEmptySource
  @ValueSource(strings = " ")
  void givenFailurePersistenceErrorWhenExecuteThenPreservesOriginalFailure(String message) {
    MigrationRequestDto request = new MigrationRequestDto().action(MigrationAction.EXPORT);
    MigrationExecution execution = execution(MigrationAction.EXPORT);
    IllegalStateException failure = new IllegalStateException(message);
    IllegalArgumentException persistenceFailure = new IllegalArgumentException("database unavailable");
    doThrow(failure).when(migrationFacadeServiceMock).execute(same(request));
    when(migrationExecutionRepositoryMock.save(same(execution))).thenThrow(persistenceFailure);

    IllegalStateException thrown = assertThrows(IllegalStateException.class, () -> executor.execute(request, execution));

    assertSame(failure, thrown);
    assertEquals(List.of(persistenceFailure), List.of(thrown.getSuppressed()));
    assertEquals("IllegalStateException", execution.getErrorMsg());
    verify(migrationFacadeServiceMock).execute(same(request));
    verify(migrationExecutionRepositoryMock).save(same(execution));
  }

  @Test
  void givenBusinessFailureWhenExecuteThenPersistsSpecificFailureCode() {
    MigrationRequestDto request = new MigrationRequestDto().action(MigrationAction.TRANSFER);
    MigrationExecution execution = execution(MigrationAction.TRANSFER);
    ConflictException failure = new ConflictException("TRANSFER_INVALID_UPLOAD_RESPONSE", "invalid upload");
    doThrow(failure).when(migrationFacadeServiceMock).execute(same(request));
    when(migrationFileExecutionRepositoryMock.findAllByMigrationIdOrderByCreationDateAscIdAsc(execution.getId()))
      .thenReturn(List.of(transferOutcomeFile(MigrationFileExecutionStatus.COMPLETED)));

    assertSame(failure, assertThrows(
      ConflictException.class,
      () -> executor.execute(request, execution)
    ));

    assertEquals(MigrationExecutionStatus.FAILED, execution.getStatus());
    assertEquals("TRANSFER_INVALID_UPLOAD_RESPONSE", execution.getErrorCode());
    assertEquals("invalid upload", execution.getErrorMsg());
    verify(migrationFacadeServiceMock).execute(same(request));
    verify(migrationExecutionRepositoryMock).save(same(execution));
    verify(migrationFileExecutionRepositoryMock).findAllByMigrationIdOrderByCreationDateAscIdAsc(execution.getId());
  }

  @ParameterizedTest
  @EnumSource(value = MigrationFileExecutionStatus.class, names = {"COMPLETED", "WARNING"})
  void givenSuccessfulTransferOutcomeWhenExecuteThenAggregatesRealOutcomeAndTransferSelection(MigrationFileExecutionStatus status) {
    MigrationExecution execution = transferOutcomeExecution();
    MigrationRequestDto request = new MigrationRequestDto().action(MigrationAction.TRANSFER);
    when(migrationFileExecutionRepositoryMock.findAllByMigrationIdOrderByCreationDateAscIdAsc(execution.getId()))
      .thenReturn(List.of(transferOutcomeFile(status)));

    executor.execute(request, execution);

    assertEquals(status == MigrationFileExecutionStatus.WARNING
      ? MigrationExecutionStatus.WARNING : MigrationExecutionStatus.COMPLETED, execution.getStatus());
    assertEquals(1, execution.getFileTypeCountCompleted());
    assertEquals(execution.getFileTypes(), request.getFileTypesToInclude());
    verify(migrationFacadeServiceMock).execute(request);
    verify(migrationFileExecutionRepositoryMock).findAllByMigrationIdOrderByCreationDateAscIdAsc(execution.getId());
    verify(migrationExecutionRepositoryMock).save(execution);
  }

  @ParameterizedTest
  @EnumSource(value = OrchestrationMode.class, names = {"FULL", "DELTA"})
  void givenMultipleSuccessfulExecutionsWhenExecuteThenCountsFileTypeOnce(OrchestrationMode mode) {
    MigrationExecution execution = transferOutcomeExecution();
    execution.setOrchestrationMode(mode);
    MigrationRequestDto request = new MigrationRequestDto().action(MigrationAction.TRANSFER);
    when(migrationFileExecutionRepositoryMock.findAllByMigrationIdOrderByCreationDateAscIdAsc(execution.getId()))
      .thenReturn(List.of(transferOutcomeFile(MigrationFileExecutionStatus.COMPLETED),
        transferOutcomeFile(MigrationFileExecutionStatus.WARNING)));

    executor.execute(request, execution);

    assertEquals(MigrationExecutionStatus.WARNING, execution.getStatus());
    assertEquals(1, execution.getFileTypeCountCompleted());
    verify(migrationFacadeServiceMock).execute(request);
    verify(migrationFileExecutionRepositoryMock).findAllByMigrationIdOrderByCreationDateAscIdAsc(execution.getId());
    verify(migrationExecutionRepositoryMock).save(execution);
  }

  @Test
  void givenMixedOutcomesForTypeWhenExecuteFailsThenDoesNotCountTypeAsCompleted() {
    MigrationExecution execution = transferOutcomeExecution();
    MigrationRequestDto request = new MigrationRequestDto().action(MigrationAction.TRANSFER);
    IllegalStateException failure = new IllegalStateException("transfer failed");
    doThrow(failure).when(migrationFacadeServiceMock).execute(request);
    when(migrationFileExecutionRepositoryMock.findAllByMigrationIdOrderByCreationDateAscIdAsc(execution.getId()))
      .thenReturn(List.of(transferOutcomeFile(MigrationFileExecutionStatus.COMPLETED),
        transferOutcomeFile(MigrationFileExecutionStatus.FAILED)));

    assertSame(failure, assertThrows(IllegalStateException.class, () -> executor.execute(request, execution)));

    assertEquals(0, execution.getFileTypeCountCompleted());
    verify(migrationFacadeServiceMock).execute(request);
    verify(migrationFileExecutionRepositoryMock).findAllByMigrationIdOrderByCreationDateAscIdAsc(execution.getId());
    verify(migrationExecutionRepositoryMock).save(execution);
  }

  @Test
  void givenFailedExecutionForTypeWhenExecuteThenKeepsFailureAndDoesNotCountType() {
    MigrationExecution execution = transferOutcomeExecution();
    MigrationRequestDto request = new MigrationRequestDto().action(MigrationAction.TRANSFER);
    when(migrationFileExecutionRepositoryMock.findAllByMigrationIdOrderByCreationDateAscIdAsc(execution.getId()))
      .thenReturn(List.of(transferOutcomeFile(MigrationFileExecutionStatus.COMPLETED),
        transferOutcomeFile(MigrationFileExecutionStatus.FAILED)));

    assertThrows(ConflictException.class, () -> executor.execute(request, execution));

    assertEquals(MigrationExecutionStatus.FAILED, execution.getStatus());
    assertEquals(0, execution.getFileTypeCountCompleted());
    verify(migrationFacadeServiceMock).execute(request);
    verify(migrationFileExecutionRepositoryMock, times(2)).findAllByMigrationIdOrderByCreationDateAscIdAsc(execution.getId());
    verify(migrationExecutionRepositoryMock).save(execution);
  }

  @Test
  void givenAggregatedFileWarningWithFullyRejectedDetailWhenExecuteThenRecalculatesFileAndMigrationAsFailed() {
    MigrationExecution execution = transferOutcomeExecution();
    MigrationRequestDto request = new MigrationRequestDto().action(MigrationAction.TRANSFER);
    UUID fileExecutionId = UUID.randomUUID();
    MigrationFileExecution file = MigrationFileExecution.builder()
      .id(fileExecutionId)
      .fileType(MigrationFileType.ORGANIZATIONS)
      .status(MigrationFileExecutionStatus.WARNING)
      .uploadStatus(it.gov.pagopa.pu.migration.dto.generated.UploadsStatusEnum.COMPLETED)
      .build();
    List<MigrationFileExecutionDetail> details = List.of(
      detail(fileExecutionId, MigrationFileExecutionDetailStatus.COMPLETED, 1L, 1L),
      detail(fileExecutionId, MigrationFileExecutionDetailStatus.COMPLETED, 100L, 0L)
    );
    when(migrationFileExecutionRepositoryMock.findAllByMigrationIdOrderByCreationDateAscIdAsc(execution.getId()))
      .thenReturn(List.of(file));
    when(migrationFileExecutionDetailRepositoryMock.findAllByMigrationFileExecutionIdIn(List.of(fileExecutionId)))
      .thenReturn(details);
    when(migrationExecutionRepositoryMock.save(execution)).thenReturn(execution);

    assertThrows(ConflictException.class, () -> executor.execute(request, execution));

    assertEquals(MigrationFileExecutionStatus.FAILED, file.getStatus());
    assertEquals(MigrationExecutionStatus.FAILED, execution.getStatus());
    assertEquals(0, execution.getFileTypeCountCompleted());
    verify(migrationFacadeServiceMock).execute(request);
    verify(migrationFileExecutionRepositoryMock, times(2))
      .findAllByMigrationIdOrderByCreationDateAscIdAsc(execution.getId());
    verify(migrationFileExecutionRepositoryMock).saveAll(List.of(file));
    verify(migrationFileExecutionDetailRepositoryMock)
      .findAllByMigrationFileExecutionIdIn(List.of(fileExecutionId));
    verify(migrationExecutionRepositoryMock).save(execution);
  }

  @Test
  void givenIncompleteTransferOutcomeWhenExecuteThenNeverMarksMigrationCompleted() {
    MigrationExecution execution = transferOutcomeExecution();
    MigrationRequestDto request = new MigrationRequestDto().action(MigrationAction.TRANSFER);
    when(migrationFileExecutionRepositoryMock.findAllByMigrationIdOrderByCreationDateAscIdAsc(execution.getId()))
      .thenReturn(List.of(transferOutcomeFile(MigrationFileExecutionStatus.WAITING_PU)));

    IllegalStateException failure = assertThrows(IllegalStateException.class, () -> executor.execute(request, execution));

    assertEquals("Migration has missing or unsuccessful PU transfer outcome", failure.getMessage());
    assertEquals("TRANSFER_FAILED", execution.getErrorCode());
    assertEquals(MigrationExecutionStatus.FAILED, execution.getStatus());
    assertEquals(0, execution.getFileTypeCountCompleted());
    verify(migrationFacadeServiceMock).execute(request);
    verify(migrationFileExecutionRepositoryMock, times(2)).findAllByMigrationIdOrderByCreationDateAscIdAsc(execution.getId());
    verify(migrationExecutionRepositoryMock).save(execution);
  }

  @Test
  void givenFailedTransferOutcomeWhenExecuteThenKeepsSpecificErrorAndCompletedSiblingCount() {
    MigrationExecution execution = transferOutcomeExecution();
    MigrationRequestDto request = new MigrationRequestDto().action(MigrationAction.TRANSFER);
    ConflictException cause = new ConflictException("TRANSFER_OUTCOME_PU_FAILED", "PU failed");
    doThrow(cause).when(migrationFacadeServiceMock).execute(request);
    when(migrationFileExecutionRepositoryMock.findAllByMigrationIdOrderByCreationDateAscIdAsc(execution.getId()))
      .thenReturn(List.of(transferOutcomeFile(MigrationFileExecutionStatus.WARNING)));

    assertSame(cause, assertThrows(ConflictException.class, () -> executor.execute(request, execution)));

    assertEquals(MigrationExecutionStatus.FAILED, execution.getStatus());
    assertEquals("TRANSFER_OUTCOME_PU_FAILED", execution.getErrorCode());
    assertEquals(1, execution.getFileTypeCountCompleted());
    verify(migrationFacadeServiceMock).execute(request);
    verify(migrationFileExecutionRepositoryMock).findAllByMigrationIdOrderByCreationDateAscIdAsc(execution.getId());
    verify(migrationExecutionRepositoryMock).save(execution);
  }

  private MigrationExecution transferOutcomeExecution() {
    return MigrationExecution.builder().id(UUID.randomUUID()).action(MigrationAction.TRANSFER)
      .orchestrationMode(OrchestrationMode.FULL).status(MigrationExecutionStatus.RUNNING)
      .fileTypes(List.of(MigrationFileType.ORGANIZATIONS)).fileTypeCountCompleted(0).build();
  }

  private MigrationFileExecution transferOutcomeFile(MigrationFileExecutionStatus status) {
    return MigrationFileExecution.builder().fileType(MigrationFileType.ORGANIZATIONS).status(status).build();
  }

  private MigrationFileExecutionDetail detail(
    UUID fileExecutionId,
    MigrationFileExecutionDetailStatus status,
    Long total,
    Long accepted
  ) {
    return MigrationFileExecutionDetail.builder()
      .migrationFileExecutionId(fileExecutionId)
      .status(status)
      .numTotalRows(total)
      .numCorrectlyImportedRows(accepted)
      .build();
  }

  private MigrationExecution execution(MigrationAction action) {
    return MigrationExecution.builder()
      .id(UUID.randomUUID())
      .action(action)
      .orchestrationMode(OrchestrationMode.FULL)
      .dateTo(LocalDateTime.of(2026, Month.JANUARY, 2, 12, 30, 45, 123456000))
      .status(MigrationExecutionStatus.RUNNING)
      .fileTypeCountCompleted(7)
      .fileTypes(List.of(MigrationFileType.ORGANIZATIONS))
      .errorCode("previous error")
      .errorMsg("previous message")
      .build();
  }
}
