package it.gov.pagopa.mypay2pu.orchestrator.service.file;

import it.gov.pagopa.mypay2pu.orchestrator.config.FoldersProperties;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.util.ObjectUtils;

@Service
@Slf4j
public class FileService {

  private final Path tmpFolder;

  public FileService(FoldersProperties foldersProperties) {
    this.tmpFolder = Path.of(foldersProperties.tmp()).toAbsolutePath().normalize();
  }

  public void deletion(List<Path> pathsToDelete) {
    if (ObjectUtils.isEmpty(pathsToDelete)) {
      return;
    }

    Set<Path> temporaryDirectories = new HashSet<>();
    for (Path pathToDelete : pathsToDelete) {
      Path temporaryDirectory = resolveTemporaryDirectory(pathToDelete);
      if (temporaryDirectory == null) {
        deleteFile(pathToDelete);
      } else {
        temporaryDirectories.add(temporaryDirectory);
      }
    }
    temporaryDirectories.forEach(this::deleteTemporaryDirectory);
  }

  private Path resolveTemporaryDirectory(Path file) {
    Path normalizedFile = file.toAbsolutePath().normalize();
    if (!normalizedFile.startsWith(tmpFolder) || normalizedFile.equals(tmpFolder)) {
      return null;
    }
    Path directory = normalizedFile;
    while (directory.getParent() != null && !directory.getParent().equals(tmpFolder)) {
      directory = directory.getParent();
    }
    if (directory.getParent() == null || !directory.getParent().equals(tmpFolder)
      || !directory.getFileName().toString().contains("-extracted-")) {
      return null;
    }
    return directory;
  }

  public void deleteTemporaryDirectory(Path directory) {
    try (Stream<Path> paths = Files.walk(directory)) {
      for (Path path : paths.sorted(Comparator.comparingInt(Path::getNameCount).reversed()).toList()) {
        deleteFile(path);
      }
    } catch (IOException failure) {
      log.warn("Error occurred while cleaning temporary directory: {} {}", directory, failure.getMessage());
    }
  }

  private void deleteFile(Path path) {
    try {
      Files.deleteIfExists(path);
    } catch (IOException failure) {
      log.warn("Error occurred while deleting file: {} {}", path, failure.getMessage());
    }
  }
}
