package it.gov.pagopa.mypay2pu.orchestrator.utils;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FileUtilsTest {

  @TempDir
  private Path directory;

  @Test
  void givenNestedDirectoryWhenDeletePathThenRemovesOnlyThatTree() throws IOException {
    Path target = Files.createDirectory(directory.resolve("target"));
    Path nested = Files.createDirectories(target.resolve("nested").resolve("inner"));
    Files.writeString(nested.resolve("file.csv"), "content");
    Path unrelated = Files.writeString(directory.resolve("keep.csv"), "keep");

    FileUtils.deletePath(target);

    assertFalse(Files.exists(target));
    assertTrue(Files.exists(unrelated));
  }

  @Test
  void givenMissingAndExistingFilesWhenDeletePathThenDeletesExistingFile() throws IOException {
    Path file = Files.writeString(directory.resolve("file.csv"), "content");
    Path missing = directory.resolve("missing.csv");

    FileUtils.deletePath(missing);
    FileUtils.deletePath(file);

    assertFalse(Files.exists(file));
    assertTrue(Files.exists(directory));
  }
}
