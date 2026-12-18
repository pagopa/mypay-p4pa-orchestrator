package it.gov.pagopa.mypay2pu.orchestrator.service;

import io.micrometer.tracing.CurrentTraceContext;
import io.micrometer.tracing.Tracer;
import it.gov.pagopa.mypay2pu.orchestrator.dto.generated.MigrationAction;
import it.gov.pagopa.mypay2pu.extractor.dto.generated.MigrationFileType;
import it.gov.pagopa.mypay2pu.orchestrator.dto.generated.MigrationRequestDto;
import it.gov.pagopa.mypay2pu.orchestrator.dto.generated.MigrationFileExecutionStatus;
import it.gov.pagopa.mypay2pu.orchestrator.exception.ConflictException;
import it.gov.pagopa.mypay2pu.orchestrator.model.MigrationFileExecution;
import it.gov.pagopa.mypay2pu.orchestrator.service.operations.MigrationOperation;
import it.gov.pagopa.mypay2pu.orchestrator.utils.ThreadUtils;
import org.springframework.stereotype.Service;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Function;

@Service
public class MigrationPlanExecutorService {
  private static final MigrationFileType PLAN_ROOT = MigrationFileType.DEBT_POSITIONS_TYPE;

  private final CurrentTraceContext currentTraceContext;
  private final MigrationOutcomeFinalizationService outcomeFinalizationService;

  public MigrationPlanExecutorService(
    Tracer tracer,
    MigrationOutcomeFinalizationService outcomeFinalizationService
  ) {
    this.currentTraceContext = tracer.currentTraceContext();
    this.outcomeFinalizationService = outcomeFinalizationService;
  }

  static final Map<MigrationFileType, Set<MigrationFileType>> MIGRATION_PLAN = Map.ofEntries(
    Map.entry(PLAN_ROOT, Set.of(
      MigrationFileType.ORGANIZATIONS
    )),
    Map.entry(MigrationFileType.ORGANIZATIONS, Set.of(
      MigrationFileType.DEBT_POSITIONS_TYPE_ORG,
      MigrationFileType.ORG_SIL_SERVICES
    )),
    Map.entry(MigrationFileType.DEBT_POSITIONS_TYPE_ORG, Set.of(
      MigrationFileType.DEBT_POSITIONS_TYPE_ORG_OPERATORS,
      MigrationFileType.DEBT_POSITIONS,
      MigrationFileType.DEBT_POSITIONS_PAID,
      MigrationFileType.PAYMENT_NOTIFICATION,
      MigrationFileType.PAYMENTS_REPORTING_MYPAY,
      MigrationFileType.PAYMENTS_REPORTING_MYPIVOT,
      MigrationFileType.TREASURY_CSV_COMPLETE,
      MigrationFileType.ASSESSMENTS_REGISTRY
    )),
    Map.entry(MigrationFileType.DEBT_POSITIONS_PAID, Set.of(
      MigrationFileType.ASSESSMENTS
    ))
  );

  public void execute(MigrationRequestDto request,
                      Map<MigrationFileType, ? extends MigrationOperation> operationMap) {
    Set<MigrationFileType> selectedFileTypes = Set.copyOf(request.getFileTypesToInclude());
    try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
      executePlan(
        request,
        PLAN_ROOT,
        selectedFileTypes,
        operationMap,
        task -> executor.execute(ThreadUtils.configureThreadContext(task, currentTraceContext))
      ).join();
    } catch (CompletionException exception) {
      if (exception.getCause() instanceof RuntimeException cause) {
        throw cause;
      }
      if (exception.getCause() instanceof Error cause) {
        throw cause;
      }
      throw exception;
    }
  }

  private CompletableFuture<Void> executePlan(MigrationRequestDto request,
                                              MigrationFileType migrationFileType,
                                              Set<MigrationFileType> selectedFileTypes,
                                              Map<MigrationFileType, ? extends MigrationOperation> operationMap,
                                              Executor executor) {
    if (selectedFileTypes.contains(migrationFileType)) {
      operationMap.get(migrationFileType).execute(request);
      if (request.getAction() == MigrationAction.TRANSFER || request.getAction() == MigrationAction.COMPLETE) {
        for (MigrationFileExecution file : outcomeFinalizationService.finalizeNode(
          request.getMigrationId(), migrationFileType)) {
          if (file.getStatus() == MigrationFileExecutionStatus.FAILED) {
            throw new ConflictException(
              "TRANSFER_OUTCOME_DETAIL_FAILED",
              "Transfer details failed for execution " + file.getId() + " and upload " + file.getUploadId());
          }
        }
      }
    }

    return CompletableFuture.allOf(MIGRATION_PLAN.getOrDefault(migrationFileType, Set.of()).stream()
      .map(child -> CompletableFuture.supplyAsync(
        () -> executePlan(request, child, selectedFileTypes, operationMap, executor),
        executor
      ).thenCompose(Function.identity()))
      .toArray(CompletableFuture<?>[]::new));
  }
}
