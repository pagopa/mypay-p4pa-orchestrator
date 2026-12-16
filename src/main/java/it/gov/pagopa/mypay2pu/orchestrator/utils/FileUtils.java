package it.gov.pagopa.mypay2pu.orchestrator.utils;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.stream.Stream;
import lombok.extern.slf4j.Slf4j;

@Slf4j
public final class FileUtils {

  private FileUtils() {}

  public static void deletePath(Path path) {
    try (Stream<Path> paths = Files.walk(path)) {
      paths.sorted(Comparator.comparingInt(Path::getNameCount).reversed()).toList().forEach(FileUtils::deleteEntry);
    } catch (NoSuchFileException ignored) {
      log.debug("Path already deleted: {}", path);
    } catch (IOException failure) {
      log.warn("Error occurred while cleaning path: {} {}", path, failure.getMessage());
    }
  }

  private static void deleteEntry(Path entry) {
    try {
      Files.deleteIfExists(entry);
    } catch (IOException failure) {
      log.warn("Error occurred while deleting file: {} {}", entry, failure.getMessage());
    }
  }
}
