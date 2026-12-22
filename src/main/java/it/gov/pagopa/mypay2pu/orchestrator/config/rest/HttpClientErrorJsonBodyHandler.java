package it.gov.pagopa.mypay2pu.orchestrator.config.rest;

import it.gov.pagopa.mypay2pu.orchestrator.exception.*;
import it.gov.pagopa.mypay2pu.orchestrator.utils.Utilities;
import jakarta.annotation.Nonnull;
import lombok.Getter;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.Objects;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * It will transcode Http client errors (see {@link #HANDLED_STATUS}) using the provided transcoder.
 * When the error body cannot be deserialized, the default Spring {@link HttpClientErrorException} is thrown.
 * <p>5xx and 429 are not handled here: they are left to the default RestClient status handler (429 is also retried by {@link TransientErrorRetryInterceptor}).
 * <p>The response body must be readable, so it requires {@link RestClient.Builder#bufferContent(java.util.function.BiPredicate)} if other interceptors read it.
 */
@Slf4j
@Getter
public class HttpClientErrorJsonBodyHandler<T> implements RestClient.ResponseSpec.ErrorHandler {

  /** To be used with {@link RestClient.Builder#defaultStatusHandler(Predicate, RestClient.ResponseSpec.ErrorHandler)} */
  public static final Predicate<HttpStatusCode> HANDLED_STATUS = status ->
    status.is4xxClientError() && status.value() != HttpStatus.TOO_MANY_REQUESTS.value();

  /** The information required to transcode an Http error response */
  public record HttpErrorResponse(HttpStatusCode statusCode, String statusText, String body) {
    public String message() {
      return statusCode.value() + " " + statusText;
    }
  }

  private final String applicationName;
  private final JsonMapper jsonMapper;
  private final Class<T> errorDtoClass;
  private final BiFunction<HttpErrorResponse, T, RuntimeException> errorTranscoder;

  public HttpClientErrorJsonBodyHandler(
    JsonMapper jsonMapper,
    String applicationName,
    Class<T> errorDtoClass,
    Function<T, String> errorDto2CodeFunction,
    Function<T, String> errorDto2MessageFunction
  ) {
    this(jsonMapper,
      applicationName,
      errorDtoClass,
      buildDefaultHttpClientExceptionTranscoder(applicationName, errorDto2CodeFunction, errorDto2MessageFunction)
    );
  }

  public HttpClientErrorJsonBodyHandler(JsonMapper jsonMapper, String applicationName, Class<T> errorDtoClass, BiFunction<HttpErrorResponse, T, RuntimeException> httpClientExceptionTranscoder) {
    this.applicationName = applicationName;
    this.jsonMapper = jsonMapper;
    this.errorDtoClass = errorDtoClass;
    this.errorTranscoder = httpClientExceptionTranscoder;
  }

  @Override
  public void handle(@Nonnull HttpRequest request, @Nonnull ClientHttpResponse response) throws IOException {
    HttpStatusCode statusCode = response.getStatusCode();
    String statusText = response.getStatusText();
    byte[] bodyBytes = response.getBody().readAllBytes();
    MediaType contentType = response.getHeaders().getContentType();
    Charset charset = contentType != null && contentType.getCharset() != null ? contentType.getCharset() : StandardCharsets.UTF_8;
    String body = new String(bodyBytes, charset);

    try {
      T errorDTO = errorDtoClass != null && bodyBytes.length > 0
        ? jsonMapper.readValue(body, errorDtoClass)
        : null;
      throw errorTranscoder.apply(new HttpErrorResponse(statusCode, statusText, body), errorDTO);
    } catch (JacksonException jacksonException) {
      log.info("Cannot deserialize error response from request {} {} - {}",
        request.getMethod(),
        Utilities.removePiiFromURI(request.getURI()),
        jacksonException.getMessage());
      throw HttpClientErrorException.create(statusCode, statusText, response.getHeaders(), bodyBytes, charset);
    }
  }

  /** A default transcoder required to invoke {@link HttpClientErrorJsonBodyHandler} which will transcode the Http client error into a BaseBusinessException using the errorDTO normalizer function */
  public static <T> BiFunction<HttpErrorResponse, T, RuntimeException> buildDefaultHttpClientExceptionTranscoder(
    String applicationName,
    Function<T, String> errorDto2CodeFunction,
    Function<T, String> errorDto2MessageFunction
  ) {
    return (errorResponse, errorDTO) -> {
      HttpStatus httpStatus = (HttpStatus) errorResponse.statusCode();
      String code = applicationName + "_" + httpStatus.name();
      String message = errorResponse.message();

      if(errorDTO != null) {
        if(errorDto2CodeFunction != null) {
          code = Objects.requireNonNullElse(
            errorDto2CodeFunction.apply(errorDTO),
            code);
        }
        if(errorDto2MessageFunction != null) {
          message = Objects.requireNonNullElse(
            errorDto2MessageFunction.apply(errorDTO),
            message);
        }
      }

      return switch (httpStatus) {
        case CONFLICT -> new ConflictException(code, message);
        case FORBIDDEN -> new ForbiddenException(code, message);
        case UNAUTHORIZED -> new NotAuthorizedException(code, message);
        case NOT_FOUND -> new NotFoundException(code, message);
        default -> new InvalidValueException(code, message);
      };
    };
  }
}
