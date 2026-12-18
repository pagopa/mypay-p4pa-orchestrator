package it.gov.pagopa.mypay2pu.orchestrator.service;

import io.micrometer.tracing.Tracer;
import it.gov.pagopa.mypay2pu.extractor.dto.generated.MigrationFileType;
import it.gov.pagopa.mypay2pu.orchestrator.dto.generated.MigrationAction;
import it.gov.pagopa.mypay2pu.orchestrator.dto.generated.MigrationRequestDto;
import it.gov.pagopa.mypay2pu.orchestrator.dto.generated.OrchestrationMode;
import it.gov.pagopa.mypay2pu.orchestrator.exception.InvalidValueException;
import java.util.UUID;
import it.gov.pagopa.mypay2pu.orchestrator.service.operations.MigrationExportOperation;
import it.gov.pagopa.mypay2pu.orchestrator.service.operations.MigrationTransferOperation;
import it.gov.pagopa.mypay2pu.orchestrator.service.operations.organizations.OrganizationsMigrationExportRejectionOnlyOperation;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationContext;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.inOrder;
import static org.mockito.ArgumentMatchers.same;

@ExtendWith(MockitoExtension.class)
class MigrationFacadeServiceTest {

  @Mock
  private ApplicationContext applicationContextMock;
  @Mock
  private MigrationExportOperation organizationsExportMock;
  @Mock
  private OrganizationsMigrationExportRejectionOnlyOperation organizationsRejectExportMock;
  @Mock
  private MigrationExportOperation orgSilServicesExportMock;
  @Mock
  private MigrationExportOperation debtPositionsExportMock;
  @Mock
  private MigrationTransferOperation organizationsTransferMock;
  @Mock
  private MigrationTransferOperation orgSilServicesTransferMock;
  @Mock
  private MigrationTransferOperation debtPositionsTransferMock;
  @Mock
  private MigrationOutcomeFinalizationService outcomeFinalizationServiceMock;

  private MigrationFacadeService facade;

  @BeforeEach
  void setUp() {
    when(organizationsExportMock.getMigrationFileType()).thenReturn(MigrationFileType.ORGANIZATIONS);
    when(organizationsRejectExportMock.getMigrationFileType()).thenReturn(MigrationFileType.ORGANIZATIONS);
    when(orgSilServicesExportMock.getMigrationFileType()).thenReturn(MigrationFileType.ORG_SIL_SERVICES);
    when(debtPositionsExportMock.getMigrationFileType()).thenReturn(MigrationFileType.DEBT_POSITIONS);
    when(organizationsTransferMock.getMigrationFileType()).thenReturn(MigrationFileType.ORGANIZATIONS);
    when(orgSilServicesTransferMock.getMigrationFileType()).thenReturn(MigrationFileType.ORG_SIL_SERVICES);
    when(debtPositionsTransferMock.getMigrationFileType()).thenReturn(MigrationFileType.DEBT_POSITIONS);
    when(applicationContextMock.getBeansOfType(MigrationExportOperation.class)).thenReturn(Map.of(
      "organizationsExport", organizationsExportMock,
      "organizationsRejectExport", organizationsRejectExportMock,
      "orgSilServicesExport", orgSilServicesExportMock,
      "debtPositionsExport", debtPositionsExportMock
    ));
    when(applicationContextMock.getBeansOfType(MigrationTransferOperation.class)).thenReturn(Map.of(
      "organizationsTransfer", organizationsTransferMock,
      "orgSilServicesTransfer", orgSilServicesTransferMock,
      "debtPositionsTransfer", debtPositionsTransferMock
    ));

    facade = new MigrationFacadeService(
      new MigrationPlanExecutorService(Tracer.NOOP, outcomeFinalizationServiceMock), applicationContextMock);
  }

  @AfterEach
  void verifyMocks() {
    verifyNoMoreInteractions(
      applicationContextMock,
      organizationsExportMock,
      organizationsRejectExportMock,
      orgSilServicesExportMock,
      debtPositionsExportMock,
      organizationsTransferMock,
      orgSilServicesTransferMock,
      debtPositionsTransferMock,
      outcomeFinalizationServiceMock
    );
  }

