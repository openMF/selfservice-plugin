/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.savings.data;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import jakarta.ws.rs.core.MultivaluedHashMap;
import jakarta.ws.rs.core.MultivaluedMap;
import jakarta.ws.rs.core.UriInfo;
import java.util.HashMap;
import org.apache.fineract.infrastructure.core.exception.InvalidJsonException;
import org.apache.fineract.infrastructure.core.exception.PlatformApiDataValidationException;
import org.apache.fineract.infrastructure.core.serialization.FromJsonHelper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

class SelfSavingsDataValidatorTest {

  private SelfSavingsDataValidator validator;

  @BeforeEach
  void setUp() {
    FromJsonHelper fromJsonHelper = new FromJsonHelper();
    validator = new SelfSavingsDataValidator(fromJsonHelper);
  }

  @Test
  void validateSavingsApplication_shouldThrowOnBlankJson() {
    assertThrows(InvalidJsonException.class, () -> validator.validateSavingsApplication(""));
    assertThrows(InvalidJsonException.class, () -> validator.validateSavingsApplication("   "));
  }

  @ParameterizedTest
  @NullAndEmptySource
  @ValueSource(strings = {"   ", "[]", "[{}]", "null", "true", "123", "\"text\""})
  void validateSavingsApplication_shouldRejectNonObjectJson(String json) {
    assertThrows(
        InvalidJsonException.class, () -> validator.validateSavingsApplication(json));
  }

  @Test
  void validateSavingsApplication_shouldThrowOnMissingClientId() {
    String json = "{\"productId\": 1}";
    assertThrows(
        PlatformApiDataValidationException.class, () -> validator.validateSavingsApplication(json));
  }

  @Test
  void validateSavingsApplication_shouldThrowOnNullClientId() {
    String json = "{\"clientId\": null}";
    assertThrows(
        PlatformApiDataValidationException.class, () -> validator.validateSavingsApplication(json));
  }

  @Test
  void validateSavingsApplication_shouldReturnClientIdOnValidInput() {
    String json = "{\"clientId\": 42}";
    HashMap<String, Object> result = validator.validateSavingsApplication(json);
    assertEquals(42L, result.get("clientId"));
  }

  @Test
  void validateSavingsApplication_shouldAcceptClientIdWithOtherFields() {
    String json = "{\"clientId\": 10, \"productId\": 1, \"locale\": \"en\"}";
    HashMap<String, Object> result = validator.validateSavingsApplication(json);
    assertEquals(10L, result.get("clientId"));
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "{\"clientId\": \"abc\"}",
        "{\"clientId\": 1.5}",
        "{\"clientId\": 99999999999999999999}"
      })
  void validateSavingsApplication_shouldRejectNonLongClientId(String json) {
    PlatformApiDataValidationException error =
        assertThrows(
            PlatformApiDataValidationException.class,
            () -> validator.validateSavingsApplication(json));
    assertEquals("clientId", error.getErrors().get(0).getParameterName());
  }

  // --- validateModifySavingsApplication ---

  @ParameterizedTest
  @ValueSource(strings = {"{}", "{\"externalId\": \"x\", \"nominalAnnualInterestRate\": 5.0}"})
  void validateModifySavingsApplication_shouldAllowOmittedClientId(String json) {
    HashMap<String, Object> result = validator.validateModifySavingsApplication(json);
    assertFalse(result.containsKey("clientId"));
  }

  @ParameterizedTest
  @ValueSource(strings = {"{\"clientId\": 42}", "{\"clientId\": \"42\"}"})
  void validateModifySavingsApplication_shouldReturnClientIdWhenValid(String json) {
    HashMap<String, Object> result = validator.validateModifySavingsApplication(json);
    assertEquals(42L, result.get("clientId"));
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "{\"clientId\": null}",
        "{\"clientId\": \"abc\"}",
        "{\"clientId\": 1.5}",
        "{\"clientId\": \"\"}",
        "{\"clientId\": 0}",
        "{\"clientId\": -1}",
        "{\"clientId\": \"-5\"}"
      })
  void validateModifySavingsApplication_shouldRejectInvalidClientId(String json) {
    PlatformApiDataValidationException error =
        assertThrows(
            PlatformApiDataValidationException.class,
            () -> validator.validateModifySavingsApplication(json));
    assertEquals("clientId", error.getErrors().get(0).getParameterName());
  }

  @ParameterizedTest
  @NullAndEmptySource
  @ValueSource(strings = {"   ", "[]", "[{\"clientId\": 1}]", "\"x\"", "123", "null", "true"})
  void validateModifySavingsApplication_shouldThrowOnBlankNullOrNonObjectJson(String json) {
    assertThrows(
        InvalidJsonException.class, () -> validator.validateModifySavingsApplication(json));
  }

  // --- validateRetrieveSavings ---

  @ParameterizedTest
  @ValueSource(strings = {"abc", "", "   ", "1.5", "99999999999", "-99999999999"})
  void validateRetrieveSavings_shouldRejectInvalidMonth(String month) {
    UriInfo uriInfo = uriInfoWithParams(month, "2026");

    PlatformApiDataValidationException error =
        assertThrows(
            PlatformApiDataValidationException.class,
            () -> validator.validateRetrieveSavings(uriInfo));

    assertEquals("month", error.getErrors().get(0).getParameterName());
    assertEquals(
        "validation.msg.savingsaccount.invalid.month",
        error.getErrors().get(0).getUserMessageGlobalisationCode());
  }

  @ParameterizedTest
  @ValueSource(strings = {"abc", "", "   ", "2026.5", "99999999999", "-99999999999"})
  void validateRetrieveSavings_shouldRejectInvalidYear(String year) {
    UriInfo uriInfo = uriInfoWithParams("5", year);

    PlatformApiDataValidationException error =
        assertThrows(
            PlatformApiDataValidationException.class,
            () -> validator.validateRetrieveSavings(uriInfo));

    assertEquals("year", error.getErrors().get(0).getParameterName());
    assertEquals(
        "validation.msg.savingsaccount.invalid.year",
        error.getErrors().get(0).getUserMessageGlobalisationCode());
  }

  @ParameterizedTest
  @ValueSource(strings = {"1999", "2101"})
  void validateRetrieveSavings_shouldRejectYearOutOfRange(String year) {
    UriInfo uriInfo = uriInfoWithParams("5", year);

    PlatformApiDataValidationException error =
        assertThrows(
            PlatformApiDataValidationException.class,
            () -> validator.validateRetrieveSavings(uriInfo));

    assertEquals("year", error.getErrors().get(0).getParameterName());
    assertEquals(
        "validation.msg.savingsaccount.invalid.year",
        error.getErrors().get(0).getUserMessageGlobalisationCode());
  }

  @ParameterizedTest
  @CsvSource({"1,2000", "5,2026", "12,2100"})
  void validateRetrieveSavings_shouldAcceptValidMonthAndYear(String month, String year) {
    UriInfo uriInfo = uriInfoWithParams(month, year);

    assertDoesNotThrow(() -> validator.validateRetrieveSavings(uriInfo));
  }

  private static UriInfo uriInfoWithParams(String month, String year) {
    MultivaluedMap<String, String> params = new MultivaluedHashMap<>();
    if (month != null) {
      params.putSingle("month", month);
    }
    if (year != null) {
      params.putSingle("year", year);
    }
    UriInfo uriInfo = mock(UriInfo.class);
    when(uriInfo.getQueryParameters()).thenReturn(params);
    return uriInfo;
  }
}
