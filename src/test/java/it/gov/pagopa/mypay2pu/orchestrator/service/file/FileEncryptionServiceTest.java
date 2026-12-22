package it.gov.pagopa.mypay2pu.orchestrator.service.file;

import it.gov.pagopa.mypay2pu.orchestrator.utils.AESUtils;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FileEncryptionServiceTest {

  @TempDir
  private Path testDirectory;

  @Test
  void givenEncryptionDisabledWhenEncryptFilesThenReturnsOriginalList() {
    FileEncryptionService service = service(false);
    List<Path> files = List.of(testDirectory.resolve("one.txt"));

    List<Path> result = assertDoesNotThrow(() -> service.encryptFiles(files));

    assertSame(files, result);
  }

  @Test
  void givenEncryptionEnabledWhenEncryptFilesThenEncryptsAndRemovesPlainFiles() throws IOException {
    FileEncryptionService service = service(true);
    Path first = Files.writeString(testDirectory.resolve("one.txt"), "first");
    Path second = Files.writeString(testDirectory.resolve("two.txt"), "second");

    List<Path> encrypted = service.encryptFiles(List.of(first, second));

    assertEquals(List.of(
      testDirectory.resolve("one.txt.cipher"),
      testDirectory.resolve("two.txt.cipher")
    ), encrypted);
    assertFalse(Files.exists(first));
    assertFalse(Files.exists(second));
    try (var input = AESUtils.decrypt("password", encrypted.getFirst().toFile())) {
      assertEquals("first", new String(input.readAllBytes(), StandardCharsets.UTF_8));
    }
  }

  @Test
  void givenFailureWhenEncryptFilesThenDeletesPlainAndPreviouslyEncryptedFiles() throws IOException {
    FileEncryptionService service = service(true);
    Path first = Files.writeString(testDirectory.resolve("first.txt"), "first");
    Path blocked = Files.writeString(testDirectory.resolve("blocked.txt"), "blocked");
    Path blockedCipher = Files.createDirectory(testDirectory.resolve("blocked.txt.cipher"));
    Files.writeString(blockedCipher.resolve("keep"), "existing");

    List<Path> files = List.of(first, blocked);
    assertThrows(IllegalStateException.class, () -> service.encryptFiles(files));

    assertFalse(Files.exists(first));
    assertFalse(Files.exists(blocked));
    assertFalse(Files.exists(testDirectory.resolve("first.txt.cipher")));
    assertTrue(Files.exists(blockedCipher.resolve("keep")));
  }

  @Test
  void givenCipherDestinationDirectoryWhenEncryptFilesThenPreservesDirectory() throws IOException {
    FileEncryptionService service = service(true);
    Path plain = Files.writeString(testDirectory.resolve("file.txt"), "content");
    Path directory = Files.createDirectory(testDirectory.resolve("file.txt.cipher"));
    List<Path> files = List.of(plain);

    assertThrows(IllegalStateException.class, () -> service.encryptFiles(files));

    assertTrue(Files.isDirectory(directory));
    assertFalse(Files.exists(plain));
  }

  private FileEncryptionService service(boolean enabled) {
    return new FileEncryptionService("password", enabled);
  }
}