  @Test
  void givenTransferSelectionWhenExecuteThenInvokeOnlySelectedTransferOperation() {
    UUID migrationId = UUID.randomUUID();
    MigrationRequestDto request = request(MigrationAction.TRANSFER,
      MigrationFileType.DEBT_POSITIONS).migrationId(migrationId);
    when(outcomeFinalizationServiceMock.finalizeNode(migrationId, MigrationFileType.DEBT_POSITIONS))
      .thenReturn(List.of());

    facade.execute(request);

    verify(debtPositionsTransferMock).execute(same(request));
    verify(outcomeFinalizationServiceMock).finalizeNode(migrationId, MigrationFileType.DEBT_POSITIONS);
  }

  @Test
  void givenExportSelectionWhenExecuteThenInvokeOnlySelectedExportOperation() {
    MigrationRequestDto request = request(MigrationAction.EXPORT,
      MigrationFileType.ORG_SIL_SERVICES);

    facade.execute(request);

    verify(orgSilServicesExportMock).execute(same(request));
  }

  @ParameterizedTest
  @EnumSource(value = OrchestrationMode.class, names = {"FULL", "DELTA"})
  void givenStandardExportModeWhenExecuteThenInvokeNormalExport(OrchestrationMode mode) {
    MigrationRequestDto request = request(MigrationAction.EXPORT, MigrationFileType.ORGANIZATIONS)
      .orchestrationMode(mode);

    facade.execute(request);

    verify(organizationsExportMock).execute(same(request));
  }

  @Test
  void givenRejectExportWhenExecuteThenInvokeRejectExport() {
    MigrationRequestDto request = request(MigrationAction.EXPORT, MigrationFileType.ORGANIZATIONS)
      .orchestrationMode(OrchestrationMode.REJECTS_ONLY);

    facade.execute(request);

    verify(organizationsRejectExportMock).execute(same(request));
  }

  @Test
  void givenRejectCompleteWhenExecuteThenRejectExportStopsBeforeTransfer() {
    MigrationRequestDto request = request(MigrationAction.COMPLETE, MigrationFileType.ORGANIZATIONS)
      .orchestrationMode(OrchestrationMode.REJECTS_ONLY);
    InvalidValueException failure = new InvalidValueException("REJECTS_ONLY_NOT_SUPPORTED", "Reject export failed");
    doThrow(failure).when(organizationsRejectExportMock).execute(same(request));

    InvalidValueException exception = assertThrows(InvalidValueException.class, () -> facade.execute(request));

    assertSame(failure, exception);
    verify(organizationsRejectExportMock).execute(same(request));
  }

  @ParameterizedTest
  @EnumSource(value = OrchestrationMode.class, names = {"FULL", "DELTA"})
  void givenCompleteSelectionWhenExecuteThenInvokeOnlySelectedExportAndTransferOperations(OrchestrationMode mode) {
    MigrationRequestDto request = request(MigrationAction.COMPLETE,
      MigrationFileType.ORGANIZATIONS,
      MigrationFileType.ORG_SIL_SERVICES)
      .orchestrationMode(mode)
      .migrationId(UUID.randomUUID());
    UUID migrationId = request.getMigrationId();
    when(outcomeFinalizationServiceMock.finalizeNode(migrationId, MigrationFileType.ORGANIZATIONS))
      .thenReturn(List.of());
    when(outcomeFinalizationServiceMock.finalizeNode(migrationId, MigrationFileType.ORG_SIL_SERVICES))
      .thenReturn(List.of());

    facade.execute(request);

    verify(organizationsExportMock).execute(same(request));
    verify(organizationsTransferMock).execute(same(request));
    verify(orgSilServicesExportMock).execute(same(request));
    verify(orgSilServicesTransferMock).execute(same(request));
    InOrder order = inOrder(organizationsExportMock, organizationsTransferMock,
      orgSilServicesExportMock, orgSilServicesTransferMock);
    order.verify(organizationsExportMock).execute(same(request));
    order.verify(organizationsTransferMock).execute(same(request));
    order.verify(orgSilServicesExportMock).execute(same(request));
    order.verify(orgSilServicesTransferMock).execute(same(request));
    verify(outcomeFinalizationServiceMock).finalizeNode(migrationId, MigrationFileType.ORGANIZATIONS);
    verify(outcomeFinalizationServiceMock).finalizeNode(migrationId, MigrationFileType.ORG_SIL_SERVICES);
  }

  private MigrationRequestDto request(MigrationAction action, MigrationFileType... fileTypes) {
    return new MigrationRequestDto()
      .action(action)
      .fileTypesToInclude(List.of(fileTypes));
  }
}
