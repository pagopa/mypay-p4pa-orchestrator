package it.gov.pagopa.mypay2pu.orchestrator.service;

import it.gov.pagopa.mypay2pu.extractor.dto.generated.MigrationFileType;
import it.gov.pagopa.mypay2pu.orchestrator.dto.generated.MigrationAction;
import it.gov.pagopa.mypay2pu.orchestrator.dto.generated.MigrationExecutionStatus;
import it.gov.pagopa.mypay2pu.orchestrator.dto.generated.MigrationFileExecutionStatus;
import it.gov.pagopa.mypay2pu.orchestrator.dto.generated.MigrationStatusDto;
import it.gov.pagopa.mypay2pu.orchestrator.dto.generated.OrchestrationMode;
import it.gov.pagopa.mypay2pu.orchestrator.model.MigrationExecution;
import it.gov.pagopa.mypay2pu.orchestrator.model.MigrationFileExecution;
import it.gov.pagopa.mypay2pu.orchestrator.service.mapper.MigrationStatusMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;

import java.time.LocalDateTime;
import java.time.Month;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

class MigrationStatusResolverTest {

  private final MigrationStatusResolver resolver = new MigrationStatusResolver();

  @ParameterizedTest
  @MethodSource("fileOutcomes")
  void givenFileStatusWhenResolveTransferStatusThenUsesTransferOutcome(
    MigrationFileExecutionStatus fileStatus, MigrationExecutionStatus expected
  ) {
    MigrationExecution execution = execution(MigrationFileType.ORGANIZATIONS);

    MigrationExecutionStatus result = resolver.resolveTransferStatus(execution,
      List.of(file(MigrationFileType.ORGANIZATIONS, fileStatus)));

    assertEquals(expected, result);
  }

  @Test
  void givenSkippedRejectTypeWhenResolveTransferStatusThenWaitsUntilPlanFinishes() {
    MigrationExecution execution = execution(MigrationFileType.ORGANIZATIONS, MigrationFileType.ORG_SIL_SERVICES);
    execution.setOrchestrationMode(OrchestrationMode.REJECTS_ONLY);
    List<MigrationFileExecution> files = List.of(file(MigrationFileType.ORGANIZATIONS, MigrationFileExecutionStatus.WARNING));

    assertEquals(MigrationExecutionStatus.RUNNING, resolver.resolveTransferStatus(execution, files));
    assertEquals(MigrationExecutionStatus.WARNING, resolver.resolveTransferStatusAfterPlan(execution, files));
    execution.setStatus(MigrationExecutionStatus.WARNING);
    assertEquals(MigrationExecutionStatus.WARNING, resolver.resolveTransferStatus(execution, files));
    assertTrue(resolver.hasAllSelectedFiles(execution, files));
  }

  @Test
  void givenTerminalFileStatusesWhenIsTerminalFileStatusThenReturnsTrue() {
    assertTrue(resolver.isTerminalFileStatus(MigrationFileExecutionStatus.COMPLETED));
    assertTrue(resolver.isTerminalFileStatus(MigrationFileExecutionStatus.WARNING));
    assertTrue(resolver.isTerminalFileStatus(MigrationFileExecutionStatus.FAILED));
  }

  @Test
  void givenWaitingPuFileStatusWhenIsTerminalFileStatusThenReturnsFalse() {
    assertFalse(resolver.isTerminalFileStatus(MigrationFileExecutionStatus.WAITING_PU));
  }

  @Test
  void givenCompletedAndWarningFilesWhenResolveTransferStatusThenReturnsWarning() {
    MigrationExecution execution = execution(MigrationFileType.ORGANIZATIONS, MigrationFileType.ORG_SIL_SERVICES);

    MigrationExecutionStatus result = resolver.resolveTransferStatus(execution, List.of(
      file(MigrationFileType.ORGANIZATIONS, MigrationFileExecutionStatus.COMPLETED),
      file(MigrationFileType.ORG_SIL_SERVICES, MigrationFileExecutionStatus.WARNING)));

    assertEquals(MigrationExecutionStatus.WARNING, result);
  }

