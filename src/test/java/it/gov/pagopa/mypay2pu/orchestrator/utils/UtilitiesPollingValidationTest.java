package it.gov.pagopa.mypay2pu.orchestrator.utils;

import java.time.Duration;
import java.util.stream.Stream;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class UtilitiesPollingValidationTest {

  @ParameterizedTest
  @ValueSource(longs = {1, 10, 1800, Long.MAX_VALUE})
  void givenPositiveWholeSecondsWhenValidatePositiveWholeSecondsThenAcceptsDuration(long seconds) {
    Duration value = Duration.ofSeconds(seconds);

    assertDoesNotThrow(() -> Utilities.validatePositiveWholeSeconds("status-poll-interval", value));
  }

  @ParameterizedTest
  @MethodSource("invalidPositiveDurations")
  void givenInvalidDurationWhenValidatePositiveWholeSecondsThenPreservesErrorMessage(Duration value) {
    IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
      () -> Utilities.validatePositiveWholeSeconds("status-timeout", value));

    assertEquals("status-timeout must be a positive whole number of seconds", exception.getMessage());
  }

  @ParameterizedTest
  @MethodSource("validMinimumDurations")
  void givenDurationAtOrAboveMinimumWhenValidateWholeSecondsAtLeastThenAcceptsDuration(
    Duration value, Duration minimum) {
    assertDoesNotThrow(() -> Utilities.validateWholeSecondsAtLeast("status-timeout", value, minimum));
  }

  @ParameterizedTest
  @MethodSource("invalidMinimumDurations")
  void givenInvalidDurationWhenValidateWholeSecondsAtLeastThenPreservesErrorMessage(
    String name, Duration value, Duration minimum, String message) {
    IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
      () -> Utilities.validateWholeSecondsAtLeast(name, value, minimum));

    assertEquals(message, exception.getMessage());
  }

  @ParameterizedTest
  @ValueSource(longs = {30, 31, Long.MAX_VALUE})
  void givenTimeoutAtOrAboveIntervalWhenValidateTimeoutAtLeastPollIntervalThenAcceptsTimeout(long seconds) {
    Duration timeout = Duration.ofSeconds(seconds);
    Duration interval = Duration.ofSeconds(30);

    assertDoesNotThrow(() -> Utilities.validateTimeoutAtLeastPollInterval("status-timeout", timeout, interval));
  }

  @ParameterizedTest
  @ValueSource(strings = {"status-timeout", "timeouts.defaults.short-running", "timeouts.defaults.long-running"})
  void givenTimeoutBelowIntervalWhenValidateTimeoutAtLeastPollIntervalThenPreservesErrorMessage(String name) {
    Duration timeout = Duration.ofSeconds(30);
    Duration interval = Duration.ofSeconds(31);
    IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
      () -> Utilities.validateTimeoutAtLeastPollInterval(name, timeout, interval));

    assertEquals(name + " must be at least status-poll-interval", exception.getMessage());
  }

  private static Stream<Arguments> invalidPositiveDurations() {
    return Stream.of(
      Arguments.of((Duration) null),
      Arguments.of(Duration.ZERO),
      Arguments.of(Duration.ofSeconds(-1)),
      Arguments.of(Duration.ofMillis(-1)),
      Arguments.of(Duration.ofMillis(999)),
      Arguments.of(Duration.ofMillis(1500))
    );
  }

  private static Stream<Arguments> validMinimumDurations() {
    return Stream.of(
      Arguments.of(Duration.ofSeconds(10), Duration.ofSeconds(10)),
      Arguments.of(Duration.ofSeconds(11), Duration.ofSeconds(10)),
      Arguments.of(Duration.ofMinutes(30), Duration.ofMinutes(30)),
      Arguments.of(Duration.ofHours(1), Duration.ofMinutes(30))
    );
  }

  private static Stream<Arguments> invalidMinimumDurations() {
    Duration minimumInterval = Duration.ofSeconds(10);
    Duration minimumTimeout = Duration.ofMinutes(30);
    String intervalMessage = "status-poll-interval must be a whole number of seconds and at least 10 seconds";
    String timeoutMessage =
      "timeouts.defaults.short-running must be a whole number of seconds and at least 1800 seconds";
    return Stream.of(
      Arguments.of("status-poll-interval", null, minimumInterval, intervalMessage),
      Arguments.of("status-poll-interval", Duration.ZERO, minimumInterval, intervalMessage),
      Arguments.of("status-poll-interval", Duration.ofSeconds(-1), minimumInterval, intervalMessage),
      Arguments.of("status-poll-interval", Duration.ofSeconds(9), minimumInterval, intervalMessage),
      Arguments.of("status-poll-interval", Duration.ofMillis(10500), minimumInterval, intervalMessage),
      Arguments.of("timeouts.defaults.short-running", null, minimumTimeout, timeoutMessage),
      Arguments.of("timeouts.defaults.short-running", Duration.ofSeconds(1799), minimumTimeout, timeoutMessage),
      Arguments.of("timeouts.defaults.short-running", Duration.ofMillis(1800500), minimumTimeout, timeoutMessage)
    );
  }
}
