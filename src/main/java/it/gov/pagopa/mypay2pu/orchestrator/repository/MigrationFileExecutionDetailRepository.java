package it.gov.pagopa.mypay2pu.orchestrator.repository;

import it.gov.pagopa.mypay2pu.orchestrator.dto.generated.MigrationFileExecutionDetailStatus;
import it.gov.pagopa.mypay2pu.orchestrator.model.MigrationFileExecutionDetail;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface MigrationFileExecutionDetailRepository extends JpaRepository<MigrationFileExecutionDetail, UUID> {
  List<MigrationFileExecutionDetail> findAllByMigrationFileExecutionId(UUID migrationFileExecutionId);

  List<MigrationFileExecutionDetail> findAllByMigrationFileExecutionIdIn(Collection<UUID> migrationFileExecutionIds);

  List<MigrationFileExecutionDetail> findAllByMigrationFileExecutionIdAndStatusOrderByCreationDateAscIdAsc(
    UUID migrationFileExecutionId, MigrationFileExecutionDetailStatus status
  );
}
