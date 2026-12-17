package it.gov.pagopa.mypay2pu.orchestrator.service;

import it.gov.pagopa.mypay2pu.extractor.dto.generated.MigrationFileType;
import it.gov.pagopa.mypay2pu.orchestrator.dto.generated.MigrationFileExecutionDetailStatus;
import it.gov.pagopa.mypay2pu.orchestrator.dto.generated.MigrationFileExecutionStatus;
import it.gov.pagopa.mypay2pu.orchestrator.exception.ConflictException;
import it.gov.pagopa.mypay2pu.orchestrator.exception.InvalidValueException;
import it.gov.pagopa.mypay2pu.orchestrator.exception.NotFoundException;
import it.gov.pagopa.mypay2pu.orchestrator.model.MigrationFileExecution;
import it.gov.pagopa.mypay2pu.orchestrator.model.MigrationFileExecutionDetail;
import it.gov.pagopa.mypay2pu.orchestrator.repository.MigrationFileExecutionDetailRepository;
import it.gov.pagopa.mypay2pu.orchestrator.repository.MigrationFileExecutionRepository;
import it.gov.pagopa.mypay2pu.orchestrator.validation.MigrationFileExecutionTransferValidator;
import it.gov.pagopa.pu.migration.dto.generated.UploadsStatusEnum;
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
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class MigrationFileExecutionTransferServiceTest {

  private static final UUID MIGRATION_ID = UUID.randomUUID();
  private static final MigrationFileType FILE_TYPE = MigrationFileType.ORGANIZATIONS;
  private static final LocalDateTime STARTED_AT = LocalDateTime.of(2026, Month.NOVEMBER, 11, 12, 0);
  private static final LocalDateTime COMPLETED_AT = LocalDateTime.of(2026, Month.NOVEMBER, 11, 12, 1);

  @Mock
  private MigrationFileExecutionRepository migrationFileExecutionRepositoryMock;
  @Mock
  private MigrationFileExecutionDetailRepository migrationFileExecutionDetailRepositoryMock;

  private MigrationFileExecutionTransferService service;

  @BeforeEach
  void setUp() {
    service = new MigrationFileExecutionTransferService(
      migrationFileExecutionRepositoryMock,
      migrationFileExecutionDetailRepositoryMock,
      new MigrationFileExecutionTransferValidator()
    );
  }

  @AfterEach
  void verifyMocks() {
    verifyNoMoreInteractions(
      migrationFileExecutionRepositoryMock,
      migrationFileExecutionDetailRepositoryMock
    );
  }

  @Test
  void givenMultipleExecutionsWhenFindRequiredByMigrationIdAndFileTypeThenReturnsAll() {
    List<MigrationFileExecution> executions = List.of(
      fileExecution(MigrationFileExecutionStatus.EXPORTED),
      fileExecution(MigrationFileExecutionStatus.EXPORTED)
    );
    when(migrationFileExecutionRepositoryMock.findAllByMigrationIdAndFileTypeOrderByCreationDateAscIdAsc(
      MIGRATION_ID, FILE_TYPE
    )).thenReturn(executions);

    assertEquals(executions, service.findRequiredByMigrationIdAndFileType(MIGRATION_ID, FILE_TYPE));
    verify(migrationFileExecutionRepositoryMock).findAllByMigrationIdAndFileTypeOrderByCreationDateAscIdAsc(
      MIGRATION_ID, FILE_TYPE
    );
  }

  @Test
  void givenExportedExecutionWhenMarkTransferringThenAtomicallyClaimsIt() {
    MigrationFileExecution execution = fileExecution(MigrationFileExecutionStatus.EXPORTED);
    List<MigrationFileExecutionDetail> details = fileDetails(
      execution.getId(), MigrationFileExecutionDetailStatus.EXPORTED
    );
    when(migrationFileExecutionDetailRepositoryMock.findAllByMigrationFileExecutionId(execution.getId()))
      .thenReturn(details);
    when(migrationFileExecutionRepositoryMock.findById(execution.getId()))
      .thenReturn(Optional.of(execution));
    when(migrationFileExecutionRepositoryMock.claimTransfer(
      execution.getId(),
      STARTED_AT
    )).thenReturn(1);

    MigrationFileExecution result = service.markTransferring(execution.getId(), STARTED_AT);

    assertSame(execution, result);
    assertEquals(MigrationFileExecutionStatus.TRANSFERING, result.getStatus());
    assertEquals(STARTED_AT, result.getUploadStartedAt());
    verify(migrationFileExecutionDetailRepositoryMock).findAllByMigrationFileExecutionId(execution.getId());
    details.forEach(detail -> assertEquals(MigrationFileExecutionDetailStatus.TRANSFERING, detail.getStatus()));
    verify(migrationFileExecutionDetailRepositoryMock).saveAll(details);
    verify(migrationFileExecutionRepositoryMock).findById(execution.getId());
    verify(migrationFileExecutionRepositoryMock).claimTransfer(
      execution.getId(),
      STARTED_AT
    );
  }

  @Test
  void givenTransferringExecutionWhenRecordUploadAcceptedThenPersistsWaitingPu() {
    MigrationFileExecution execution = fileExecution(MigrationFileExecutionStatus.TRANSFERING);
    List<MigrationFileExecutionDetail> details = fileDetails(
      execution.getId(), MigrationFileExecutionDetailStatus.TRANSFERING
    );
    when(migrationFileExecutionDetailRepositoryMock.findAllByMigrationFileExecutionId(execution.getId()))
      .thenReturn(details);
    when(migrationFileExecutionRepositoryMock.findById(execution.getId()))
      .thenReturn(Optional.of(execution));
    when(migrationFileExecutionRepositoryMock.save(execution)).thenReturn(execution);

    MigrationFileExecution result = service.recordUploadAccepted(
      execution.getId(),
      42L,
      UploadsStatusEnum.UPLOADED,
      COMPLETED_AT
    );

    assertSame(execution, result);
    assertEquals(MigrationFileExecutionStatus.WAITING_PU, result.getStatus());
    assertEquals(42L, result.getUploadId());
    assertEquals(UploadsStatusEnum.UPLOADED, result.getUploadStatus());
    assertEquals(COMPLETED_AT, result.getUploadCompletedAt());
    verify(migrationFileExecutionDetailRepositoryMock).findAllByMigrationFileExecutionId(execution.getId());
    details.forEach(detail -> assertEquals(MigrationFileExecutionDetailStatus.WAITING_PU, detail.getStatus()));
    verify(migrationFileExecutionDetailRepositoryMock).saveAll(details);
    verify(migrationFileExecutionRepositoryMock).findById(execution.getId());
    verify(migrationFileExecutionRepositoryMock).save(execution);
  }

  @Test
  void givenExistingExecutionWhenGetRequiredThenReturnsExecution() {
    MigrationFileExecution execution = fileExecution(MigrationFileExecutionStatus.EXPORTED);
    when(migrationFileExecutionRepositoryMock.findAllByMigrationIdAndFileTypeOrderByCreationDateAscIdAsc(
      MIGRATION_ID, FILE_TYPE
    )).thenReturn(List.of(execution));

    List<MigrationFileExecution> result = service.findRequiredByMigrationIdAndFileType(MIGRATION_ID, FILE_TYPE);

    assertEquals(List.of(execution), result);
    verify(migrationFileExecutionRepositoryMock).findAllByMigrationIdAndFileTypeOrderByCreationDateAscIdAsc(
      MIGRATION_ID, FILE_TYPE
    );
  }

  @Test
  void givenMissingExecutionWhenGetRequiredThenThrowsNotFoundException() {
    when(migrationFileExecutionRepositoryMock.findAllByMigrationIdAndFileTypeOrderByCreationDateAscIdAsc(
      MIGRATION_ID, FILE_TYPE
    )).thenReturn(List.of());

    NotFoundException exception = assertThrows(
      NotFoundException.class,
      () -> service.findRequiredByMigrationIdAndFileType(MIGRATION_ID, FILE_TYPE)
    );

    assertEquals("MIGRATION_FILE_EXECUTION_NOT_FOUND", exception.getCode());
    verify(migrationFileExecutionRepositoryMock).findAllByMigrationIdAndFileTypeOrderByCreationDateAscIdAsc(
      MIGRATION_ID, FILE_TYPE
    );
  }

  @Test
  void givenMissingExecutionWhenMarkTransferringThenThrowsNotFoundException() {
    UUID fileExecutionId = UUID.randomUUID();
    when(migrationFileExecutionRepositoryMock.findById(fileExecutionId))
      .thenReturn(Optional.empty());

    assertThrows(
      NotFoundException.class,
      () -> service.markTransferring(fileExecutionId, STARTED_AT)
    );

    verify(migrationFileExecutionRepositoryMock).findById(fileExecutionId);
  }

  @Test
  void givenClaimedExecutionWhenMarkTransferringThenThrowsConflictException() {
    MigrationFileExecution execution = fileExecution(MigrationFileExecutionStatus.EXPORTED);
    UUID executionId = execution.getId();
    when(migrationFileExecutionRepositoryMock.findById(execution.getId()))
      .thenReturn(Optional.of(execution));
    when(migrationFileExecutionRepositoryMock.claimTransfer(
      execution.getId(),
      STARTED_AT
    )).thenReturn(0);

    ConflictException exception = assertThrows(
      ConflictException.class,
      () -> service.markTransferring(executionId, STARTED_AT)
    );

    assertEquals("INVALID_MIGRATION_FILE_EXECUTION_TRANSITION", exception.getCode());
    verify(migrationFileExecutionRepositoryMock).findById(execution.getId());
    verify(migrationFileExecutionRepositoryMock).claimTransfer(
      execution.getId(),
      STARTED_AT
    );
  }

  @Test
  void givenInvalidAcceptedUploadWhenRecordUploadAcceptedThenDoesNotPersist() {
    MigrationFileExecution execution = fileExecution(MigrationFileExecutionStatus.TRANSFERING);
    UUID executionId = execution.getId();
    when(migrationFileExecutionRepositoryMock.findById(execution.getId()))
      .thenReturn(Optional.of(execution));

    InvalidValueException exception = assertThrows(
      InvalidValueException.class,
      () -> service.recordUploadAccepted(
        executionId,
        0L,
        UploadsStatusEnum.UPLOADED,
        COMPLETED_AT
      )
    );

    assertEquals("INVALID_UPLOAD_ID", exception.getCode());
    verify(migrationFileExecutionRepositoryMock).findById(execution.getId());
  }

  @Test
  void givenTransferInProgressWhenMarkTransferFailedThenPersistsFailure() {
    MigrationFileExecution execution = fileExecution(MigrationFileExecutionStatus.TRANSFERING);
    List<MigrationFileExecutionDetail> details = fileDetails(
      execution.getId(), MigrationFileExecutionDetailStatus.TRANSFERING
    );
    when(migrationFileExecutionDetailRepositoryMock.findAllByMigrationFileExecutionId(execution.getId()))
      .thenReturn(details);
    when(migrationFileExecutionRepositoryMock.findById(execution.getId()))
      .thenReturn(Optional.of(execution));
    when(migrationFileExecutionRepositoryMock.save(execution)).thenReturn(execution);

    MigrationFileExecution result = service.markTransferFailed(
      execution.getId(),
      "UPLOAD_FAILED",
      "PU rejected the upload"
    );

    assertSame(execution, result);
    assertEquals(MigrationFileExecutionStatus.FAILED, result.getStatus());
    assertEquals("UPLOAD_FAILED", result.getUploadErrorCode());
    assertEquals("PU rejected the upload", result.getUploadErrorMsg());
    verify(migrationFileExecutionDetailRepositoryMock).findAllByMigrationFileExecutionId(execution.getId());
    details.forEach(detail -> assertEquals(MigrationFileExecutionDetailStatus.FAILED, detail.getStatus()));
    verify(migrationFileExecutionDetailRepositoryMock).saveAll(details);
    verify(migrationFileExecutionRepositoryMock).findById(execution.getId());
    verify(migrationFileExecutionRepositoryMock).save(execution);
  }

  @Test
  void givenMissingExecutionWhenMarkTransferFailedThenThrowsNotFoundException() {
    UUID fileExecutionId = UUID.randomUUID();
    when(migrationFileExecutionRepositoryMock.findById(fileExecutionId))
      .thenReturn(Optional.empty());

    NotFoundException exception = assertThrows(
      NotFoundException.class,
      () -> service.markTransferFailed(fileExecutionId, "UPLOAD_FAILED", "failure")
    );

    assertEquals("MIGRATION_FILE_EXECUTION_NOT_FOUND", exception.getCode());
    verify(migrationFileExecutionRepositoryMock).findById(fileExecutionId);
  }

  private MigrationFileExecution fileExecution(MigrationFileExecutionStatus status) {
    return MigrationFileExecution.builder()
      .id(UUID.randomUUID())
      .migrationId(MIGRATION_ID)
      .fileType(FILE_TYPE)
      .status(status)
      .extractionId("extractor-123")
      .filePath("organizations.zip")
      .build();
  }

  private List<MigrationFileExecutionDetail> fileDetails(
    UUID fileExecutionId, MigrationFileExecutionDetailStatus status
  ) {
    return List.of("part-1.csv", "part-2.csv").stream()
      .<MigrationFileExecutionDetail>map(fileName -> MigrationFileExecutionDetail.builder()
        .id(UUID.randomUUID())
        .migrationFileExecutionId(fileExecutionId)
        .fileName(fileName)
        .fileSize(500L)
        .status(status)
        .build())
      .toList();
  }
}
