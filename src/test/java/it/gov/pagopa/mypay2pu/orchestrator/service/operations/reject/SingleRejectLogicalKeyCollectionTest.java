package it.gov.pagopa.mypay2pu.orchestrator.service.operations.reject;

import it.gov.pagopa.mypay2pu.orchestrator.exception.InvalidValueException;
import it.gov.pagopa.mypay2pu.orchestrator.utils.rejectlogicalkey.KeylessRejectLogicalKeyCollection;
import it.gov.pagopa.mypay2pu.orchestrator.utils.rejectlogicalkey.SingleRejectLogicalKeyCollection;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SingleRejectLogicalKeyCollectionTest {
  @Test
  void givenPaddedDuplicatesWhenFormatThenPreservesFirstOccurrenceOrder() {
    var keys = new SingleRejectLogicalKeyCollection();
    assertFalse(keys.hasRows());
    keys.add(" A ");
    keys.add("B");
    keys.add("A");

    assertTrue(keys.hasRows());
    assertEquals("A,B", keys.format());
  }

  @ParameterizedTest
  @NullAndEmptySource
  @ValueSource(strings = {" ", "\u2003", "a,b", "a|b"})
  void givenInvalidValuesWhenAddThenRejectsThem(String value) {
    var keys = new SingleRejectLogicalKeyCollection();

    assertThrows(InvalidValueException.class, () -> keys.add(value));
    assertFalse(keys.hasRows());
  }

  @Test
  void givenEmptyCollectionWhenFormatThenRejectsIt() {
    var keys = new SingleRejectLogicalKeyCollection();

    assertThrows(InvalidValueException.class, keys::format);
  }

  @Test
  void givenKeylessRowWhenMarkRowThenRecordsItWithoutCreatingAKey() {
    var keys = new KeylessRejectLogicalKeyCollection();
    assertFalse(keys.hasRows());

    keys.markRow();

    assertTrue(keys.hasRows());
    assertThrows(InvalidValueException.class, keys::format);
  }

  @Test
  void givenLongKeyWhenAddThenDoesNotApplyAnUnconfiguredLengthLimit() {
    var keys = new SingleRejectLogicalKeyCollection();
    String longValue = "x".repeat(10_000);

    keys.add(longValue);

    assertEquals(longValue, keys.format());
  }
}