  @Test
  void givenFailedAndWaitingFilesWhenResolveTransferStatusThenRemainsRunning() {
    MigrationExecution execution = execution(MigrationFileType.ORGANIZATIONS, MigrationFileType.ORG_SIL_SERVICES);
    List<MigrationFileExecution> files = List.of(
      file(MigrationFileType.ORGANIZATIONS, MigrationFileExecutionStatus.FAILED),
      file(MigrationFileType.ORG_SIL_SERVICES, MigrationFileExecutionStatus.WAITING_PU)
    );

    assertEquals(MigrationExecutionStatus.RUNNING, resolver.resolveTransferStatus(execution, files));
  }

  @Test
  void givenFailedFileAndWaitingSiblingWhenMapMigrationStatusThenKeepsTransferPhaseRunning() {
    MigrationExecution execution = execution(MigrationFileType.ORGANIZATIONS, MigrationFileType.ORG_SIL_SERVICES);
    List<MigrationFileExecution> files = List.of(
      MigrationFileExecution.builder()
        .id(UUID.randomUUID())
        .fileType(MigrationFileType.ORGANIZATIONS)
        .status(MigrationFileExecutionStatus.FAILED)
        .extractionCompletedAt(LocalDateTime.of(2026, Month.NOVEMBER, 18, 12, 0))
        .build(),
      MigrationFileExecution.builder()
        .id(UUID.randomUUID())
        .fileType(MigrationFileType.ORG_SIL_SERVICES)
        .status(MigrationFileExecutionStatus.WAITING_PU)
        .extractionCompletedAt(LocalDateTime.of(2026, Month.NOVEMBER, 18, 12, 0))
        .build()
    );
    MigrationStatusMapper mapper = new MigrationStatusMapper(resolver);

    MigrationStatusDto status = mapper.toMigrationStatusDto(execution, files, Map.of());

    assertEquals(MigrationExecutionStatus.RUNNING, status.getTransferPhase().getStatus());
    assertEquals(MigrationExecutionStatus.COMPLETED, status.getExportPhase().getStatus());
  }

  @Test
  void givenMultipleExecutionsPerTypeWhenResolveTransferStatusThenAggregatesAllExecutions() {
    MigrationExecution execution = execution(MigrationFileType.ORGANIZATIONS, MigrationFileType.ORG_SIL_SERVICES);
    List<MigrationFileExecution> files = List.of(
      file(MigrationFileType.ORGANIZATIONS, MigrationFileExecutionStatus.COMPLETED),
      file(MigrationFileType.ORGANIZATIONS, MigrationFileExecutionStatus.WARNING),
      file(MigrationFileType.ORG_SIL_SERVICES, MigrationFileExecutionStatus.COMPLETED));

    assertTrue(resolver.hasAllSelectedFiles(execution, files));
    assertEquals(MigrationExecutionStatus.WARNING, resolver.resolveTransferStatus(execution, files));
    assertEquals(2, resolver.countSuccessfulFileTypes(files));
  }

  @ParameterizedTest
  @EnumSource(value = MigrationFileExecutionStatus.class, names = {"WAITING_PU", "FAILED"})
  void givenUnsuccessfulExecutionWhenCountSuccessfulFileTypesThenExcludesItsType(MigrationFileExecutionStatus status) {
    MigrationExecution execution = execution(MigrationFileType.ORGANIZATIONS, MigrationFileType.ORG_SIL_SERVICES);
    List<MigrationFileExecution> files = List.of(
      file(MigrationFileType.ORGANIZATIONS, MigrationFileExecutionStatus.COMPLETED),
      file(MigrationFileType.ORGANIZATIONS, status),
      file(MigrationFileType.ORG_SIL_SERVICES, MigrationFileExecutionStatus.WARNING));

    assertEquals(1, resolver.countSuccessfulFileTypes(files));
    assertEquals(status == MigrationFileExecutionStatus.FAILED
      ? MigrationExecutionStatus.FAILED : MigrationExecutionStatus.RUNNING,
      resolver.resolveTransferStatus(execution, files));
  }

