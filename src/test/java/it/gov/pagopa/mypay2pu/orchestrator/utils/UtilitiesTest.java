package it.gov.pagopa.mypay2pu.orchestrator.utils;


import it.gov.pagopa.mypay2pu.orchestrator.exception.InvalidValueException;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.MDC;

import java.net.URI;
import java.time.Duration;
import java.util.stream.Stream;

public class UtilitiesTest {

  public static void setTraceId(String traceId) {
    MDC.put("traceId", traceId);
  }
  public static void clearTraceIdContext(){
    MDC.clear();
  }

  @Test
  void testGetTraceId(){
    // Given
    String expectedResult = "TRACEID";
    setTraceId(expectedResult);

    // When
    String result = Utilities.getTraceId();

    // Then
    Assertions.assertSame(expectedResult, result);
    clearTraceIdContext();
  }

  @Test
  void givenUriWhenRemovePiiFromURIThenOk(){
    String result = Utilities.removePiiFromURI(URI.create("https://host/path?param1=PII&param2=noPII"));
    Assertions.assertEquals("https://host/path?param1=***&param2=***", result);
  }

  @Test
  void givenNullUriWhenRemovePiiFromURIThenOk(){
    Assertions.assertNull(Utilities.removePiiFromURI(null));
  }

  @Test
  void givenNullValueWhenToNonNegativeIntegerThenReturnsNull() {
    Assertions.assertNull(Utilities.toNonNegativeInteger(null, "numRows"));
  }

  @Test
  void givenNonNegativeValueWhenToNonNegativeIntegerThenReturnsInteger() {
    Assertions.assertEquals(12, Utilities.toNonNegativeInteger(12L, "numRows"));
  }

  @Test
  void givenNegativeValueWhenToNonNegativeIntegerThenThrowsInvalidValueException() {
    Assertions.assertThrows(
      InvalidValueException.class,
      () -> Utilities.toNonNegativeInteger(-1L, "numRows")
    );
  }

  @Test
  void givenValueAboveIntegerRangeWhenToNonNegativeIntegerThenThrowsInvalidValueException() {
    Assertions.assertThrows(
      InvalidValueException.class,
      () -> Utilities.toNonNegativeInteger((long) Integer.MAX_VALUE + 1, "numRows")
    );
  }

  @ParameterizedTest
  @ValueSource(longs = {0, 1, 500, 999999999})
  void givenDurationAtLeastOneSecondWhenValidateDurationGreaterThanOneSecondThenAcceptsDuration(long nanos) {
    Duration value = Duration.ofSeconds(1, nanos);

    Assertions.assertDoesNotThrow(() -> Utilities.validateDurationGreaterThanOneSecond("status-poll-interval", value));
  }

  @ParameterizedTest
  @MethodSource("invalidPositiveDurations")
  void givenInvalidDurationWhenValidateDurationGreaterThanOneSecondThenRejectsDuration(Duration value) {
    IllegalArgumentException exception = Assertions.assertThrows(IllegalArgumentException.class,
      () -> Utilities.validateDurationGreaterThanOneSecond("status-timeout", value));

    Assertions.assertEquals("status-timeout must be at least 1 seconds", exception.getMessage());
  }

  @ParameterizedTest
  @MethodSource("validMinimumDurations")
  void givenDurationAtOrAboveMinimumWhenValidateDurationGreaterThanThenAcceptsDuration(
    Duration value, Duration minimum) {
    Assertions.assertDoesNotThrow(() -> Utilities.validateDurationGreaterThan("status-timeout", value, minimum));
  }

  @ParameterizedTest
  @MethodSource("invalidMinimumDurations")
  void givenInvalidDurationWhenValidateDurationGreaterThanThenRejectsDuration(
    String name, Duration value, Duration minimum, String message) {
    IllegalArgumentException exception = Assertions.assertThrows(IllegalArgumentException.class,
      () -> Utilities.validateDurationGreaterThan(name, value, minimum));

    Assertions.assertEquals(message, exception.getMessage());
  }

