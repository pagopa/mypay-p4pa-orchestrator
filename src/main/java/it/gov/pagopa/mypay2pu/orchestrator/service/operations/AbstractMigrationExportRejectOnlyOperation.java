package it.gov.pagopa.mypay2pu.orchestrator.service.operations;

import it.gov.pagopa.mypay2pu.extractor.dto.generated.MigrationFileType;
import it.gov.pagopa.mypay2pu.orchestrator.config.ExtractionPollingProperties;
import it.gov.pagopa.mypay2pu.orchestrator.connector.extractor.ExtractorService;
import it.gov.pagopa.mypay2pu.orchestrator.dto.generated.MigrationRequestDto;
import it.gov.pagopa.mypay2pu.orchestrator.service.MigrationFileExecutionExportService;

import java.nio.file.Path;
import java.util.List;

public abstract class AbstractMigrationExportRejectOnlyOperation extends AbstractMigrationExportOperation implements MigrationExportRejectsOnlyOperation {

  protected AbstractMigrationExportRejectOnlyOperation(MigrationFileType fileType, ExtractorService extractorService, MigrationFileExecutionExportService migrationFileExecutionExportService, ExtractionPollingProperties pollingProperties) {
    super(fileType, extractorService, migrationFileExecutionExportService, pollingProperties);
  }

  @Override
  public void execute(MigrationRequestDto request) {
    // recupero details rigettati
    // per ognuno (ciclo for):
    //      chiedo all'estesa di leggere il file di scarto e darmi la lista di logicaKey
    //      creo una copia della request settando logicalKey
    //      try/catchato invoco super.execute() con la nuova request
    //      sia che completi, sia che in error (finally) -> recupero l'unico detail generato e gli setto l'id del detail originario
  }

  abstract List<String> readRejectedLogicalKeys(Path rejectedFilePath);
}
