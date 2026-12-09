package it.gov.pagopa.mypay2pu.orchestrator.connector.pu.migration.client;

import it.gov.pagopa.mypay2pu.orchestrator.connector.pu.migration.config.PuMigrationApisHolder;
import it.gov.pagopa.mypay2pu.orchestrator.connector.pu.migration.config.PuMigrationApiClientConfig;
import it.gov.pagopa.mypay2pu.orchestrator.exception.InvalidFileException;
import it.gov.pagopa.pu.migration.dto.generated.MigrationFileTypeEnum;
import it.gov.pagopa.pu.migration.dto.generated.UploadDetails;
import it.gov.pagopa.pu.migration.dto.generated.UploadMigrationFileResponseDTO;
import it.gov.pagopa.pu.migration.dto.generated.Uploads;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;

import java.io.OutputStream;
import java.nio.file.Files;
import java.util.List;
import java.nio.file.Path;

@Service
@Slf4j
public class PuMigrationFileClient {

    private final PuMigrationApisHolder puMigrationApisHolder;
    private final PuMigrationApiClientConfig clientConfig;

    public PuMigrationFileClient(PuMigrationApisHolder puMigrationApisHolder, PuMigrationApiClientConfig clientConfig) {
        this.puMigrationApisHolder = puMigrationApisHolder;
        this.clientConfig = clientConfig;
    }

    public UploadMigrationFileResponseDTO uploadMigrationFile(
      String orgIpaCode,
      MigrationFileTypeEnum migrationFileType,
      Resource file,
      String accessToken
    ) {
        return puMigrationApisHolder.getMigrationFileApi(accessToken)
                .uploadMigrationFile(orgIpaCode, migrationFileType, file);
    }

    public Uploads getMigrationUpload(String orgIpaCode, Long uploadId, String accessToken) {
        return puMigrationApisHolder.getMigrationFileApi(accessToken)
                .getMigrationUpload(orgIpaCode, uploadId);
    }

    public List<UploadDetails> getMigrationUploadDetails(String orgIpaCode, Long uploadId, String accessToken) {
        return puMigrationApisHolder.getMigrationFileApi(accessToken)
                .getMigrationUploadDetails(orgIpaCode, uploadId);
    }

    public Resource getMigrationErrors(String orgIpaCode, Long uploadId, String accessToken) {
        try {
            return puMigrationApisHolder.getMigrationFileApi(accessToken)
                    .getMigrationErrors(orgIpaCode, uploadId);
        } catch (HttpClientErrorException.NotFound missingArchive) {
            log.info("PU returned no discard archive for upload {}", uploadId);
            return null;
        }
    }

    public boolean downloadMigrationErrors(String orgIpaCode, Long uploadId, String accessToken, Path target) {
        int maxAttempts = Math.max(1, clientConfig.getMaxAttempts());
        for (int attempt = 1; ; attempt++) {
            try {
                return downloadMigrationErrorsOnce(orgIpaCode, uploadId, accessToken, target);
            } catch (HttpClientErrorException.NotFound missingArchive) {
                return false;
            } catch (HttpClientErrorException | HttpServerErrorException failure) {
                if (attempt >= maxAttempts || (failure instanceof HttpClientErrorException
                    && !failure.getStatusCode().equals(HttpStatus.TOO_MANY_REQUESTS))) {
                    throw failure;
                }
                try {
                    Thread.sleep(clientConfig.getWaitTimeMillis());
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw new InvalidFileException("Interrupted while downloading discard archive for upload " + uploadId,
                        interrupted);
                }
            }
        }
    }

    private boolean downloadMigrationErrorsOnce(String orgIpaCode, Long uploadId, String accessToken, Path target) {
        return Boolean.TRUE.equals(puMigrationApisHolder.getRestTemplate().execute(
            clientConfig.getBaseUrl() + "/organization/{orgIpaCode}/migrations/{uploadId}/errors",
            HttpMethod.GET,
            request -> {
                request.getHeaders().setBearerAuth(accessToken);
                request.getHeaders().setAccept(List.of(MediaType.APPLICATION_OCTET_STREAM));
            },
            response -> {
                if (response.getStatusCode().equals(HttpStatus.NO_CONTENT)) {
                    return false;
                }
                if (!response.getStatusCode().is2xxSuccessful()) {
                    throw new InvalidFileException("Unexpected HTTP status while downloading discard archive: "
                        + response.getStatusCode());
                }
                try (OutputStream output = Files.newOutputStream(target)) {
                    return response.getBody().transferTo(output) > 0;
                }
            }, orgIpaCode, uploadId));
    }

}