  @ParameterizedTest
  @ValueSource(longs = {30, 31, Long.MAX_VALUE})
  void givenTimeoutAtOrAboveIntervalWhenValidateDurationGreaterThanThenAcceptsTimeout(long seconds) {
    Duration timeout = Duration.ofSeconds(seconds);
    Duration interval = Duration.ofSeconds(30);

    Assertions.assertDoesNotThrow(() -> Utilities.validateDurationGreaterThan("status-timeout", timeout, interval));
  }

  @ParameterizedTest
  @ValueSource(strings = {"status-timeout", "timeouts.defaults.short-running", "timeouts.defaults.long-running"})
  void givenTimeoutBelowIntervalWhenValidateDurationGreaterThanThenReportsMinimum(String name) {
    Duration timeout = Duration.ofSeconds(30);
    Duration interval = Duration.ofSeconds(31);
    IllegalArgumentException exception = Assertions.assertThrows(IllegalArgumentException.class,
      () -> Utilities.validateDurationGreaterThan(name, timeout, interval));

    Assertions.assertEquals(name + " must be at least 31 seconds", exception.getMessage());
  }

  private static Stream<Arguments> invalidPositiveDurations() {
    return Stream.of(
      Arguments.of((Duration) null),
      Arguments.of(Duration.ZERO),
      Arguments.of(Duration.ofSeconds(-1)),
      Arguments.of(Duration.ofMillis(-1)),
      Arguments.of(Duration.ofMillis(999))
    );
  }

  private static Stream<Arguments> validMinimumDurations() {
    return Stream.of(
      Arguments.of(Duration.ofSeconds(10), Duration.ofSeconds(10)),
      Arguments.of(Duration.ofSeconds(11), Duration.ofSeconds(10)),
      Arguments.of(Duration.ofSeconds(10, 1), Duration.ofSeconds(10)),
      Arguments.of(Duration.ofMillis(10500), Duration.ofSeconds(10)),
      Arguments.of(Duration.ofMillis(1500), Duration.ofMillis(1500)),
      Arguments.of(Duration.ofSeconds(1, 2), Duration.ofSeconds(1, 1)),
      Arguments.of(Duration.ofMinutes(30), Duration.ofMinutes(30)),
      Arguments.of(Duration.ofMillis(1800500), Duration.ofMinutes(30)),
      Arguments.of(Duration.ofHours(1), Duration.ofMinutes(30))
    );
  }

  private static Stream<Arguments> invalidMinimumDurations() {
    Duration minimumInterval = Duration.ofSeconds(10);
    Duration minimumTimeout = Duration.ofMinutes(30);
    String intervalMessage = "status-poll-interval must be at least 10 seconds";
    String timeoutMessage =
      "timeouts.defaults.short-running must be at least 1800 seconds";
    return Stream.of(
      Arguments.of("status-poll-interval", null, minimumInterval, intervalMessage),
      Arguments.of("status-poll-interval", Duration.ZERO, minimumInterval, intervalMessage),
      Arguments.of("status-poll-interval", Duration.ofSeconds(-1), minimumInterval, intervalMessage),
      Arguments.of("status-poll-interval", Duration.ofSeconds(9), minimumInterval, intervalMessage),
      Arguments.of("status-poll-interval", Duration.ofNanos(9999999999L), minimumInterval, intervalMessage),
      Arguments.of("status-timeout", Duration.ofMillis(1499), Duration.ofMillis(1500),
        "status-timeout must be at least 1.5 seconds"),
      Arguments.of("status-timeout", Duration.ofSeconds(1), Duration.ofSeconds(1, 1),
        "status-timeout must be at least 1.000000001 seconds"),
      Arguments.of("timeouts.defaults.short-running", null, minimumTimeout, timeoutMessage),
      Arguments.of("timeouts.defaults.short-running", Duration.ofSeconds(1799), minimumTimeout, timeoutMessage),
      Arguments.of("timeouts.defaults.short-running", Duration.ofMillis(1799999), minimumTimeout, timeoutMessage)
    );
  }
}
