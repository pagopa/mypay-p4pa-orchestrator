package it.gov.pagopa.mypay2pu.orchestrator.service.file;

import it.gov.pagopa.mypay2pu.orchestrator.utils.AESUtils;
import it.gov.pagopa.mypay2pu.orchestrator.utils.FileUtils;

import java.io.File;
import java.nio.file.Path;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

@Service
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
    if (fileEncryptionEnabled) {
      List<Path> encryptedFiles = files.stream()
        .map(file -> AESUtils.encrypt(fileEncryptPassword, file.toFile()))
        .map(File::toPath)
        .toList();
      files.forEach(FileUtils::deletePath);
      return encryptedFiles;
    }
    return files;
  }

  public Path decryptFile(Path sourcePath, Path workingDirectory) {
    if (fileEncryptionEnabled) {
      String filename = sourcePath.getFileName().toString();
      String plainFileName = filename.replace(AESUtils.CIPHER_EXTENSION, "");
      Path decryptedFilePath = workingDirectory.resolve(plainFileName);
      AESUtils.decrypt(fileEncryptPassword, sourcePath.toFile(), decryptedFilePath.toFile());
      return decryptedFilePath;
    }
    return sourcePath;
  }
}
