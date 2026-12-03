package it.gov.pagopa.mypay2pu.orchestrator.service;

import it.gov.pagopa.mypay2pu.orchestrator.connector.pu.migration.PuMigrationService;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Service;
import org.springframework.web.client.HttpClientErrorException;

@Service
@RequiredArgsConstructor
@Slf4j
public class MigrationDiscardFileService {

  private final PuMigrationService puMigrationService;
  private final MigrationDiscardFileStorageService storageService;

  public List<Path> downloadAndStoreDiscardFiles(UUID migrationId, Long uploadId) {
    Resource archive;
    try {
      archive = puMigrationService.getMigrationErrors(uploadId);
    } catch (HttpClientErrorException.NotFound missingArchive) {
      log.warn("PU returned no discard archive for upload {}", uploadId);
      return List.of();
    }
    if (archive == null) {
      log.warn("PU returned no discard archive for upload {}", uploadId);
      return List.of();
    }
    return storageService.storeArchive(migrationId, uploadId, archive);
  }
}
