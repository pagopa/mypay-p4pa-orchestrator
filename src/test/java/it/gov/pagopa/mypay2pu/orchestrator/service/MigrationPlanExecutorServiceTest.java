package it.gov.pagopa.mypay2pu.orchestrator.service;

import io.micrometer.tracing.Span;
import io.micrometer.tracing.Tracer;
import io.micrometer.tracing.otel.bridge.EventPublishingContextWrapper;
import io.micrometer.tracing.otel.bridge.OtelCurrentTraceContext;
import io.micrometer.tracing.otel.bridge.OtelTracer;
import io.micrometer.tracing.otel.bridge.Slf4JEventListener;
import io.opentelemetry.context.Context;
import io.opentelemetry.context.ContextStorage;
import io.opentelemetry.context.Scope;
import io.opentelemetry.sdk.trace.SdkTracerProvider;
import it.gov.pagopa.mypay2pu.extractor.dto.generated.MigrationFileType;
import it.gov.pagopa.mypay2pu.orchestrator.config.AsyncConfiguration;
import it.gov.pagopa.mypay2pu.orchestrator.dto.generated.MigrationAction;
import it.gov.pagopa.mypay2pu.orchestrator.dto.generated.MigrationFileExecutionStatus;
import it.gov.pagopa.mypay2pu.orchestrator.dto.generated.MigrationRequestDto;
import it.gov.pagopa.mypay2pu.orchestrator.exception.ConflictException;
import it.gov.pagopa.mypay2pu.orchestrator.model.MigrationFileExecution;
import org.junit.jupiter.api.AfterEach;
import it.gov.pagopa.mypay2pu.orchestrator.service.operations.MigrationOperation;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.MDC;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import it.gov.pagopa.mypay2pu.orchestrator.dto.generated.OrchestrationMode;
import java.io.IOException;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MigrationPlanExecutorServiceTest {

  private final MigrationOutcomeFinalizationService outcomeFinalizationService =
    mock(MigrationOutcomeFinalizationService.class);
  private final MigrationPlanExecutorService planExecutor =
    new MigrationPlanExecutorService(Tracer.NOOP, outcomeFinalizationService);

  @AfterEach
  void verifyMocks() {
    verifyNoMoreInteractions(outcomeFinalizationService);
  }

  @Test
  void givenMigrationPlanWhenValidateThenVisitEveryFileTypeOnceWithoutCycles() {
    Set<MigrationFileType> visited = EnumSet.noneOf(MigrationFileType.class);

    visitPlan(MigrationFileType.DEBT_POSITIONS_TYPE, visited);

    assertEquals(EnumSet.allOf(MigrationFileType.class), visited);
  }

  @Test
  void givenSelectedDescendantWhenExecuteThenSkipUnselectedAncestors() {
    Set<MigrationFileType> executed = ConcurrentHashMap.newKeySet();

    planExecutor.execute(
      request(MigrationFileType.ASSESSMENTS),
      operations(executed, MigrationFileType.ASSESSMENTS)
    );

    assertEquals(Set.of(MigrationFileType.ASSESSMENTS), executed);
  }

  @Test
  void givenDeltaRequestWhenExecuteThenTraversesUnselectedAncestorsWithOriginalContract() {
    Set<MigrationFileType> executed = ConcurrentHashMap.newKeySet();
    MigrationRequestDto request = request(MigrationFileType.DEBT_POSITIONS).orchestrationMode(OrchestrationMode.DELTA);
    MigrationOperation operation = new MigrationOperation() {
      @Override
      public MigrationFileType getMigrationFileType() {
        return MigrationFileType.DEBT_POSITIONS;
      }

      @Override
      public void execute(MigrationRequestDto actual) {
        assertSame(request, actual);
        executed.add(getMigrationFileType());
      }
    };

    planExecutor.execute(request, Map.of(MigrationFileType.DEBT_POSITIONS, operation));

    assertEquals(Set.of(MigrationFileType.DEBT_POSITIONS), executed);
  }

  @Test
  void givenSelectedRootWhenExecuteThenRunsOperationOnCallingThread() {
    Thread callingThread = Thread.currentThread();
    MigrationOperation operation = operation(
      MigrationFileType.DEBT_POSITIONS_TYPE,
      request -> assertSame(callingThread, Thread.currentThread())
    );

    planExecutor.execute(request(MigrationFileType.DEBT_POSITIONS_TYPE), Map.of(
      MigrationFileType.DEBT_POSITIONS_TYPE, operation
    ));
  }

  @Test
  void givenFailureOnSelectedParentWhenExecuteThenSkipItsDescendants() {
    Set<MigrationFileType> executed = ConcurrentHashMap.newKeySet();
    MigrationFileType failedParent = MigrationFileType.DEBT_POSITIONS_TYPE_ORG;
    IllegalStateException failure = new IllegalStateException("parent failed");
    Map<MigrationFileType, MigrationOperation> operations = operations(
      executed,
      MigrationFileType.DEBT_POSITIONS_TYPE,
      MigrationFileType.ORGANIZATIONS,
      failedParent,
      MigrationFileType.DEBT_POSITIONS_TYPE_ORG_OPERATORS
    );
    operations.put(failedParent, operation(failedParent, request -> {
      executed.add(failedParent);
      throw failure;
    }));
    MigrationRequestDto request = request(
      MigrationFileType.DEBT_POSITIONS_TYPE,
      MigrationFileType.ORGANIZATIONS,
      failedParent,
      MigrationFileType.DEBT_POSITIONS_TYPE_ORG_OPERATORS
    );

    IllegalStateException thrown = assertThrows(
      IllegalStateException.class,
      () -> planExecutor.execute(request, operations)
    );

    assertEquals(failure, thrown);
    assertEquals(Set.of(
      MigrationFileType.DEBT_POSITIONS_TYPE,
      MigrationFileType.ORGANIZATIONS,
      failedParent
    ), executed);
  }

  @Test
  void givenSelectedDescendantThrowsErrorWhenExecuteThenRethrowsError() {
    AssertionError failure = new AssertionError("operation failed");
    MigrationOperation operation = operation(MigrationFileType.ORGANIZATIONS, request -> {
      throw failure;
    });
    MigrationRequestDto migrationRequest = request(MigrationFileType.ORGANIZATIONS);
    Map<MigrationFileType, MigrationOperation> operationMap = Map.of(
      MigrationFileType.ORGANIZATIONS, operation
    );

    AssertionError thrown = assertThrows(
      AssertionError.class,
      () -> planExecutor.execute(migrationRequest, operationMap)
    );

    assertSame(failure, thrown);
  }

  @Test
  void givenCompletionExceptionWithCheckedCauseWhenExecuteThenRethrowsCompletionException() {
    CompletionException failure = new CompletionException(new IOException("checked failure"));
    MigrationOperation operation = operation(MigrationFileType.DEBT_POSITIONS_TYPE, request -> {
      throw failure;
    });
    MigrationRequestDto migrationRequest = request(MigrationFileType.DEBT_POSITIONS_TYPE);
    Map<MigrationFileType, MigrationOperation> operationMap = Map.of(
      MigrationFileType.DEBT_POSITIONS_TYPE, operation
    );

    CompletionException thrown = assertThrows(
      CompletionException.class,
      () -> planExecutor.execute(migrationRequest, operationMap)
    );

    assertSame(failure, thrown);
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void givenTraceWhenExecuteAsyncPlanThenPreservesItAcrossClientScopesAndRestoresWorker(boolean fail)
    throws Exception {
    Map<String, String> previous = MDC.getCopyOfContextMap();
    try (SdkTracerProvider provider = SdkTracerProvider.builder().build()) {
      io.opentelemetry.api.trace.Tracer otelTracer = provider.get("migration-test");
      Slf4JEventListener listener = new Slf4JEventListener();
      Tracer tracer = new OtelTracer(otelTracer, new OtelCurrentTraceContext(), listener::onEvent);
      ContextStorage storage = new EventPublishingContextWrapper(listener::onEvent).apply(ContextStorage.get());
      MigrationPlanExecutorService tracedPlanExecutor =
        new MigrationPlanExecutorService(tracer, outcomeFinalizationService);
      ThreadPoolTaskExecutor executor = (ThreadPoolTaskExecutor) new AsyncConfiguration()
        .orchestratorTaskExecutor(1, 1, 10, tracer);
      executor.initialize();
      Span parent = tracer.nextSpan().name("migration").start();
      try {
        Set<MigrationFileType> executed = ConcurrentHashMap.newKeySet();
        IllegalStateException failure = new IllegalStateException("client failed");
        try (Tracer.SpanInScope ignored = tracer.withSpan(parent)) {
          Map<String, String> parentMdc = Map.of(
            "traceId", parent.context().traceId(),
            "spanId", parent.context().spanId(),
            "externalUserId", "migration-operator"
          );
          MDC.setContextMap(parentMdc);
          Map<MigrationFileType, MigrationOperation> operations = new EnumMap<>(MigrationFileType.class);
          for (MigrationFileType fileType : List.of(
            MigrationFileType.DEBT_POSITIONS_TYPE,
            MigrationFileType.ORGANIZATIONS,
            MigrationFileType.DEBT_POSITIONS_TYPE_ORG
          )) {
            operations.put(fileType, operation(fileType, request -> {
              assertEquals(parent.context().traceId(), tracer.currentSpan().context().traceId());
              assertEquals(parent.context().spanId(), tracer.currentSpan().context().spanId());
              assertEquals(parentMdc, MDC.getCopyOfContextMap());
              assertEquals(fileType != MigrationFileType.DEBT_POSITIONS_TYPE, Thread.currentThread().isVirtual());
              io.opentelemetry.api.trace.Span clientSpan = otelTracer.spanBuilder("extractor-http").startSpan();
              try {
                try (Scope scope = storage.attach(Context.current().with(clientSpan))) {
                  assertEquals(parent.context().traceId(), clientSpan.getSpanContext().getTraceId());
                  assertEquals(clientSpan.getSpanContext().getSpanId(), MDC.get("spanId"));
                }
                assertEquals(parentMdc, MDC.getCopyOfContextMap());
                assertEquals(parent.context().spanId(), tracer.currentSpan().context().spanId());
                executed.add(fileType);
                if (fail && fileType == MigrationFileType.DEBT_POSITIONS_TYPE_ORG) {
                  throw failure;
                }
              } finally {
                clientSpan.end();
              }
            }));
          }
          Future<?> result = executor.submit(() -> tracedPlanExecutor.execute(
            request(operations.keySet().toArray(MigrationFileType[]::new)), operations));
          if (fail) {
            assertSame(failure, assertThrows(ExecutionException.class,
              () -> result.get(10, TimeUnit.SECONDS)).getCause());
          } else {
            result.get(10, TimeUnit.SECONDS);
          }
          assertEquals(operations.keySet(), executed);
          assertEquals(parentMdc, MDC.getCopyOfContextMap());
        }
        MDC.clear();
        executor.submit(() -> {
          assertNull(tracer.currentSpan());
          assertNull(MDC.getCopyOfContextMap());
        }).get(10, TimeUnit.SECONDS);
      } finally {
        parent.end();
        executor.shutdown();
      }
    } finally {
      if (previous == null) {
        MDC.clear();
      } else {
        MDC.setContextMap(previous);
      }
    }
  }

  @ParameterizedTest
  @EnumSource(value = MigrationAction.class, names = {"TRANSFER", "COMPLETE"})
  void givenParentTransferOutcomeWhenExecuteThenAwaitsItBeforeStartingChild(MigrationAction action) {
    UUID migrationId = UUID.randomUUID();
    AtomicBoolean transferOutcomeAvailable = new AtomicBoolean();
    AtomicBoolean parentFinalized = new AtomicBoolean();
    MigrationFileExecution warningOutcome =
      MigrationFileExecution.builder().status(MigrationFileExecutionStatus.WARNING).build();
    MigrationFileExecution completedOutcome =
      MigrationFileExecution.builder().status(MigrationFileExecutionStatus.COMPLETED).build();
    when(outcomeFinalizationService.finalizeNode(migrationId, MigrationFileType.ORGANIZATIONS))
      .thenAnswer(invocation -> {
        assertTrue(transferOutcomeAvailable.get());
        parentFinalized.set(true);
        return List.of(warningOutcome);
      });
    when(outcomeFinalizationService.finalizeNode(migrationId, MigrationFileType.ORG_SIL_SERVICES))
      .thenReturn(List.of(completedOutcome));
    MigrationOperation parent = operation(MigrationFileType.ORGANIZATIONS, request -> {
      assertFalse(transferOutcomeAvailable.get());
      transferOutcomeAvailable.set(true);
    });
    MigrationOperation child = operation(MigrationFileType.ORG_SIL_SERVICES,
      request -> {
        assertTrue(transferOutcomeAvailable.get());
        assertTrue(parentFinalized.get());
      });

    planExecutor.execute(
      request(MigrationFileType.ORGANIZATIONS, MigrationFileType.ORG_SIL_SERVICES)
        .migrationId(migrationId).action(action),
      Map.of(MigrationFileType.ORGANIZATIONS, parent, MigrationFileType.ORG_SIL_SERVICES, child));

    assertTrue(transferOutcomeAvailable.get());
    verify(outcomeFinalizationService).finalizeNode(migrationId, MigrationFileType.ORGANIZATIONS);
    verify(outcomeFinalizationService).finalizeNode(migrationId, MigrationFileType.ORG_SIL_SERVICES);
  }

  @Test
  void givenFailedParentTransferOutcomeWhenExecuteThenBlocksOnlyItsDescendants() {
    UUID migrationId = UUID.randomUUID();
    Set<MigrationFileType> executed = ConcurrentHashMap.newKeySet();
    when(outcomeFinalizationService.finalizeNode(migrationId, MigrationFileType.ORGANIZATIONS))
      .thenReturn(List.of());
    when(outcomeFinalizationService.finalizeNode(migrationId, MigrationFileType.ORG_SIL_SERVICES))
      .thenReturn(List.of());
    ConflictException failure = new ConflictException("TRANSFER_OUTCOME_DETAIL_FAILED", "parent failed");
    Map<MigrationFileType, MigrationOperation> operations = operations(executed,
      MigrationFileType.ORGANIZATIONS,
      MigrationFileType.DEBT_POSITIONS_TYPE_ORG,
      MigrationFileType.DEBT_POSITIONS,
      MigrationFileType.ORG_SIL_SERVICES);
    operations.put(MigrationFileType.DEBT_POSITIONS_TYPE_ORG,
      operation(MigrationFileType.DEBT_POSITIONS_TYPE_ORG, request -> {
        executed.add(MigrationFileType.DEBT_POSITIONS_TYPE_ORG);
        throw failure;
      }));
    MigrationRequestDto request = request(operations.keySet().toArray(MigrationFileType[]::new))
      .migrationId(migrationId).action(MigrationAction.TRANSFER);

    ConflictException thrown = assertThrows(ConflictException.class, () -> planExecutor.execute(request, operations));

    assertSame(failure, thrown);
    assertEquals(Set.of(MigrationFileType.ORGANIZATIONS, MigrationFileType.DEBT_POSITIONS_TYPE_ORG,
      MigrationFileType.ORG_SIL_SERVICES), executed);
    verify(outcomeFinalizationService).finalizeNode(migrationId, MigrationFileType.ORGANIZATIONS);
    verify(outcomeFinalizationService).finalizeNode(migrationId, MigrationFileType.ORG_SIL_SERVICES);
  }

  @Test
  void givenFinalizedFailedParentWhenExecuteThenBlocksItsDescendants() {
    UUID migrationId = UUID.randomUUID();
    Set<MigrationFileType> executed = ConcurrentHashMap.newKeySet();
    MigrationOperation parent = operation(MigrationFileType.ORGANIZATIONS,
      request -> executed.add(MigrationFileType.ORGANIZATIONS));
    MigrationOperation child = operation(MigrationFileType.ORG_SIL_SERVICES,
      request -> executed.add(MigrationFileType.ORG_SIL_SERVICES));
    MigrationFileExecution failedOutcome =
      MigrationFileExecution.builder().status(MigrationFileExecutionStatus.FAILED).build();
    when(outcomeFinalizationService.finalizeNode(migrationId, MigrationFileType.ORGANIZATIONS))
      .thenReturn(List.of(failedOutcome));
    MigrationRequestDto request = request(MigrationFileType.ORGANIZATIONS, MigrationFileType.ORG_SIL_SERVICES)
      .migrationId(migrationId).action(MigrationAction.TRANSFER);
    Map<MigrationFileType, MigrationOperation> operations =
      Map.of(MigrationFileType.ORGANIZATIONS, parent, MigrationFileType.ORG_SIL_SERVICES, child);

    ConflictException failure = assertThrows(ConflictException.class, () -> planExecutor.execute(
      request, operations));

    assertEquals("TRANSFER_OUTCOME_DETAIL_FAILED", failure.getCode());
    assertEquals(Set.of(MigrationFileType.ORGANIZATIONS), executed);
    verify(outcomeFinalizationService).finalizeNode(migrationId, MigrationFileType.ORGANIZATIONS);
  }

  @Test
  void givenExportActionWhenExecuteThenNeverCollectsPuTransferOutcome() {
    Set<MigrationFileType> executed = ConcurrentHashMap.newKeySet();

    planExecutor.execute(
      request(MigrationFileType.ORGANIZATIONS).action(MigrationAction.EXPORT),
      operations(executed, MigrationFileType.ORGANIZATIONS));

    assertEquals(Set.of(MigrationFileType.ORGANIZATIONS), executed);
  }

  private void visitPlan(MigrationFileType fileType, Set<MigrationFileType> visited) {
    assertTrue(visited.add(fileType), "Cycle or repeated file type in migration plan: " + fileType);
    MigrationPlanExecutorService.MIGRATION_PLAN.getOrDefault(fileType, Set.of())
      .forEach(child -> visitPlan(child, visited));
  }

  private Map<MigrationFileType, MigrationOperation> operations(Set<MigrationFileType> executed,
                                                                MigrationFileType... fileTypes) {
    Map<MigrationFileType, MigrationOperation> operations = new EnumMap<>(MigrationFileType.class);
    for (MigrationFileType fileType : fileTypes) {
      operations.put(fileType, operation(fileType, request -> executed.add(fileType)));
    }
    return operations;
  }

  private MigrationOperation operation(MigrationFileType fileType, Consumer<MigrationRequestDto> action) {
    return new MigrationOperation() {
      @Override
      public MigrationFileType getMigrationFileType() {
        return fileType;
      }

      @Override
      public void execute(MigrationRequestDto request) {
        action.accept(request);
      }
    };
  }

  private MigrationRequestDto request(MigrationFileType... fileTypes) {
    return new MigrationRequestDto().fileTypesToInclude(List.of(fileTypes));
  }
}
