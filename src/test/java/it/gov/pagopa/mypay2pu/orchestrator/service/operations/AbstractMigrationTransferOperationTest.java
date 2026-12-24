package it.gov.pagopa.mypay2pu.orchestrator.service.operations;

import io.micrometer.tracing.Tracer;
import it.gov.pagopa.mypay2pu.extractor.dto.generated.MigrationFileType;
import it.gov.pagopa.mypay2pu.orchestrator.config.MigrationTransferProperties;
import it.gov.pagopa.mypay2pu.orchestrator.service.file.FileEncryptionService;
import it.gov.pagopa.mypay2pu.orchestrator.connector.pu.migration.PuMigrationService;
import it.gov.pagopa.mypay2pu.orchestrator.dto.generated.MigrationAction;
import it.gov.pagopa.mypay2pu.orchestrator.dto.generated.MigrationFileExecutionStatus;
import it.gov.pagopa.mypay2pu.orchestrator.dto.generated.MigrationRequestDto;
import it.gov.pagopa.mypay2pu.orchestrator.dto.generated.OrchestrationMode;
import it.gov.pagopa.mypay2pu.orchestrator.exception.BaseBusinessException;
import it.gov.pagopa.mypay2pu.orchestrator.exception.ConflictException;
import it.gov.pagopa.mypay2pu.orchestrator.exception.IllegalStateBusinessException;
import it.gov.pagopa.mypay2pu.orchestrator.exception.InvalidValueException;
import it.gov.pagopa.mypay2pu.orchestrator.model.MigrationFileExecution;
import it.gov.pagopa.mypay2pu.orchestrator.service.MigrationFileExecutionTransferService;
import it.gov.pagopa.mypay2pu.orchestrator.service.MigrationOutcomeFinalizationService;
import it.gov.pagopa.mypay2pu.orchestrator.service.MigrationPlanExecutorService;
import it.gov.pagopa.mypay2pu.orchestrator.service.MigrationToolkitSharedFolderService;
import it.gov.pagopa.mypay2pu.orchestrator.service.TransferOutcomeCollector;
import it.gov.pagopa.mypay2pu.orchestrator.utils.AESUtils;
import it.gov.pagopa.mypay2pu.orchestrator.utils.Constants;
import it.gov.pagopa.pu.migration.dto.generated.UploadMigrationFileResponseDTO;
import it.gov.pagopa.pu.migration.dto.generated.UploadsStatusEnum;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InOrder;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.HttpClientErrorException;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.Month;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AbstractMigrationTransferOperationTest {

  private static final UUID MIGRATION_ID = UUID.fromString("6c4a0f25-3709-43b7-9e03-3d457c7aa14a");
  private static final LocalDateTime STARTED_AT = LocalDateTime.of(2026, Month.NOVEMBER, 11, 10, 55);

  @TempDir
  private Path extractorOutputPath;

  @Mock
  private MigrationFileExecutionTransferService transferServiceMock;
  @Mock
  private PuMigrationService puMigrationServiceMock;
  @Mock
  private UploadMigrationFileResponseDTO uploadResponseMock;
  @Mock
  private TransferOutcomeCollector transferOutcomeCollectorMock;
  @Mock
  private MigrationOperation childOperationMock;
  @Mock
  private MigrationOutcomeFinalizationService outcomeFinalizationServiceMock;

  @AfterEach
  void verifyMocks() {
    ArgumentCaptor<MigrationFileType> finalizedFileType = ArgumentCaptor.forClass(MigrationFileType.class);
    verify(outcomeFinalizationServiceMock, atLeast(0))
      .finalizeNode(eq(MIGRATION_ID), finalizedFileType.capture());
    verifyNoMoreInteractions(
      transferServiceMock,
      puMigrationServiceMock,
      uploadResponseMock,
      transferOutcomeCollectorMock,
      childOperationMock,
      outcomeFinalizationServiceMock
    );
  }

  @Test
  void givenRejectsOnlyWithoutExportedFilesWhenExecuteThenSkipsTransfer() {
    MigrationRequestDto request = request(List.of("ORG_IPA")).orchestrationMode(OrchestrationMode.REJECTS_ONLY);
    when(transferServiceMock.findByMigrationIdAndFileType(MIGRATION_ID, MigrationFileType.ORGANIZATIONS))
      .thenReturn(List.of());

    operation(MigrationFileType.ORGANIZATIONS).execute(request);

    verify(transferServiceMock).findByMigrationIdAndFileType(MIGRATION_ID, MigrationFileType.ORGANIZATIONS);
  }

  @Test
  void givenRejectsOnlyWithExportedFilesWhenExecuteThenCollectsTransferOutcome() {
    MigrationRequestDto request = request(List.of("ORG_IPA")).orchestrationMode(OrchestrationMode.REJECTS_ONLY);
    MigrationFileExecution file = acceptedUploadExecution(
      exportedExecution(MigrationFileType.ORGANIZATIONS, "organizations.zip"));
    when(transferServiceMock.findByMigrationIdAndFileType(MIGRATION_ID, MigrationFileType.ORGANIZATIONS))
      .thenReturn(List.of(file));
    when(outcomeFinalizationServiceMock.finalizeNode(MIGRATION_ID, MigrationFileType.ORGANIZATIONS))
      .thenReturn(List.of(file));

    operation(MigrationFileType.ORGANIZATIONS).execute(request);

    verify(transferServiceMock).findByMigrationIdAndFileType(MIGRATION_ID, MigrationFileType.ORGANIZATIONS);
    verify(transferOutcomeCollectorMock).collect(file);
  }

  @Test
  void givenExportedFileWhenExecuteThenRecordsTimestampsInApplicationTimeZone() throws IOException {
    String dataArchive = "organizations.zip";
    MigrationFileExecution fileExecution = exportedExecution(MigrationFileType.ORGANIZATIONS, dataArchive);
    createArchive(fileExecution, dataArchive);
    MigrationFileExecution acceptedFileExecution =
      stubSuccessfulUpload(fileExecution, MigrationFileType.ORGANIZATIONS, dataArchive);
    AbstractMigrationTransferOperation transferOperation = operation(MigrationFileType.ORGANIZATIONS);
    LocalDateTime before = LocalDateTime.now(Constants.ZONEID);

    transferOperation.execute(request(List.of("ORG_IPA")));

    LocalDateTime after = LocalDateTime.now(Constants.ZONEID);
    verifySuccessfulUpload(MigrationFileType.ORGANIZATIONS, dataArchive, acceptedFileExecution);
    ArgumentCaptor<LocalDateTime> startedAt = ArgumentCaptor.forClass(LocalDateTime.class);
    ArgumentCaptor<LocalDateTime> acceptedAt = ArgumentCaptor.forClass(LocalDateTime.class);
    verify(transferServiceMock).markTransferring(
      eq(fileExecution.getId()), startedAt.capture()
    );
    verify(transferServiceMock).recordUploadAccepted(
      eq(fileExecution.getId()), eq(42L),
      eq(UploadsStatusEnum.UPLOADED), acceptedAt.capture()
    );
    assertFalse(startedAt.getValue().isBefore(before));
    assertFalse(acceptedAt.getValue().isBefore(startedAt.getValue()));
    assertFalse(acceptedAt.getValue().isAfter(after));
  }

  @ParameterizedTest
  @EnumSource(value = MigrationAction.class, names = {"TRANSFER", "COMPLETE"})
  void givenWaitingParentWhenExecuteThenCollectsOutcomeBeforeStartingChild(MigrationAction action) {
    MigrationRequestDto request = request(List.of("ORG_IPA"))
      .action(action)
      .fileTypesToInclude(List.of(MigrationFileType.ORGANIZATIONS, MigrationFileType.ORG_SIL_SERVICES));
    MigrationFileExecution file = acceptedUploadExecution(
      exportedExecution(MigrationFileType.ORGANIZATIONS, "organizations.zip")
    );
    MigrationFileExecution secondFile = acceptedUploadExecution(
      exportedExecution(MigrationFileType.ORGANIZATIONS, "organizations-second.zip")
    );
    when(transferServiceMock.findRequiredByMigrationIdAndFileType(MIGRATION_ID, MigrationFileType.ORGANIZATIONS))
      .thenReturn(List.of(file, secondFile));
    when(outcomeFinalizationServiceMock.finalizeNode(MIGRATION_ID, MigrationFileType.ORGANIZATIONS))
      .thenReturn(List.of(file));
    AbstractMigrationTransferOperation parent = operation(MigrationFileType.ORGANIZATIONS);

    new MigrationPlanExecutorService(Tracer.NOOP).execute(request, Map.of(
      MigrationFileType.ORGANIZATIONS, parent,
      MigrationFileType.ORG_SIL_SERVICES, childOperationMock
    ));

    InOrder order = inOrder(transferServiceMock, transferOutcomeCollectorMock,
      outcomeFinalizationServiceMock, childOperationMock);
    order.verify(transferServiceMock).findRequiredByMigrationIdAndFileType(MIGRATION_ID, MigrationFileType.ORGANIZATIONS);
    order.verify(transferOutcomeCollectorMock).collect(same(file));
    order.verify(transferOutcomeCollectorMock).collect(same(secondFile));
    order.verify(outcomeFinalizationServiceMock).finalizeNode(MIGRATION_ID, MigrationFileType.ORGANIZATIONS);
    order.verify(childOperationMock).execute(request);
    verifyNoInteractions(puMigrationServiceMock);
  }

  @ParameterizedTest
  @EnumSource(value = MigrationAction.class, names = {"TRANSFER", "COMPLETE"})
  void givenParentOutcomeFailureWhenExecuteThenPropagatesFailureAndBlocksChild(MigrationAction action) {
    MigrationRequestDto request = request(List.of("ORG_IPA"))
      .action(action)
      .fileTypesToInclude(List.of(MigrationFileType.ORGANIZATIONS, MigrationFileType.ORG_SIL_SERVICES));
    MigrationFileExecution file = acceptedUploadExecution(
      exportedExecution(MigrationFileType.ORGANIZATIONS, "organizations.zip")
    );
    when(transferServiceMock.findRequiredByMigrationIdAndFileType(MIGRATION_ID, MigrationFileType.ORGANIZATIONS))
      .thenReturn(List.of(file));
    AbstractMigrationTransferOperation parent = operation(MigrationFileType.ORGANIZATIONS);
    ConflictException failure = new ConflictException("TRANSFER_OUTCOME_PU_FAILED", "PU processing failed");
    doThrow(failure).when(transferOutcomeCollectorMock).collect(same(file));
    MigrationPlanExecutorService executor = new MigrationPlanExecutorService(Tracer.NOOP);
    Map<MigrationFileType, MigrationOperation> operations = Map.of(
      MigrationFileType.ORGANIZATIONS, parent,
      MigrationFileType.ORG_SIL_SERVICES, childOperationMock
    );

    ConflictException thrown = assertThrows(ConflictException.class, () -> executor.execute(request, operations));

    assertSame(failure, thrown);
    verify(transferServiceMock).findRequiredByMigrationIdAndFileType(MIGRATION_ID, MigrationFileType.ORGANIZATIONS);
    verify(transferOutcomeCollectorMock).collect(same(file));
    verifyNoInteractions(childOperationMock, puMigrationServiceMock);
  }

  @ParameterizedTest
  @EnumSource(value = MigrationAction.class, names = {"TRANSFER", "COMPLETE"})
  void givenFailedFinalizedOutcomeWhenExecuteThenThrowsBeforeReturning(MigrationAction action) {
    MigrationFileExecution pending = acceptedUploadExecution(
      exportedExecution(MigrationFileType.ORGANIZATIONS, "organizations.zip")
    );
    MigrationFileExecution failed = exportedExecution(MigrationFileType.ORGANIZATIONS, "organizations.zip");
    failed.setStatus(MigrationFileExecutionStatus.FAILED);
    failed.setUploadId(42L);
    when(transferServiceMock.findRequiredByMigrationIdAndFileType(MIGRATION_ID, MigrationFileType.ORGANIZATIONS))
      .thenReturn(List.of(pending));
    when(outcomeFinalizationServiceMock.finalizeNode(MIGRATION_ID, MigrationFileType.ORGANIZATIONS))
      .thenReturn(List.of(failed));
    AbstractMigrationTransferOperation transferOperation = operation(MigrationFileType.ORGANIZATIONS);
    MigrationRequestDto request = request(List.of("ORG_IPA")).action(action);

    IllegalStateBusinessException failure = assertThrows(IllegalStateBusinessException.class,
      () -> transferOperation.execute(request));

    assertEquals("TRANSFER_OUTCOME_DETAIL_FAILED", failure.getCode());
    verify(transferServiceMock).findRequiredByMigrationIdAndFileType(MIGRATION_ID, MigrationFileType.ORGANIZATIONS);
    InOrder order = inOrder(transferOutcomeCollectorMock, outcomeFinalizationServiceMock);
    order.verify(transferOutcomeCollectorMock).collect(same(pending));
    order.verify(outcomeFinalizationServiceMock).finalizeNode(MIGRATION_ID, MigrationFileType.ORGANIZATIONS);
  }

  @Test
  void givenOrganizationDataAndErrorsArchivesWhenExecuteThenUploadsOnlyDataWithBrokerIpa() throws IOException {
    String dataArchive = "PT_MYPAY2PU_DEV-ORGANIZATIONS-20261111105510-1_0.zip";
    MigrationFileExecution fileExecution = exportedExecution(
      MigrationFileType.ORGANIZATIONS,
      dataArchive + ",PT_MYPAY2PU_DEV-ORGANIZATIONS-20261111105510-1_0.errors.zip"
    );
    MigrationFileExecution acceptedFileExecution = acceptedUploadExecution(fileExecution);
    createArchive(fileExecution, dataArchive);
    when(transferServiceMock.findRequiredByMigrationIdAndFileType(MIGRATION_ID, MigrationFileType.ORGANIZATIONS)).thenReturn(List.of(fileExecution));
    when(transferServiceMock.markTransferring(
      eq(fileExecution.getId()), argThat(Objects::nonNull)
    )).thenReturn(fileExecution);
    when(transferServiceMock.recordUploadAccepted(
      eq(fileExecution.getId()),
      eq(42L),
      eq(UploadsStatusEnum.UPLOADED),
      argThat(Objects::nonNull)
    )).thenReturn(acceptedFileExecution);
    when(uploadResponseMock.getUploadId()).thenReturn(42L);
    when(puMigrationServiceMock.uploadMigrationFile(
      eq(MigrationFileType.ORGANIZATIONS),
      argThat(resource -> dataArchive.equals(resource.getFilename()) && resource.exists())
    )).thenReturn(uploadResponseMock);

    operation(MigrationFileType.ORGANIZATIONS).execute(request(List.of("ORG_IPA")));

    verify(transferServiceMock).findRequiredByMigrationIdAndFileType(MIGRATION_ID, MigrationFileType.ORGANIZATIONS);
    verify(transferServiceMock).markTransferring(
      eq(fileExecution.getId()), argThat(Objects::nonNull)
    );
    verify(transferServiceMock).recordUploadAccepted(
      eq(fileExecution.getId()),
      eq(42L),
      eq(UploadsStatusEnum.UPLOADED),
      argThat(Objects::nonNull)
    );
    verify(puMigrationServiceMock).uploadMigrationFile(
      eq(MigrationFileType.ORGANIZATIONS),
      argThat(resource -> dataArchive.equals(resource.getFilename()) && resource.exists())
    );
    verify(uploadResponseMock).getUploadId();
    verify(transferOutcomeCollectorMock).collect(same(acceptedFileExecution));
  }

  @Test
  void givenMultipleDataArchivesWhenExecuteThenPersistsFailureWithoutUploading() {
    MigrationFileExecution fileExecution = exportedExecution(
      MigrationFileType.PAYMENTS_REPORTING_MYPAY,
      "R_LOMBAR-PAYMENTS_REPORTING_MYPAY-1.zip,IPACODE1-PAYMENTS_REPORTING_MYPAY-2.zip"
    );
    when(transferServiceMock.findRequiredByMigrationIdAndFileType(MIGRATION_ID, MigrationFileType.PAYMENTS_REPORTING_MYPAY))
      .thenReturn(List.of(fileExecution));
    when(transferServiceMock.markTransferFailed(
      fileExecution.getId(),
      "TRANSFER_MULTIPLE_ARCHIVES_NOT_SUPPORTED",
      "Expected one data archive for migration %s and file type PAYMENTS_REPORTING_MYPAY, found 2"
        .formatted(MIGRATION_ID)
    )).thenReturn(fileExecution);

    AbstractMigrationTransferOperation transferOperation =
      operation(MigrationFileType.PAYMENTS_REPORTING_MYPAY);
    MigrationRequestDto migrationRequest = request(List.of("R_LOMBAR", "IPACODE1"));
    InvalidValueException exception = assertThrows(
      InvalidValueException.class,
      () -> transferOperation.execute(migrationRequest)
    );

    assertEquals("TRANSFER_MULTIPLE_ARCHIVES_NOT_SUPPORTED", exception.getCode());
    verify(transferServiceMock).findRequiredByMigrationIdAndFileType(MIGRATION_ID, MigrationFileType.PAYMENTS_REPORTING_MYPAY);
    verify(transferServiceMock).markTransferFailed(
      fileExecution.getId(),
      "TRANSFER_MULTIPLE_ARCHIVES_NOT_SUPPORTED",
      "Expected one data archive for migration %s and file type PAYMENTS_REPORTING_MYPAY, found 2"
        .formatted(MIGRATION_ID)
    );
  }

  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  void givenEncryptedArchiveWhenExecuteThenResourceCanBeReadAgainAndTemporaryFileIsRemoved(boolean uploadSucceeds)
    throws IOException {
    String archiveName = "organizations.zip";
    MigrationFileExecution execution = exportedExecution(MigrationFileType.ORGANIZATIONS, archiveName);
    createArchive(execution, archiveName);
    Path original = extractorOutputPath.resolve(execution.getExtractionId()).resolve(archiveName);
    Files.writeString(original, "archive content");
    Path cipher = AESUtils.encrypt("password", original.toFile()).toPath();
    Files.delete(original);

    when(transferServiceMock.findRequiredByMigrationIdAndFileType(MIGRATION_ID, MigrationFileType.ORGANIZATIONS))
      .thenReturn(List.of(execution));
    stubTransferClaim(execution);
    MigrationFileExecution accepted = acceptedUploadExecution(execution);
    if (uploadSucceeds) {
      when(uploadResponseMock.getUploadId()).thenReturn(42L);
      when(transferServiceMock.recordUploadAccepted(eq(execution.getId()), eq(42L),
        eq(UploadsStatusEnum.UPLOADED), argThat(Objects::nonNull))).thenReturn(accepted);
    } else {
      when(transferServiceMock.markTransferFailed(execution.getId(), "TRANSFER_FAILED", "upload failed"))
        .thenReturn(execution);
    }
    when(puMigrationServiceMock.uploadMigrationFile(eq(MigrationFileType.ORGANIZATIONS),
      argThat(resource -> archiveName.equals(resource.getFilename()))))
      .thenAnswer(invocation -> {
        Resource resource = invocation.getArgument(1);
        assertEquals(archiveName, resource.getFilename());
        for (int attempt = 0; attempt < 2; attempt++) {
          try (var input = resource.getInputStream()) {
            assertEquals("archive content", new String(input.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8));
          }
        }
        if (!uploadSucceeds) {
          throw new IllegalStateException("upload failed");
        }
        return uploadResponseMock;
      });

    AbstractMigrationTransferOperation operation = operation(MigrationFileType.ORGANIZATIONS, true);
    MigrationRequestDto migrationRequest = request(List.of("ORG_IPA"));
    if (uploadSucceeds) {
      operation.execute(migrationRequest);
      verify(uploadResponseMock).getUploadId();
      verify(transferServiceMock).recordUploadAccepted(eq(execution.getId()), eq(42L),
        eq(UploadsStatusEnum.UPLOADED), argThat(Objects::nonNull));
      verify(transferOutcomeCollectorMock).collect(same(accepted));
    } else {
      assertThrows(IllegalStateException.class, () -> operation.execute(migrationRequest));
      verify(transferServiceMock).markTransferFailed(execution.getId(), "TRANSFER_FAILED", "upload failed");
    }
    verify(transferServiceMock).findRequiredByMigrationIdAndFileType(MIGRATION_ID, MigrationFileType.ORGANIZATIONS);
    verifyTransferClaim(execution.getId());
    ArgumentCaptor<Resource> uploaded = ArgumentCaptor.forClass(Resource.class);
    verify(puMigrationServiceMock).uploadMigrationFile(eq(MigrationFileType.ORGANIZATIONS), uploaded.capture());
    Path temporaryFile = uploaded.getValue().getFile().toPath();
    assertEquals(original, temporaryFile);
    assertFalse(Files.exists(temporaryFile));
    assertTrue(Files.isDirectory(temporaryFile.getParent()));
    assertTrue(Files.exists(cipher));
  }

  @Test
  void givenEncryptedArchiveWhenExecuteAndTransferClaimFailsThenRemovesTemporaryFile() throws IOException {
    String archiveName = "organizations.zip";
    MigrationFileExecution execution = exportedExecution(MigrationFileType.ORGANIZATIONS, archiveName);
    createArchive(execution, archiveName);
    Path original = extractorOutputPath.resolve(execution.getExtractionId()).resolve(archiveName);
    Path cipher = AESUtils.encrypt("password", original.toFile()).toPath();
    Files.delete(original);
    when(transferServiceMock.findRequiredByMigrationIdAndFileType(MIGRATION_ID, MigrationFileType.ORGANIZATIONS))
      .thenReturn(List.of(execution));
    when(transferServiceMock.markTransferring(eq(execution.getId()), argThat(Objects::nonNull)))
      .thenThrow(new IllegalStateException("claim failed"));
    AbstractMigrationTransferOperation operation = operation(MigrationFileType.ORGANIZATIONS, true);
    MigrationRequestDto migrationRequest = request(List.of("ORG_IPA"));

    assertThrows(IllegalStateException.class, () -> operation.execute(migrationRequest));

    verify(transferServiceMock).findRequiredByMigrationIdAndFileType(MIGRATION_ID, MigrationFileType.ORGANIZATIONS);
    verifyTransferClaim(execution.getId());
    try (var paths = Files.list(extractorOutputPath)) {
      assertEquals(List.of(extractorOutputPath.resolve(execution.getExtractionId())), paths.toList());
    }
    assertFalse(Files.exists(original));
    assertTrue(Files.exists(cipher));
  }

  @Test
  void givenPaymentReportingArchiveWithMultipleIpaCodesWhenExecuteThenUsesBrokerIpa() throws IOException {
    String dataArchive = "PT_MYPAY2PU_DEV-BROKER_IPA-PAYMENTS_REPORTING_MYPAY-20261111105512-part001-1.0.zip";
    MigrationFileExecution fileExecution = exportedExecution(
      MigrationFileType.PAYMENTS_REPORTING_MYPAY,
      dataArchive + ",PT_MYPAY2PU_DEV-BROKER_IPA-PAYMENTS_REPORTING_MYPAY-20261111105512-1.0.errors.zip"
    );
    MigrationFileExecution acceptedFileExecution = acceptedUploadExecution(fileExecution);
    createArchive(fileExecution, dataArchive);
    when(transferServiceMock.findRequiredByMigrationIdAndFileType(MIGRATION_ID, MigrationFileType.PAYMENTS_REPORTING_MYPAY))
      .thenReturn(List.of(fileExecution));
    when(transferServiceMock.markTransferring(
      eq(fileExecution.getId()), argThat(Objects::nonNull)
    )).thenReturn(fileExecution);
    when(transferServiceMock.recordUploadAccepted(
      eq(fileExecution.getId()),
      eq(42L),
      eq(UploadsStatusEnum.UPLOADED),
      argThat(Objects::nonNull)
    )).thenReturn(acceptedFileExecution);
    when(uploadResponseMock.getUploadId()).thenReturn(42L);
    when(puMigrationServiceMock.uploadMigrationFile(
      eq(MigrationFileType.PAYMENTS_REPORTING_MYPAY),
      argThat(resource -> dataArchive.equals(resource.getFilename()) && resource.exists())
    )).thenReturn(uploadResponseMock);

    operation(MigrationFileType.PAYMENTS_REPORTING_MYPAY)
      .execute(request(List.of("R_LOMBAR", "IPACODE1")));

    verify(transferServiceMock).findRequiredByMigrationIdAndFileType(MIGRATION_ID, MigrationFileType.PAYMENTS_REPORTING_MYPAY);
    verify(transferServiceMock).markTransferring(
      eq(fileExecution.getId()), argThat(Objects::nonNull)
    );
    verify(transferServiceMock).recordUploadAccepted(
      eq(fileExecution.getId()),
      eq(42L),
      eq(UploadsStatusEnum.UPLOADED),
      argThat(Objects::nonNull)
    );
    verify(puMigrationServiceMock).uploadMigrationFile(
      eq(MigrationFileType.PAYMENTS_REPORTING_MYPAY),
      argThat(resource -> dataArchive.equals(resource.getFilename()) && resource.exists())
    );
    verify(uploadResponseMock).getUploadId();
    verify(transferOutcomeCollectorMock).collect(same(acceptedFileExecution));
  }

  @Test
  void givenWaitingPuExecutionWhenExecuteThenDoesNotSubmitDuplicateUpload() {
    MigrationFileExecution fileExecution = exportedExecution(
      MigrationFileType.ORGANIZATIONS,
      "organizations.zip"
    );
    fileExecution.setStatus(MigrationFileExecutionStatus.WAITING_PU);
    fileExecution.setUploadId(42L);
    when(transferServiceMock.findRequiredByMigrationIdAndFileType(MIGRATION_ID, MigrationFileType.ORGANIZATIONS)).thenReturn(List.of(fileExecution));

    operation(MigrationFileType.ORGANIZATIONS).execute(request(List.of("ORG_IPA")));

    verify(transferServiceMock).findRequiredByMigrationIdAndFileType(MIGRATION_ID, MigrationFileType.ORGANIZATIONS);
    verify(transferOutcomeCollectorMock).collect(same(fileExecution));
  }

  @Test
  void givenWaitingPuExecutionWithoutDetailsWhenExecuteThenLeavesEvidenceToCollector() {
    MigrationFileExecution fileExecution = exportedExecution(
      MigrationFileType.ORGANIZATIONS,
      "organizations.zip"
    );
    fileExecution.setStatus(MigrationFileExecutionStatus.WAITING_PU);
    fileExecution.setUploadId(42L);
    when(transferServiceMock.findRequiredByMigrationIdAndFileType(MIGRATION_ID, MigrationFileType.ORGANIZATIONS)).thenReturn(List.of(fileExecution));

    AbstractMigrationTransferOperation operation = operation(MigrationFileType.ORGANIZATIONS);
    MigrationRequestDto request = request(List.of("ORG_IPA"));

    operation.execute(request);
    operation.execute(request);

    assertEquals(MigrationFileExecutionStatus.WAITING_PU, fileExecution.getStatus());
    assertEquals(42L, fileExecution.getUploadId());
    verify(transferServiceMock, times(2)).findRequiredByMigrationIdAndFileType(MIGRATION_ID, MigrationFileType.ORGANIZATIONS);
    verify(transferOutcomeCollectorMock, times(2)).collect(same(fileExecution));
  }

  @Test
  void givenAcceptedUploadWhenExecuteThenDoesNotFetchPuDetails() throws IOException {
    String dataArchive = "organizations.zip";
    MigrationFileExecution fileExecution = exportedExecution(MigrationFileType.ORGANIZATIONS, dataArchive);
    MigrationFileExecution acceptedFileExecution = acceptedUploadExecution(fileExecution);
    createArchive(fileExecution, dataArchive);
    when(transferServiceMock.findRequiredByMigrationIdAndFileType(MIGRATION_ID, MigrationFileType.ORGANIZATIONS)).thenReturn(List.of(fileExecution));
    when(transferServiceMock.markTransferring(
      eq(fileExecution.getId()), argThat(Objects::nonNull)
    )).thenReturn(fileExecution);
    when(transferServiceMock.recordUploadAccepted(
      eq(fileExecution.getId()),
      eq(42L),
      eq(UploadsStatusEnum.UPLOADED),
      argThat(Objects::nonNull)
    )).thenReturn(acceptedFileExecution);
    when(uploadResponseMock.getUploadId()).thenReturn(42L);
    when(puMigrationServiceMock.uploadMigrationFile(
      eq(MigrationFileType.ORGANIZATIONS),
      argThat(resource -> dataArchive.equals(resource.getFilename()) && resource.exists())
    )).thenReturn(uploadResponseMock);

    AbstractMigrationTransferOperation transferOperation = operation(MigrationFileType.ORGANIZATIONS);
    MigrationRequestDto migrationRequest = request(List.of("ORG_IPA"));
    transferOperation.execute(migrationRequest);

    verify(transferServiceMock).findRequiredByMigrationIdAndFileType(MIGRATION_ID, MigrationFileType.ORGANIZATIONS);
    verify(transferServiceMock).markTransferring(
      eq(fileExecution.getId()), argThat(Objects::nonNull)
    );
    verify(transferServiceMock).recordUploadAccepted(
      eq(fileExecution.getId()),
      eq(42L),
      eq(UploadsStatusEnum.UPLOADED),
      argThat(Objects::nonNull)
    );
    verify(transferServiceMock, never()).markTransferFailed(
      fileExecution.getId(), "TRANSFER_FAILED", "PU details unavailable"
    );
    verify(puMigrationServiceMock).uploadMigrationFile(
      eq(MigrationFileType.ORGANIZATIONS),
      argThat(resource -> dataArchive.equals(resource.getFilename()) && resource.exists())
    );
    verify(uploadResponseMock).getUploadId();
    verify(transferOutcomeCollectorMock).collect(same(acceptedFileExecution));
    InOrder order = inOrder(transferServiceMock, transferOutcomeCollectorMock);
    order.verify(transferServiceMock).recordUploadAccepted(
      eq(fileExecution.getId()), eq(42L),
      eq(UploadsStatusEnum.UPLOADED), argThat(Objects::nonNull)
    );
    order.verify(transferOutcomeCollectorMock).collect(same(acceptedFileExecution));
  }

  @Test
  void givenAcceptedUploadAndOutcomeFailureWhenExecuteThenPropagatesWithoutMarkingUploadFailed() throws IOException {
    String dataArchive = "organizations.zip";
    MigrationFileExecution fileExecution = exportedExecution(MigrationFileType.ORGANIZATIONS, dataArchive);
    createArchive(fileExecution, dataArchive);
    MigrationFileExecution acceptedFileExecution =
      stubSuccessfulUpload(fileExecution, MigrationFileType.ORGANIZATIONS, dataArchive);
    ConflictException failure = new ConflictException("TRANSFER_OUTCOME_PU_FAILED", "PU processing failed");
    doThrow(failure).when(transferOutcomeCollectorMock).collect(same(acceptedFileExecution));
    AbstractMigrationTransferOperation transferOperation = operation(MigrationFileType.ORGANIZATIONS);
    MigrationRequestDto migrationRequest = request(List.of("ORG_IPA"));

    ConflictException thrown = assertThrows(ConflictException.class, () -> transferOperation.execute(migrationRequest));

    assertSame(failure, thrown);
    verifySuccessfulUpload(MigrationFileType.ORGANIZATIONS, dataArchive, acceptedFileExecution);
  }

  @Test
  void givenUploadResponseWithoutIdWhenExecuteThenPersistsTransferFailure() throws IOException {
    String dataArchive = "organizations.zip";
    MigrationFileExecution fileExecution = exportedExecution(MigrationFileType.ORGANIZATIONS, dataArchive);
    createArchive(fileExecution, dataArchive);
    when(transferServiceMock.findRequiredByMigrationIdAndFileType(MIGRATION_ID, MigrationFileType.ORGANIZATIONS)).thenReturn(List.of(fileExecution));
    when(transferServiceMock.markTransferring(
      eq(fileExecution.getId()), argThat(Objects::nonNull)
    )).thenReturn(fileExecution);
    when(transferServiceMock.markTransferFailed(
      fileExecution.getId(),
      "TRANSFER_INVALID_UPLOAD_RESPONSE",
      "PU returned no valid upload ID for migration %s and file type ORGANIZATIONS".formatted(MIGRATION_ID)
    )).thenReturn(fileExecution);
    when(uploadResponseMock.getUploadId()).thenReturn(null);
    when(puMigrationServiceMock.uploadMigrationFile(
      eq(MigrationFileType.ORGANIZATIONS),
      argThat(resource -> dataArchive.equals(resource.getFilename()) && resource.exists())
    )).thenReturn(uploadResponseMock);

    AbstractMigrationTransferOperation transferOperation = operation(MigrationFileType.ORGANIZATIONS);
    MigrationRequestDto migrationRequest = request(List.of("ORG_IPA"));
    InvalidValueException exception = assertThrows(
      InvalidValueException.class,
      () -> transferOperation.execute(migrationRequest)
    );

    assertEquals("TRANSFER_INVALID_UPLOAD_RESPONSE", exception.getCode());
    verify(transferServiceMock).findRequiredByMigrationIdAndFileType(MIGRATION_ID, MigrationFileType.ORGANIZATIONS);
    verify(transferServiceMock).markTransferring(
      eq(fileExecution.getId()), argThat(Objects::nonNull)
    );
    verify(transferServiceMock).markTransferFailed(
      fileExecution.getId(),
      "TRANSFER_INVALID_UPLOAD_RESPONSE",
      "PU returned no valid upload ID for migration %s and file type ORGANIZATIONS".formatted(MIGRATION_ID)
    );
    verify(puMigrationServiceMock).uploadMigrationFile(
      eq(MigrationFileType.ORGANIZATIONS),
      argThat(resource -> dataArchive.equals(resource.getFilename()) && resource.exists())
    );
    verify(uploadResponseMock).getUploadId();
  }

  @Test
  void givenMultipleTerminalExecutionsWhenExecuteThenCollectsEachOutcome() {
    MigrationFileExecution first = exportedExecution(MigrationFileType.ORGANIZATIONS, "first.zip");
    MigrationFileExecution second = exportedExecution(MigrationFileType.ORGANIZATIONS, "second.zip");
    first.setStatus(MigrationFileExecutionStatus.COMPLETED);
    second.setStatus(MigrationFileExecutionStatus.WARNING);
    when(transferServiceMock.findRequiredByMigrationIdAndFileType(MIGRATION_ID, MigrationFileType.ORGANIZATIONS))
      .thenReturn(List.of(first, second));

    operation(MigrationFileType.ORGANIZATIONS).execute(request(List.of("ORG_IPA")));

    verify(transferServiceMock).findRequiredByMigrationIdAndFileType(MIGRATION_ID, MigrationFileType.ORGANIZATIONS);
    InOrder order = inOrder(transferOutcomeCollectorMock);
    order.verify(transferOutcomeCollectorMock).collect(first);
    order.verify(transferOutcomeCollectorMock).collect(second);
  }

  @Test
  void givenMultipleExportedExecutionsWhenExecuteThenTransfersEachById() throws IOException {
    MigrationFileExecution first = exportedExecution(MigrationFileType.ORGANIZATIONS, "first.zip");
    MigrationFileExecution second = exportedExecution(MigrationFileType.ORGANIZATIONS, "second.zip");
    MigrationFileExecution firstAccepted = acceptedUploadExecution(first);
    MigrationFileExecution secondAccepted = acceptedUploadExecution(second);
    firstAccepted.setUploadId(41L);
    createArchive(first, "first.zip");
    createArchive(second, "second.zip");
    when(transferServiceMock.findRequiredByMigrationIdAndFileType(MIGRATION_ID, MigrationFileType.ORGANIZATIONS))
      .thenReturn(List.of(first, second));
    stubTransferClaim(first);
    stubTransferClaim(second);
    when(transferServiceMock.recordUploadAccepted(
      eq(first.getId()), eq(41L), eq(UploadsStatusEnum.UPLOADED), argThat(Objects::nonNull)
    )).thenReturn(firstAccepted);
    when(transferServiceMock.recordUploadAccepted(
      eq(second.getId()), eq(42L), eq(UploadsStatusEnum.UPLOADED), argThat(Objects::nonNull)
    )).thenReturn(secondAccepted);
    when(puMigrationServiceMock.uploadMigrationFile(
      eq(MigrationFileType.ORGANIZATIONS), argThat(resource -> resource != null && "first.zip".equals(resource.getFilename()))
    )).thenReturn(uploadResponseMock);
    when(puMigrationServiceMock.uploadMigrationFile(
      eq(MigrationFileType.ORGANIZATIONS), argThat(resource -> resource != null && "second.zip".equals(resource.getFilename()))
    )).thenReturn(uploadResponseMock);
    when(uploadResponseMock.getUploadId()).thenReturn(41L, 42L);

    operation(MigrationFileType.ORGANIZATIONS).execute(request(List.of("ORG_IPA")));

    InOrder order = inOrder(transferServiceMock, transferOutcomeCollectorMock);
    order.verify(transferServiceMock).findRequiredByMigrationIdAndFileType(MIGRATION_ID, MigrationFileType.ORGANIZATIONS);
    order.verify(transferServiceMock).markTransferring(eq(first.getId()), argThat(Objects::nonNull));
    order.verify(transferServiceMock).recordUploadAccepted(
      eq(first.getId()), eq(41L), eq(UploadsStatusEnum.UPLOADED), argThat(Objects::nonNull)
    );
    order.verify(transferOutcomeCollectorMock).collect(firstAccepted);
    order.verify(transferServiceMock).markTransferring(eq(second.getId()), argThat(Objects::nonNull));
    order.verify(transferServiceMock).recordUploadAccepted(
      eq(second.getId()), eq(42L), eq(UploadsStatusEnum.UPLOADED), argThat(Objects::nonNull)
    );
    order.verify(transferOutcomeCollectorMock).collect(secondAccepted);
    verify(puMigrationServiceMock).uploadMigrationFile(
      eq(MigrationFileType.ORGANIZATIONS), argThat(resource -> resource != null && "first.zip".equals(resource.getFilename()))
    );
    verify(puMigrationServiceMock).uploadMigrationFile(
      eq(MigrationFileType.ORGANIZATIONS), argThat(resource -> resource != null && "second.zip".equals(resource.getFilename()))
    );
    verify(uploadResponseMock, times(2)).getUploadId();
  }

  @ParameterizedTest
  @EnumSource(value = MigrationFileExecutionStatus.class, names = {"COMPLETED", "WARNING"})
  void givenTerminalExecutionWhenExecuteThenDoesNotSubmitDuplicateUpload(MigrationFileExecutionStatus status) {
    MigrationFileExecution fileExecution = exportedExecution(MigrationFileType.ORGANIZATIONS, "organizations.zip");
    fileExecution.setStatus(status);
    when(transferServiceMock.findRequiredByMigrationIdAndFileType(MIGRATION_ID, MigrationFileType.ORGANIZATIONS)).thenReturn(List.of(fileExecution));

    operation(MigrationFileType.ORGANIZATIONS).execute(request(List.of("ORG_IPA")));

    verify(transferServiceMock).findRequiredByMigrationIdAndFileType(MIGRATION_ID, MigrationFileType.ORGANIZATIONS);
    verify(transferOutcomeCollectorMock).collect(same(fileExecution));
  }

  @Test
  void givenFailedExecutionWithAcceptedUploadWhenExecuteThenResumesOutcomeCollection() {
    MigrationFileExecution fileExecution = acceptedUploadExecution(
      exportedExecution(MigrationFileType.ORGANIZATIONS, "organizations.zip")
    );
    fileExecution.setStatus(MigrationFileExecutionStatus.FAILED);
    when(transferServiceMock.findRequiredByMigrationIdAndFileType(MIGRATION_ID, MigrationFileType.ORGANIZATIONS))
      .thenReturn(List.of(fileExecution));
    when(outcomeFinalizationServiceMock.finalizeNode(MIGRATION_ID, MigrationFileType.ORGANIZATIONS))
      .thenReturn(List.of());

    operation(MigrationFileType.ORGANIZATIONS).execute(request(List.of("ORG_IPA")));

    verify(transferServiceMock).findRequiredByMigrationIdAndFileType(MIGRATION_ID, MigrationFileType.ORGANIZATIONS);
    verify(transferOutcomeCollectorMock).collect(same(fileExecution));
    verify(outcomeFinalizationServiceMock).finalizeNode(MIGRATION_ID, MigrationFileType.ORGANIZATIONS);
    verifyNoInteractions(puMigrationServiceMock);
  }

  @Test
  void givenAcceptedUploadWithStoredUploadFailureWhenExecuteThenRejectsFailedExecution() {
    MigrationFileExecution fileExecution = acceptedUploadExecution(
      exportedExecution(MigrationFileType.ORGANIZATIONS, "organizations.zip")
    );
    fileExecution.setStatus(MigrationFileExecutionStatus.FAILED);
    fileExecution.setUploadErrorCode("UPLOAD_REJECTED");
    fileExecution.setUploadErrorMsg("PU rejected upload");
    when(transferServiceMock.findRequiredByMigrationIdAndFileType(MIGRATION_ID, MigrationFileType.ORGANIZATIONS))
      .thenReturn(List.of(fileExecution));
    AbstractMigrationTransferOperation transferOperation = operation(MigrationFileType.ORGANIZATIONS);
    MigrationRequestDto migrationRequest = request(List.of("ORG_IPA"));

    ConflictException failure = assertThrows(ConflictException.class,
      () -> transferOperation.execute(migrationRequest));

    assertEquals("UPLOAD_REJECTED", failure.getCode());
    assertEquals("PU rejected upload", failure.getMessage());
    verify(transferServiceMock).findRequiredByMigrationIdAndFileType(MIGRATION_ID, MigrationFileType.ORGANIZATIONS);
  }

  @Test
  void givenAcceptedUploadWithStoredExtractionFailureWhenExecuteThenRejectsFailedExecution() {
    MigrationFileExecution fileExecution = acceptedUploadExecution(
      exportedExecution(MigrationFileType.ORGANIZATIONS, "organizations.zip")
    );
    fileExecution.setStatus(MigrationFileExecutionStatus.FAILED);
    fileExecution.setExtractionErrorCode("EXTRACTION_FAILED");
    fileExecution.setExtractionErrorMsg("Extractor failed");
    when(transferServiceMock.findRequiredByMigrationIdAndFileType(MIGRATION_ID, MigrationFileType.ORGANIZATIONS))
      .thenReturn(List.of(fileExecution));
    AbstractMigrationTransferOperation transferOperation = operation(MigrationFileType.ORGANIZATIONS);
    MigrationRequestDto migrationRequest = request(List.of("ORG_IPA"));

    ConflictException failure = assertThrows(ConflictException.class,
      () -> transferOperation.execute(migrationRequest));

    assertEquals("EXTRACTION_FAILED", failure.getCode());
    assertEquals("Extractor failed", failure.getMessage());
    verify(transferServiceMock).findRequiredByMigrationIdAndFileType(MIGRATION_ID, MigrationFileType.ORGANIZATIONS);
  }

  @Test
  void givenTransferringExecutionWhenExecuteThenThrowsConflict() {
    MigrationFileExecution fileExecution = exportedExecution(MigrationFileType.ORGANIZATIONS, "organizations.zip");
    fileExecution.setStatus(MigrationFileExecutionStatus.TRANSFERING);
    when(transferServiceMock.findRequiredByMigrationIdAndFileType(MIGRATION_ID, MigrationFileType.ORGANIZATIONS)).thenReturn(List.of(fileExecution));

    AbstractMigrationTransferOperation transferOperation = operation(MigrationFileType.ORGANIZATIONS);
    MigrationRequestDto migrationRequest = request(List.of("ORG_IPA"));
    ConflictException exception = assertThrows(
      ConflictException.class,
      () -> transferOperation.execute(migrationRequest)
    );

    assertEquals("INVALID_MIGRATION_FILE_EXECUTION_TRANSITION", exception.getCode());
    verify(transferServiceMock).findRequiredByMigrationIdAndFileType(MIGRATION_ID, MigrationFileType.ORGANIZATIONS);
  }

  @ParameterizedTest
  @EnumSource(value = MigrationFileExecutionStatus.class, names = {"PENDING", "EXPORTING"})
  void givenExecutionNotReadyForTransferWhenExecuteThenThrowsConflict(MigrationFileExecutionStatus status) {
    MigrationFileExecution fileExecution = exportedExecution(MigrationFileType.ORGANIZATIONS, "organizations.zip");
    fileExecution.setStatus(status);
    when(transferServiceMock.findRequiredByMigrationIdAndFileType(MIGRATION_ID, MigrationFileType.ORGANIZATIONS)).thenReturn(List.of(fileExecution));

    AbstractMigrationTransferOperation transferOperation = operation(MigrationFileType.ORGANIZATIONS);
    MigrationRequestDto migrationRequest = request(List.of("ORG_IPA"));
    ConflictException exception = assertThrows(
      ConflictException.class,
      () -> transferOperation.execute(migrationRequest)
    );

    assertEquals("TRANSFER_FILE_NOT_READY", exception.getCode());
    verify(transferServiceMock).findRequiredByMigrationIdAndFileType(MIGRATION_ID, MigrationFileType.ORGANIZATIONS);
  }

  @Test
  void givenFailedExecutionWhenExecuteThenThrowsStoredUploadFailure() {
    MigrationFileExecution fileExecution = exportedExecution(MigrationFileType.ORGANIZATIONS, "organizations.zip");
    fileExecution.setStatus(MigrationFileExecutionStatus.FAILED);
    fileExecution.setUploadErrorCode("UPLOAD_REJECTED");
    fileExecution.setUploadErrorMsg("PU rejected the archive");
    when(transferServiceMock.findRequiredByMigrationIdAndFileType(MIGRATION_ID, MigrationFileType.ORGANIZATIONS)).thenReturn(List.of(fileExecution));

    AbstractMigrationTransferOperation transferOperation = operation(MigrationFileType.ORGANIZATIONS);
    MigrationRequestDto migrationRequest = request(List.of("ORG_IPA"));
    ConflictException exception = assertThrows(
      ConflictException.class,
      () -> transferOperation.execute(migrationRequest)
    );

    assertEquals("UPLOAD_REJECTED", exception.getCode());
    assertEquals("PU rejected the archive", exception.getMessage());
    verify(transferServiceMock).findRequiredByMigrationIdAndFileType(MIGRATION_ID, MigrationFileType.ORGANIZATIONS);
  }

  @Test
  void givenFailedExecutionWithExtractionFailureWhenExecuteThenThrowsExtractionFailure() {
    MigrationFileExecution fileExecution = exportedExecution(MigrationFileType.ORGANIZATIONS, "organizations.zip");
    fileExecution.setStatus(MigrationFileExecutionStatus.FAILED);
    fileExecution.setExtractionErrorCode("EXTRACTION_FAILED");
    fileExecution.setExtractionErrorMsg("Extractor failed");
    when(transferServiceMock.findRequiredByMigrationIdAndFileType(MIGRATION_ID, MigrationFileType.ORGANIZATIONS)).thenReturn(List.of(fileExecution));

    AbstractMigrationTransferOperation transferOperation = operation(MigrationFileType.ORGANIZATIONS);
    MigrationRequestDto migrationRequest = request(List.of("ORG_IPA"));
    ConflictException exception = assertThrows(
      ConflictException.class,
      () -> transferOperation.execute(migrationRequest)
    );

    assertEquals("EXTRACTION_FAILED", exception.getCode());
    assertEquals("Extractor failed", exception.getMessage());
    verify(transferServiceMock).findRequiredByMigrationIdAndFileType(MIGRATION_ID, MigrationFileType.ORGANIZATIONS);
  }

  @Test
  void givenFailedExecutionWithoutStoredErrorsWhenExecuteThenUsesDefaultFailure() {
    MigrationFileExecution fileExecution = exportedExecution(MigrationFileType.ORGANIZATIONS, "organizations.zip");
    fileExecution.setStatus(MigrationFileExecutionStatus.FAILED);
    when(transferServiceMock.findRequiredByMigrationIdAndFileType(MIGRATION_ID, MigrationFileType.ORGANIZATIONS)).thenReturn(List.of(fileExecution));

    AbstractMigrationTransferOperation transferOperation = operation(MigrationFileType.ORGANIZATIONS);
    MigrationRequestDto migrationRequest = request(List.of("ORG_IPA"));
    ConflictException exception = assertThrows(
      ConflictException.class,
      () -> transferOperation.execute(migrationRequest)
    );

    assertEquals("TRANSFER_ALREADY_FAILED", exception.getCode());
    assertEquals("Transfer is already FAILED", exception.getMessage());
    verify(transferServiceMock).findRequiredByMigrationIdAndFileType(MIGRATION_ID, MigrationFileType.ORGANIZATIONS);
  }

  @ParameterizedTest
  @MethodSource("invalidArchiveCases")
  void givenInvalidArchiveMetadataWhenExecuteThenPersistsFailure(
    String filePath,
    String extractionId,
    String expectedErrorCode
  ) {
    MigrationFileExecution fileExecution = exportedExecution(MigrationFileType.ORGANIZATIONS, filePath);
    fileExecution.setExtractionId(extractionId);
    when(transferServiceMock.findRequiredByMigrationIdAndFileType(MIGRATION_ID, MigrationFileType.ORGANIZATIONS)).thenReturn(List.of(fileExecution));
    when(transferServiceMock.markTransferFailed(
      eq(fileExecution.getId()),
      eq(expectedErrorCode),
      argThat(Objects::nonNull)
    )).thenReturn(fileExecution);

    AbstractMigrationTransferOperation transferOperation = operation(MigrationFileType.ORGANIZATIONS);
    MigrationRequestDto migrationRequest = request(List.of("ORG_IPA"));
    BaseBusinessException exception = assertThrows(
      BaseBusinessException.class,
      () -> transferOperation.execute(migrationRequest)
    );

    assertEquals(expectedErrorCode, exception.getCode());
    verify(transferServiceMock).findRequiredByMigrationIdAndFileType(MIGRATION_ID, MigrationFileType.ORGANIZATIONS);
    verify(transferServiceMock).markTransferFailed(
      eq(fileExecution.getId()),
      eq(expectedErrorCode),
      argThat(Objects::nonNull)
    );
  }

  @ParameterizedTest
  @EnumSource(MigrationFileType.class)
  void givenSupportedFileTypeWhenExecuteThenUploadsMappedPuFileType(
    MigrationFileType fileType
  ) throws IOException {
    String dataArchive = "data.zip";
    MigrationFileExecution fileExecution = exportedExecution(fileType, dataArchive);
    createArchive(fileExecution, dataArchive);
    MigrationFileExecution acceptedFileExecution = stubSuccessfulUpload(fileExecution, fileType, dataArchive);

    AbstractMigrationTransferOperation transferOperation = operation(fileType);
    assertEquals(fileType, transferOperation.getMigrationFileType());
    transferOperation.execute(request(List.of("ORG_IPA")));

    verifySuccessfulUpload(fileType, dataArchive, acceptedFileExecution);
  }

  @Test
  void givenNullUploadResponseWhenExecuteThenPersistsTransferFailure() throws IOException {
    String dataArchive = "organizations.zip";
    MigrationFileExecution fileExecution = exportedExecution(MigrationFileType.ORGANIZATIONS, dataArchive);
    createArchive(fileExecution, dataArchive);
    when(transferServiceMock.findRequiredByMigrationIdAndFileType(MIGRATION_ID, MigrationFileType.ORGANIZATIONS)).thenReturn(List.of(fileExecution));
    stubTransferClaim(fileExecution);
    when(transferServiceMock.markTransferFailed(
      eq(fileExecution.getId()),
      eq("TRANSFER_INVALID_UPLOAD_RESPONSE"),
      argThat(Objects::nonNull)
    )).thenReturn(fileExecution);
    when(puMigrationServiceMock.uploadMigrationFile(
      eq(MigrationFileType.ORGANIZATIONS),
      argThat(resource -> dataArchive.equals(resource.getFilename()) && resource.exists())
    )).thenReturn(null);

    AbstractMigrationTransferOperation transferOperation = operation(MigrationFileType.ORGANIZATIONS);
    MigrationRequestDto migrationRequest = request(List.of("ORG_IPA"));
    InvalidValueException exception = assertThrows(
      InvalidValueException.class,
      () -> transferOperation.execute(migrationRequest)
    );

    assertEquals("TRANSFER_INVALID_UPLOAD_RESPONSE", exception.getCode());
    verify(transferServiceMock).findRequiredByMigrationIdAndFileType(MIGRATION_ID, MigrationFileType.ORGANIZATIONS);
    verifyTransferClaim(fileExecution.getId());
    verify(transferServiceMock).markTransferFailed(
      eq(fileExecution.getId()),
      eq("TRANSFER_INVALID_UPLOAD_RESPONSE"),
      argThat(Objects::nonNull)
    );
    verify(puMigrationServiceMock).uploadMigrationFile(
      eq(MigrationFileType.ORGANIZATIONS),
      argThat(resource -> dataArchive.equals(resource.getFilename()) && resource.exists())
    );
  }

  @ParameterizedTest
  @ValueSource(longs = {0, -1})
  void givenNonPositiveUploadIdWhenExecuteThenPersistsTransferFailure(Long uploadId) throws IOException {
    String dataArchive = "organizations.zip";
    MigrationFileExecution fileExecution = exportedExecution(MigrationFileType.ORGANIZATIONS, dataArchive);
    createArchive(fileExecution, dataArchive);
    when(transferServiceMock.findRequiredByMigrationIdAndFileType(MIGRATION_ID, MigrationFileType.ORGANIZATIONS)).thenReturn(List.of(fileExecution));
    stubTransferClaim(fileExecution);
    when(transferServiceMock.markTransferFailed(
      eq(fileExecution.getId()),
      eq("TRANSFER_INVALID_UPLOAD_RESPONSE"),
      argThat(Objects::nonNull)
    )).thenReturn(fileExecution);
    when(uploadResponseMock.getUploadId()).thenReturn(uploadId);
    when(puMigrationServiceMock.uploadMigrationFile(
      eq(MigrationFileType.ORGANIZATIONS),
      argThat(resource -> dataArchive.equals(resource.getFilename()) && resource.exists())
    )).thenReturn(uploadResponseMock);

    AbstractMigrationTransferOperation transferOperation = operation(MigrationFileType.ORGANIZATIONS);
    MigrationRequestDto migrationRequest = request(List.of("ORG_IPA"));
    InvalidValueException exception = assertThrows(
      InvalidValueException.class,
      () -> transferOperation.execute(migrationRequest)
    );

    assertEquals("TRANSFER_INVALID_UPLOAD_RESPONSE", exception.getCode());
    verify(transferServiceMock).findRequiredByMigrationIdAndFileType(MIGRATION_ID, MigrationFileType.ORGANIZATIONS);
    verifyTransferClaim(fileExecution.getId());
    verify(transferServiceMock).markTransferFailed(
      eq(fileExecution.getId()),
      eq("TRANSFER_INVALID_UPLOAD_RESPONSE"),
      argThat(Objects::nonNull)
    );
    verify(puMigrationServiceMock).uploadMigrationFile(
      eq(MigrationFileType.ORGANIZATIONS),
      argThat(resource -> dataArchive.equals(resource.getFilename()) && resource.exists())
    );
    verify(uploadResponseMock).getUploadId();
  }

  @Test
  void givenTooManyRequestsWhenExecuteThenPersistsGenericFailureCode() throws IOException {
    String dataArchive = "organizations.zip";
    MigrationFileExecution fileExecution = exportedExecution(MigrationFileType.ORGANIZATIONS, dataArchive);
    createArchive(fileExecution, dataArchive);
    when(transferServiceMock.findRequiredByMigrationIdAndFileType(MIGRATION_ID, MigrationFileType.ORGANIZATIONS)).thenReturn(List.of(fileExecution));
    stubTransferClaim(fileExecution);
    HttpClientErrorException tooManyRequests = HttpClientErrorException.create(
      HttpStatus.TOO_MANY_REQUESTS,
      "Too Many Requests",
      HttpHeaders.EMPTY,
      null,
      null
    );
    when(transferServiceMock.markTransferFailed(
      fileExecution.getId(),
      "TRANSFER_FAILED",
      tooManyRequests.getMessage()
    )).thenReturn(fileExecution);
    when(puMigrationServiceMock.uploadMigrationFile(
      eq(MigrationFileType.ORGANIZATIONS),
      argThat(resource -> dataArchive.equals(resource.getFilename()) && resource.exists())
    )).thenThrow(tooManyRequests);

    AbstractMigrationTransferOperation transferOperation = operation(MigrationFileType.ORGANIZATIONS);
    MigrationRequestDto migrationRequest = request(List.of("ORG_IPA"));
    HttpClientErrorException exception = assertThrows(
      HttpClientErrorException.class,
      () -> transferOperation.execute(migrationRequest)
    );

    assertSame(tooManyRequests, exception);
    verify(transferServiceMock).findRequiredByMigrationIdAndFileType(MIGRATION_ID, MigrationFileType.ORGANIZATIONS);
    verifyTransferClaim(fileExecution.getId());
    verify(transferServiceMock).markTransferFailed(
      fileExecution.getId(),
      "TRANSFER_FAILED",
      tooManyRequests.getMessage()
    );
    verify(puMigrationServiceMock).uploadMigrationFile(
      eq(MigrationFileType.ORGANIZATIONS),
      argThat(resource -> dataArchive.equals(resource.getFilename()) && resource.exists())
    );
  }

  @Test
  void givenUnexpectedUploadFailureAndFailurePersistenceErrorWhenExecuteThenPreservesOriginalFailure()
    throws IOException {
    String dataArchive = "organizations.zip";
    MigrationFileExecution fileExecution = exportedExecution(MigrationFileType.ORGANIZATIONS, dataArchive);
    createArchive(fileExecution, dataArchive);
    when(transferServiceMock.findRequiredByMigrationIdAndFileType(MIGRATION_ID, MigrationFileType.ORGANIZATIONS)).thenReturn(List.of(fileExecution));
    stubTransferClaim(fileExecution);
    IllegalStateException uploadFailure = new IllegalStateException();
    IllegalStateException persistenceFailure = new IllegalStateException("database unavailable");
    when(transferServiceMock.markTransferFailed(
      fileExecution.getId(),
      "TRANSFER_FAILED",
      "IllegalStateException"
    )).thenThrow(persistenceFailure);
    when(puMigrationServiceMock.uploadMigrationFile(
      eq(MigrationFileType.ORGANIZATIONS),
      argThat(resource -> dataArchive.equals(resource.getFilename()) && resource.exists())
    )).thenThrow(uploadFailure);

    AbstractMigrationTransferOperation transferOperation = operation(MigrationFileType.ORGANIZATIONS);
    MigrationRequestDto migrationRequest = request(List.of("ORG_IPA"));
    IllegalStateException exception = assertThrows(
      IllegalStateException.class,
      () -> transferOperation.execute(migrationRequest)
    );

    assertSame(uploadFailure, exception);
    assertEquals(1, exception.getSuppressed().length);
    assertSame(persistenceFailure, exception.getSuppressed()[0]);
    verify(transferServiceMock).findRequiredByMigrationIdAndFileType(MIGRATION_ID, MigrationFileType.ORGANIZATIONS);
    verifyTransferClaim(fileExecution.getId());
    verify(transferServiceMock).markTransferFailed(
      fileExecution.getId(),
      "TRANSFER_FAILED",
      "IllegalStateException"
    );
    verify(puMigrationServiceMock).uploadMigrationFile(
      eq(MigrationFileType.ORGANIZATIONS),
      argThat(resource -> dataArchive.equals(resource.getFilename()) && resource.exists())
    );
  }

  private static Stream<Arguments> invalidArchiveCases() {
    return Stream.of(
      Arguments.of(null, "extractor-123", "TRANSFER_ARCHIVE_NOT_FOUND"),
      Arguments.of(" ", "extractor-123", "TRANSFER_ARCHIVE_NOT_FOUND"),
      Arguments.of(",organizations.zip", "extractor-123", "TRANSFER_ARCHIVE_NOT_FOUND"),
      Arguments.of("organizations.errors.zip", "extractor-123", "TRANSFER_ARCHIVE_NOT_FOUND"),
      Arguments.of("../outside.zip", "extractor-123", "TRANSFER_ARCHIVE_NOT_FOUND"),
      Arguments.of("organizations.zip", null, "TRANSFER_EXTRACTION_ID_INVALID"),
      Arguments.of("organizations.zip", " ", "TRANSFER_EXTRACTION_ID_INVALID"),
      Arguments.of("organizations.zip", ".", "TRANSFER_EXTRACTION_ID_INVALID"),
      Arguments.of("organizations.zip", "../outside", "TRANSFER_EXTRACTION_ID_INVALID"),
      Arguments.of("organizations.zip", "extractor-123", "TRANSFER_ARCHIVE_NOT_FOUND")
    );
  }

  private MigrationFileExecution stubSuccessfulUpload(
    MigrationFileExecution fileExecution,
    MigrationFileType fileType,
    String dataArchive
  ) {
    when(transferServiceMock.findRequiredByMigrationIdAndFileType(MIGRATION_ID, fileType)).thenReturn(List.of(fileExecution));
    stubTransferClaim(fileExecution);
    MigrationFileExecution acceptedFileExecution = acceptedUploadExecution(fileExecution);
    when(transferServiceMock.recordUploadAccepted(
      eq(fileExecution.getId()),
      eq(42L),
      eq(UploadsStatusEnum.UPLOADED),
      argThat(Objects::nonNull)
    )).thenReturn(acceptedFileExecution);
    when(uploadResponseMock.getUploadId()).thenReturn(42L);
    when(puMigrationServiceMock.uploadMigrationFile(
      eq(fileType),
      argThat(resource -> dataArchive.equals(resource.getFilename()) && resource.exists())
    )).thenReturn(uploadResponseMock);
    return acceptedFileExecution;
  }

  private void verifySuccessfulUpload(
    MigrationFileType fileType,
    String dataArchive,
    MigrationFileExecution acceptedFileExecution
  ) {
    verify(transferServiceMock).findRequiredByMigrationIdAndFileType(MIGRATION_ID, fileType);
    verifyTransferClaim(acceptedFileExecution.getId());
    verify(transferServiceMock).recordUploadAccepted(
      eq(acceptedFileExecution.getId()),
      eq(42L),
      eq(UploadsStatusEnum.UPLOADED),
      argThat(Objects::nonNull)
    );
    verify(puMigrationServiceMock).uploadMigrationFile(
      eq(fileType),
      argThat(resource -> dataArchive.equals(resource.getFilename()) && resource.exists())
    );
    verify(uploadResponseMock).getUploadId();
    verify(transferOutcomeCollectorMock).collect(same(acceptedFileExecution));
  }

  private void stubTransferClaim(MigrationFileExecution fileExecution) {
    when(transferServiceMock.markTransferring(
      eq(fileExecution.getId()), argThat(Objects::nonNull)
    )).thenReturn(fileExecution);
  }

  private void verifyTransferClaim(UUID fileExecutionId) {
    verify(transferServiceMock).markTransferring(
      eq(fileExecutionId), argThat(Objects::nonNull)
    );
  }

  private MigrationFileExecution acceptedUploadExecution(MigrationFileExecution fileExecution) {
    return MigrationFileExecution.builder()
      .id(fileExecution.getId())
      .migrationId(fileExecution.getMigrationId())
      .fileType(fileExecution.getFileType())
      .status(MigrationFileExecutionStatus.WAITING_PU)
      .extractionId(fileExecution.getExtractionId())
      .filePath(fileExecution.getFilePath())
      .uploadId(42L)
      .build();
  }

  private AbstractMigrationTransferOperation operation(MigrationFileType fileType) {
    return operation(fileType, false);
  }

  private AbstractMigrationTransferOperation operation(MigrationFileType fileType, boolean encrypted) {
    return new AbstractMigrationTransferOperation(
      fileType,
      transferServiceMock,
      new MigrationToolkitSharedFolderService(
        new MigrationTransferProperties(new MigrationTransferProperties.Storage(extractorOutputPath.toString())),
        new FileEncryptionService("password", encrypted)
      ),
      puMigrationServiceMock,
      transferOutcomeCollectorMock,
      outcomeFinalizationServiceMock
    ) { };
  }

  private MigrationRequestDto request(List<String> ipaCodes) {
    MigrationRequestDto request = new MigrationRequestDto();
    request.setMigrationId(MIGRATION_ID);
    request.setIpaCodes(ipaCodes);
    return request;
  }

  private void createArchive(MigrationFileExecution fileExecution, String fileName) throws IOException {
    Path archiveDirectory = extractorOutputPath
      .resolve(fileExecution.getExtractionId());
    Files.createDirectories(archiveDirectory);
    Files.createFile(archiveDirectory.resolve(fileName));
  }

  private MigrationFileExecution exportedExecution(MigrationFileType fileType, String filePath) {
    return MigrationFileExecution.builder()
      .id(UUID.randomUUID())
      .migrationId(MIGRATION_ID)
      .fileType(fileType)
      .status(MigrationFileExecutionStatus.EXPORTED)
      .extractionId("extractor-123")
      .filePath(filePath)
      .extractionCompletedAt(STARTED_AT)
      .build();
  }
}
