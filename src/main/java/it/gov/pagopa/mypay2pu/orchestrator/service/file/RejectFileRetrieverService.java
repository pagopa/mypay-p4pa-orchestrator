package it.gov.pagopa.mypay2pu.orchestrator.service.file;

import it.gov.pagopa.mypay2pu.orchestrator.config.MigrationTransferProperties;
import it.gov.pagopa.mypay2pu.orchestrator.exception.InvalidFileException;
import it.gov.pagopa.mypay2pu.orchestrator.exception.InvalidValueException;
import it.gov.pagopa.mypay2pu.orchestrator.model.MigrationFileExecution;
import it.gov.pagopa.mypay2pu.orchestrator.model.MigrationFileExecutionDetail;
import it.gov.pagopa.mypay2pu.orchestrator.repository.MigrationFileExecutionRepository;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

/** Resolves a discard CSV previously downloaded for a source file execution. */
@Slf4j
@Service
public class RejectFileRetrieverService {
  private final MigrationFileExecutionRepository fileRepository;
  private final Path extractorOutputPath;

  public RejectFileRetrieverService(MigrationFileExecutionRepository fileRepository,
                                    MigrationTransferProperties transferProperties) {
    this.fileRepository = fileRepository;
    this.extractorOutputPath = Path.of(transferProperties.storage().extractorOutputPath()).toAbsolutePath().normalize();
  }

  public Path retrieveFile(MigrationFileExecutionDetail detail) {
    validateDetail(detail);
    MigrationFileExecution file = findSourceFile(detail);
    log.debug("Retrieving discard file for reject detail {}", detail.getId());

    try {
      Path extraction = Path.of(file.getExtractionId());
      Path discard = Path.of(detail.getDiscardFileName());
      if (extraction.getRoot() != null || extraction.getNameCount() != 1
        || extraction.toString().equals(".") || extraction.toString().equals("..") || discard.getRoot() != null) {
        throw new InvalidValueException("INVALID_REJECT_FILES", "Invalid discard reference for reject detail " + detail.getId());
      }

      Path extractionDirectory = extractorOutputPath.resolve(extraction);
      Path discardDirectory = extractionDirectory.resolve("discards");
      Path discardFile = discardDirectory.resolve(discard).normalize();
      validateDiscardFile(detail, extractionDirectory, discardDirectory, discardFile);
      return discardFile;
    } catch (IOException failure) {
      throw new InvalidFileException("Cannot resolve discard file for reject detail " + detail.getId(), failure);
    }
  }

  private void validateDetail(MigrationFileExecutionDetail detail) {
    if (detail == null || !StringUtils.hasText(detail.getDiscardFileName())
      || detail.getMigrationFileExecutionId() == null) {
      throw new InvalidValueException("INVALID_REJECT_FILES", "Reject detail has no discard file or source execution");
    }
  }

  private MigrationFileExecution findSourceFile(MigrationFileExecutionDetail detail) {
    MigrationFileExecution file = fileRepository.findById(detail.getMigrationFileExecutionId())
      .orElseThrow(() -> new InvalidValueException("INVALID_REJECT_FILES",
        "Source file execution does not exist for reject detail " + detail.getId()));
    if (!StringUtils.hasText(file.getExtractionId())) {
      throw new InvalidValueException("INVALID_REJECT_FILES",
        "Source file execution has no extraction ID for reject detail " + detail.getId());
    }
    return file;
  }

  private void validateDiscardFile(MigrationFileExecutionDetail detail, Path extractionDirectory,
                                   Path discardDirectory, Path discardFile) throws IOException {
    if (!discardFile.startsWith(discardDirectory) || discardFile.equals(discardDirectory)) {
      throw new InvalidValueException("INVALID_REJECT_FILES",
        "Discard file is outside its directory for reject detail " + detail.getId());
    }
    if (!Files.isRegularFile(discardFile, LinkOption.NOFOLLOW_LINKS) || !Files.isReadable(discardFile)) {
      throw new InvalidFileException("Local discard file is missing or unreadable for reject detail " + detail.getId());
    }
    Path realOutput = extractorOutputPath.toRealPath();
    Path realExtractionDirectory = extractionDirectory.toRealPath();
    Path realDiscardDirectory = discardDirectory.toRealPath();
    if (!realExtractionDirectory.startsWith(realOutput)
      || !realDiscardDirectory.startsWith(realExtractionDirectory)
      || !discardFile.toRealPath().startsWith(realDiscardDirectory)) {
      throw new InvalidValueException("INVALID_REJECT_FILES",
        "Discard file resolves outside its directory for reject detail " + detail.getId());
    }
  }
}