  @ParameterizedTest
  @MethodSource("incompleteSelections")
  void givenIncompleteSelectionWhenResolveTransferStatusThenDoesNotReportCompletion(List<MigrationFileExecution> files) {
    MigrationExecution execution = execution(MigrationFileType.ORGANIZATIONS, MigrationFileType.ORG_SIL_SERVICES);

    assertFalse(resolver.hasAllSelectedFiles(execution, files));
    assertEquals(MigrationExecutionStatus.RUNNING, resolver.resolveTransferStatus(execution, files));
  }

  @Test
  void givenDuplicateSelectedTypesWhenResolveTransferStatusThenDoesNotReportCompletion() {
    MigrationExecution execution = execution(MigrationFileType.ORGANIZATIONS, MigrationFileType.ORGANIZATIONS);
    MigrationFileExecution file = file(MigrationFileType.ORGANIZATIONS, MigrationFileExecutionStatus.COMPLETED);

    assertFalse(resolver.hasAllSelectedFiles(execution, List.of(file, file)));
    assertEquals(MigrationExecutionStatus.RUNNING, resolver.resolveTransferStatus(execution, List.of(file, file)));
  }

  @Test
  void givenFailedMigrationWithMissingFilesWhenResolveTransferStatusThenKeepsFailure() {
    MigrationExecution execution = execution(MigrationFileType.ORGANIZATIONS);
    execution.setStatus(MigrationExecutionStatus.FAILED);

    assertEquals(MigrationExecutionStatus.FAILED, resolver.resolveTransferStatus(execution, List.of()));
  }

  @Test
  void givenExportActionWhenResolveTransferStatusThenDoesNotReportTransferCompletion() {
    MigrationExecution execution = execution(MigrationFileType.ORGANIZATIONS);
    execution.setAction(MigrationAction.EXPORT);

    assertEquals(MigrationExecutionStatus.RUNNING, resolver.resolveTransferStatus(execution,
      List.of(file(MigrationFileType.ORGANIZATIONS, MigrationFileExecutionStatus.COMPLETED))));
  }

  private static Stream<Arguments> fileOutcomes() {
    return Stream.of(
      Arguments.of(MigrationFileExecutionStatus.EXPORTED, MigrationExecutionStatus.RUNNING),
      Arguments.of(MigrationFileExecutionStatus.TRANSFERING, MigrationExecutionStatus.RUNNING),
      Arguments.of(MigrationFileExecutionStatus.WAITING_PU, MigrationExecutionStatus.RUNNING),
      Arguments.of(MigrationFileExecutionStatus.FAILED, MigrationExecutionStatus.FAILED),
      Arguments.of(MigrationFileExecutionStatus.COMPLETED, MigrationExecutionStatus.COMPLETED),
      Arguments.of(MigrationFileExecutionStatus.WARNING, MigrationExecutionStatus.WARNING));
  }

  private static Stream<Arguments> incompleteSelections() {
    MigrationFileExecution organization = file(MigrationFileType.ORGANIZATIONS, MigrationFileExecutionStatus.COMPLETED);
    MigrationFileExecution service = file(MigrationFileType.ORG_SIL_SERVICES, MigrationFileExecutionStatus.COMPLETED);
    MigrationFileExecution unexpected = file(MigrationFileType.DEBT_POSITIONS, MigrationFileExecutionStatus.COMPLETED);
    return Stream.of(
      Arguments.of(List.of()),
      Arguments.of(List.of(organization)),
      Arguments.of(List.of(organization, organization)),
      Arguments.of(List.of(organization, unexpected)),
      Arguments.of(List.of(organization, service, unexpected)));
  }

  private static MigrationExecution execution(MigrationFileType... fileTypes) {
    return MigrationExecution.builder().action(MigrationAction.TRANSFER)
      .status(MigrationExecutionStatus.RUNNING).fileTypes(List.of(fileTypes)).build();
  }

  private static MigrationFileExecution file(MigrationFileType fileType, MigrationFileExecutionStatus status) {
    return MigrationFileExecution.builder().fileType(fileType).status(status).build();
  }

}
