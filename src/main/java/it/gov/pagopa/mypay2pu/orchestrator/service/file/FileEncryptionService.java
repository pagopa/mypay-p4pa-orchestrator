package it.gov.pagopa.mypay2pu.orchestrator.service.file;

import it.gov.pagopa.mypay2pu.orchestrator.utils.AESUtils;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

@Service
@Slf4j
public class FileEncryptionService {

  private final String fileEncryptPassword;
  private final boolean fileEncryptionEnabled;

  public FileEncryptionService(@Value("${cipher.file-encrypt-psw}") String fileEncryptPassword,
                               @Value("${cipher.file-encrypt-enabled}") boolean fileEncryptionEnabled) {
    this.fileEncryptPassword = fileEncryptPassword;
    this.fileEncryptionEnabled = fileEncryptionEnabled;
  }

  public Path resolveStoredPath(Path directory, String fileName) {
    return fileEncryptionEnabled ? AESUtils.resolveCipherFilePath(directory, fileName) : directory.resolve(fileName);
  }

  public List<Path> encryptFiles(List<Path> files) {
    if (!fileEncryptionEnabled) {
      return files;
    }

    List<Path> encryptedFiles = new ArrayList<>();
    try {
      for (Path file : files) {
        Path encryptedFile = file.resolveSibling(file.getFileName() + AESUtils.CIPHER_EXTENSION);
        if (Files.isDirectory(encryptedFile, LinkOption.NOFOLLOW_LINKS)) {
          throw new IllegalStateException("Cipher destination is a directory: " + encryptedFile);
        }
        Files.deleteIfExists(encryptedFile);
        encryptedFiles.add(encryptedFile);
        AESUtils.encrypt(fileEncryptPassword, file.toFile());
      }
      return encryptedFiles;
    } catch (IOException failure) {
      encryptedFiles.forEach(this::deleteFile);
      throw new IllegalStateException("Cannot replace cipher file", failure);
    } catch (RuntimeException failure) {
      encryptedFiles.forEach(this::deleteFile);
      throw failure;
    } finally {
      files.forEach(this::deleteFile);
    }
  }

  public Path decryptFile(Path sourcePath, Path workingDirectory) {
    if (fileEncryptionEnabled) {
      String filename = sourcePath.getFileName().toString();
      String plainFileName = filename.replace(AESUtils.CIPHER_EXTENSION, "");
      Path decryptedFilePath = workingDirectory.resolve(plainFileName);
      try {
        AESUtils.decrypt(fileEncryptPassword, sourcePath.toFile(), decryptedFilePath.toFile());
      } catch (RuntimeException failure) {
        deleteFile(decryptedFilePath);
        throw failure;
      }
      return decryptedFilePath;
    }
    return sourcePath;
  }

  public void deleteDecryptedFile(Path file) {
    if (fileEncryptionEnabled) {
      deleteFile(file);
    }
  }

  private void deleteFile(Path file) {
    try {
      if (Files.isDirectory(file, LinkOption.NOFOLLOW_LINKS)) {
        log.error("Cannot delete file because it is a directory: {}", file);
        return;
      }
      Files.deleteIfExists(file);
    } catch (IOException failure) {
      log.error("Cannot delete file {}", file, failure);
    }
  }
}
