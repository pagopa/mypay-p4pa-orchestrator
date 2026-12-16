package it.gov.pagopa.mypay2pu.orchestrator.service.file;

import it.gov.pagopa.mypay2pu.orchestrator.config.FoldersProperties;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FileServiceTest {

  @TempDir
  private Path tmpFolder;

  private FileService fileService;

  @BeforeEach
  void setUp() {
    fileService = new FileService(new FoldersProperties(tmpFolder.toString()));
  }

  @Test
  void givenExtractedFilesWhenDeletionThenRemovesOnlyTheirTemporaryDirectories() throws IOException {
    Path firstDirectory = Files.createDirectory(tmpFolder.resolve("IPA-extracted-first"));
    Path nestedDirectory = Files.createDirectories(firstDirectory.resolve("nested").resolve("inner"));
    Path firstFile = Files.writeString(nestedDirectory.resolve("first.csv"), "first");
    Path secondFile = Files.writeString(firstDirectory.resolve("second.csv"), "second");
    Path secondDirectory = Files.createDirectory(tmpFolder.resolve("IPA-extracted-second"));
    Path thirdFile = Files.writeString(secondDirectory.resolve("third.csv"), "third");
    Path unrelated = Files.writeString(tmpFolder.resolve("unrelated.csv"), "keep");

    fileService.deletion(List.of(firstFile, secondFile, thirdFile));

    assertFalse(Files.exists(firstDirectory));
    assertFalse(Files.exists(secondDirectory));
    assertTrue(Files.exists(unrelated));
    assertTrue(Files.exists(tmpFolder));
  }

  @Test
  void givenMissingFileAndOrdinaryFileWhenDeletionThenRemovesExistingFileOnly() throws IOException {
    Path ordinaryDirectory = Files.createDirectory(tmpFolder.resolve("ordinary"));
    Path file = Files.writeString(ordinaryDirectory.resolve("file.csv"), "content");
    Path missing = tmpFolder.resolve("missing.csv");

    fileService.deletion(List.of(missing, file));

    assertFalse(Files.exists(file));
    assertTrue(Files.exists(ordinaryDirectory));
  }

  @Test
  void givenNoFilesWhenDeletionThenLeavesTemporaryFilesUntouched() throws IOException {
    Path file = Files.writeString(tmpFolder.resolve("keep.csv"), "content");

    fileService.deletion(null);
    fileService.deletion(List.of());

    assertTrue(Files.exists(file));
  }

  @Test
  void givenNestedTemporaryDirectoryWhenDeleteTemporaryDirectoryThenRemovesTheTree() throws IOException {
    Path directory = Files.createDirectory(tmpFolder.resolve("partial-extracted-1"));
    Path nestedDirectory = Files.createDirectory(directory.resolve("nested"));
    Files.writeString(nestedDirectory.resolve("partial.csv"), "partial");
    Path unrelated = Files.writeString(tmpFolder.resolve("keep.csv"), "keep");

    fileService.deleteTemporaryDirectory(directory);

    assertFalse(Files.exists(directory));
    assertTrue(Files.exists(unrelated));
  }
}
