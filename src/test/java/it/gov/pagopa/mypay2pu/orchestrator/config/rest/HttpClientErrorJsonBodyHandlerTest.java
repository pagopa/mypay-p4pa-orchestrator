package it.gov.pagopa.mypay2pu.orchestrator.config.rest;

import it.gov.pagopa.mypay2pu.orchestrator.config.json.JsonConfig;
import it.gov.pagopa.mypay2pu.orchestrator.dto.generated.ErrorDTO;
import it.gov.pagopa.mypay2pu.orchestrator.dto.generated.ErrorDTO.CategoryEnum;
import it.gov.pagopa.mypay2pu.orchestrator.exception.*;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.mock.http.client.MockClientHttpRequest;
import org.springframework.mock.http.client.MockClientHttpResponse;
import org.springframework.web.client.HttpClientErrorException;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Map;
import java.util.function.BiFunction;

class HttpClientErrorJsonBodyHandlerTest {

  private final JsonMapper jsonMapper = new JsonConfig().objectMapperJackson3();

  HttpClientErrorJsonBodyHandlerTest() throws URISyntaxException {
  }

  private HttpClientErrorJsonBodyHandler<ErrorDTO> buildHttpClientErrorHandler() {
    return new HttpClientErrorJsonBodyHandler<>(jsonMapper, "APPNAME",
      ErrorDTO.class, ErrorDTO::getCode, ErrorDTO::getMessage);
  }

  private final URI url = new URI("http://www.sample.com");
  private final MockClientHttpRequest request = new MockClientHttpRequest(HttpMethod.GET, url);
  private final ErrorDTO expectedErrorDTO = new ErrorDTO(CategoryEnum.BAD_REQUEST, "BADREQUEST", "MESSAGE", "TRACEID");
  private final byte[] expectedErrorBytes = jsonMapper.writeValueAsBytes(expectedErrorDTO);

  @ParameterizedTest
  @EnumSource(HttpStatus.class)
  void testHandledStatus(HttpStatus httpStatus) {
    boolean expected = httpStatus.is4xxClientError() && httpStatus != HttpStatus.TOO_MANY_REQUESTS;

    Assertions.assertEquals(expected, HttpClientErrorJsonBodyHandler.HANDLED_STATUS.test(httpStatus));
  }

  @Test
  void testNoBodyException() {
    // Given
    HttpClientErrorJsonBodyHandler<ErrorDTO> httpClientHandler = buildHttpClientErrorHandler();
    try (MockClientHttpResponse response = new MockClientHttpResponse(new byte[0], HttpStatus.BAD_REQUEST)) {

      // When
      InvalidValueException result = Assertions.assertThrows(InvalidValueException.class, () -> httpClientHandler.handle(request, response));

      // Then
      Assertions.assertEquals("APPNAME_BAD_REQUEST", result.getCode());
      Assertions.assertEquals("400 Bad Request", result.getMessage());
    }
  }


  @Test
  void testBodyException() {
    // Given
    HttpClientErrorJsonBodyHandler<ErrorDTO> httpClientHandler = buildHttpClientErrorHandler();
    try (MockClientHttpResponse response = new MockClientHttpResponse(expectedErrorBytes, HttpStatus.BAD_REQUEST)) {

      // When
      InvalidValueException result = Assertions.assertThrows(InvalidValueException.class, () -> httpClientHandler.handle(request, response));

      // Then
      Assertions.assertEquals(expectedErrorDTO.getCode(), result.getCode());
      Assertions.assertEquals(expectedErrorDTO.getMessage(), result.getMessage());
    }
  }

  @Test
  void testNoJsonBodyException() {
    // Given
    HttpClientErrorJsonBodyHandler<ErrorDTO> httpClientHandler = buildHttpClientErrorHandler();
    try (MockClientHttpResponse response = new MockClientHttpResponse("INVALIDJSON".getBytes(), HttpStatus.BAD_REQUEST)) {

      // When
      HttpClientErrorException result = Assertions.assertThrows(HttpClientErrorException.class, () -> httpClientHandler.handle(request, response));

      // Then
      Assertions.assertEquals(HttpStatus.BAD_REQUEST, result.getStatusCode());
      Assertions.assertEquals("INVALIDJSON", result.getResponseBodyAsString());
    }
  }

  private final Map<HttpStatus, Class<? extends BaseBusinessException>> httpStatus2ExpectedException = Map.of(
    HttpStatus.CONFLICT, ConflictException.class,
    HttpStatus.FORBIDDEN, ForbiddenException.class,
    HttpStatus.UNAUTHORIZED, NotAuthorizedException.class,
    HttpStatus.NOT_FOUND, NotFoundException.class
  );

  @Test
  void testBuildDefaultHttpClientExceptionTranscoder(){
    BiFunction<HttpClientErrorJsonBodyHandler.HttpErrorResponse, ErrorDTO, RuntimeException> httpErrorTranscoder = HttpClientErrorJsonBodyHandler.buildDefaultHttpClientExceptionTranscoder("TEST", ErrorDTO::getCode, ErrorDTO::getMessage);
    ErrorDTO errorDTO = new ErrorDTO(CategoryEnum.BAD_REQUEST, "BAD_REQUEST", "MESSAGE", null);

    for (HttpStatus httpStatus : HttpStatus.values()) {
      RuntimeException result = httpErrorTranscoder
        .apply(new HttpClientErrorJsonBodyHandler.HttpErrorResponse(httpStatus, httpStatus.getReasonPhrase(), ""), errorDTO);

      Assertions.assertInstanceOf(BaseBusinessException.class, result);
      Assertions.assertSame(errorDTO.getCode(), ((BaseBusinessException)result).getCode());
      Assertions.assertSame(errorDTO.getMessage(), result.getMessage());

      Assertions.assertInstanceOf(Exception.class, result);

      Class<? extends BaseBusinessException> expectedException = httpStatus2ExpectedException.getOrDefault(httpStatus, InvalidValueException.class);
      Assertions.assertInstanceOf(expectedException, result);
    }
  }

  @Test
  void testBuildDefaultHttpClientExceptionTranscoder_noErrorCodeFunction(){
    BiFunction<HttpClientErrorJsonBodyHandler.HttpErrorResponse, ErrorDTO, RuntimeException> httpErrorTranscoder = HttpClientErrorJsonBodyHandler.buildDefaultHttpClientExceptionTranscoder("TEST", null, ErrorDTO::getMessage);
    ErrorDTO errorDTO = new ErrorDTO(CategoryEnum.BAD_REQUEST, "BAD_REQUEST", "MESSAGE", null);

    for (HttpStatus httpStatus : HttpStatus.values()) {
      RuntimeException result = httpErrorTranscoder
        .apply(new HttpClientErrorJsonBodyHandler.HttpErrorResponse(httpStatus, httpStatus.getReasonPhrase(), ""), errorDTO);

      Assertions.assertInstanceOf(BaseBusinessException.class, result);
      Assertions.assertEquals(
        "TEST_" + httpStatus.name(),
        ((BaseBusinessException)result).getCode());
      Assertions.assertSame(errorDTO.getMessage(), result.getMessage());

      Class<? extends BaseBusinessException> expectedException = httpStatus2ExpectedException.getOrDefault(httpStatus, InvalidValueException.class);
      Assertions.assertInstanceOf(expectedException, result);
    }
  }
}
