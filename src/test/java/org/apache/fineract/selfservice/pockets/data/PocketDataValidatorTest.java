/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.pockets.data;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.Locale;
import org.apache.fineract.infrastructure.core.data.ApiParameterError;
import org.apache.fineract.infrastructure.core.exception.InvalidJsonException;
import org.apache.fineract.infrastructure.core.exception.PlatformApiDataValidationException;
import org.apache.fineract.infrastructure.core.exception.UnsupportedParameterException;
import org.apache.fineract.infrastructure.core.serialization.FromJsonHelper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class PocketDataValidatorTest {

  private PocketDataValidator validator;

  @BeforeEach
  void setUp() {
    validator = new PocketDataValidator(new FromJsonHelper());
  }

  // --- validateForLinkingAccounts ---

  @Test
  void validateForLinkingAccounts_shouldThrowOnBlankJson() {
    assertThrows(InvalidJsonException.class, () -> validator.validateForLinkingAccounts(""));
    assertThrows(InvalidJsonException.class, () -> validator.validateForLinkingAccounts("   "));
  }

  @Test
  void validateForLinkingAccounts_shouldAcceptUpperCaseAccountType() {
    String json = "{\"accountsDetail\":[{\"accountId\":11,\"accountType\":\"LOAN\"}]}";
    assertDoesNotThrow(() -> validator.validateForLinkingAccounts(json));
  }

  @Test
  void validateForLinkingAccounts_shouldAcceptLowerCaseAccountType() {
    String json = "{\"accountsDetail\":[{\"accountId\":11,\"accountType\":\"loan\"}]}";
    assertDoesNotThrow(() -> validator.validateForLinkingAccounts(json));
  }

  @Test
  void validateForLinkingAccounts_shouldAcceptSavingsAndShares() {
    String json =
        "{\"accountsDetail\":[{\"accountId\":1,\"accountType\":\"SAVINGS\"},"
            + "{\"accountId\":2,\"accountType\":\"SHARES\"}]}";
    assertDoesNotThrow(() -> validator.validateForLinkingAccounts(json));
  }

  @Test
  void validateForLinkingAccounts_shouldAcceptLowerCaseSavingsUnderTurkishLocale() {
    final Locale original = Locale.getDefault();
    final Locale originalDisplay = Locale.getDefault(Locale.Category.DISPLAY);
    final Locale originalFormat = Locale.getDefault(Locale.Category.FORMAT);
    Locale.setDefault(Locale.forLanguageTag("tr-TR"));
    try {
      String json = "{\"accountsDetail\":[{\"accountId\":1,\"accountType\":\"savings\"}]}";
      assertDoesNotThrow(() -> validator.validateForLinkingAccounts(json));
    } finally {
      Locale.setDefault(original);
      Locale.setDefault(Locale.Category.DISPLAY, originalDisplay);
      Locale.setDefault(Locale.Category.FORMAT, originalFormat);
    }
  }

  @Test
  void validateForLinkingAccounts_shouldAcceptNumericStringAccountId() {
    String json = "{\"accountsDetail\":[{\"accountId\":\"11\",\"accountType\":\"savings\"}]}";
    assertDoesNotThrow(() -> validator.validateForLinkingAccounts(json));
  }

  @ParameterizedTest
  @ValueSource(strings = {"\"abc\"", "1.5", "99999999999999999999"})
  void validateForLinkingAccounts_shouldRejectAccountIdsThatAreNotLongs(String invalidId) {
    String json =
        "{\"accountsDetail\":[{\"accountId\":" + invalidId + ",\"accountType\":\"savings\"}]}";
    PlatformApiDataValidationException error =
        assertThrows(
            PlatformApiDataValidationException.class,
            () -> validator.validateForLinkingAccounts(json));
    assertEquals("accountId", error.getErrors().getFirst().getParameterName());
  }

  @Test
  void validateForLinkingAccounts_shouldThrowOnMissingAccountsDetail() {
    assertThrows(
        PlatformApiDataValidationException.class, () -> validator.validateForLinkingAccounts("{}"));
  }

  @Test
  void validateForLinkingAccounts_shouldThrowOnEmptyAccountsDetail() {
    assertThrows(
        PlatformApiDataValidationException.class,
        () -> validator.validateForLinkingAccounts("{\"accountsDetail\":[]}"));
  }

  @Test
  void validateForLinkingAccounts_shouldThrowOnInvalidAccountType() {
    String json = "{\"accountsDetail\":[{\"accountId\":11,\"accountType\":\"CHECKING\"}]}";
    assertThrows(
        PlatformApiDataValidationException.class, () -> validator.validateForLinkingAccounts(json));
  }

  @Test
  void validateForLinkingAccounts_shouldThrowOnUnsupportedParameter() {
    String json =
        "{\"accountsDetail\":[{\"accountId\":11,\"accountType\":\"LOAN\"}],\"foo\":\"bar\"}";
    assertThrows(
        UnsupportedParameterException.class, () -> validator.validateForLinkingAccounts(json));
  }

  @Test
  void validateForLinkingAccounts_shouldThrowOnRootLevelAccountId() {
    // accountId/accountType are only valid nested inside accountsDetail, not at the root.
    String json =
        "{\"accountsDetail\":[{\"accountId\":11,\"accountType\":\"LOAN\"}],\"accountId\":5}";
    assertThrows(
        UnsupportedParameterException.class, () -> validator.validateForLinkingAccounts(json));
  }

  @Test
  void validateForLinkingAccounts_shouldThrowOnUnknownFieldInAccountsDetail() {
    String json = "{\"accountsDetail\":[{\"accountId\":11,\"accountType\":\"LOAN\",\"foo\":1}]}";
    assertThrows(
        UnsupportedParameterException.class, () -> validator.validateForLinkingAccounts(json));
  }

  @Test
  void validateForLinkingAccounts_shouldThrowOnNumberElement() {
    PlatformApiDataValidationException ex =
        assertThrows(
            PlatformApiDataValidationException.class,
            () -> validator.validateForLinkingAccounts("{\"accountsDetail\":[5]}"));
    ApiParameterError error = ex.getErrors().get(0);
    assertEquals(
        "validation.msg.pockets.accountsDetail.element.not.an.object",
        error.getUserMessageGlobalisationCode());
    assertEquals("Each accountsDetail entry must be an object.", error.getDefaultUserMessage());
  }

  @Test
  void validateForLinkingAccounts_shouldThrowOnNullElement() {
    assertThrows(
        PlatformApiDataValidationException.class,
        () -> validator.validateForLinkingAccounts("{\"accountsDetail\":[null]}"));
  }

  @Test
  void validateForLinkingAccounts_shouldThrowOnStringElement() {
    assertThrows(
        PlatformApiDataValidationException.class,
        () -> validator.validateForLinkingAccounts("{\"accountsDetail\":[\"abc\"]}"));
  }

  @Test
  void validateForLinkingAccounts_shouldThrowWhenOneElementIsNotAnObject() {
    String json = "{\"accountsDetail\":[{\"accountId\":11,\"accountType\":\"LOAN\"},5]}";
    assertThrows(
        PlatformApiDataValidationException.class, () -> validator.validateForLinkingAccounts(json));
  }

  // --- validateForDeLinkingAccounts ---

  @Test
  void validateForDeLinkingAccounts_shouldThrowOnBlankJson() {
    assertThrows(InvalidJsonException.class, () -> validator.validateForDeLinkingAccounts(""));
    assertThrows(InvalidJsonException.class, () -> validator.validateForDeLinkingAccounts("  "));
  }

  @Test
  void validateForDeLinkingAccounts_shouldAcceptValidPayload() {
    String json = "{\"pocketAccountMappingIds\":[10,11,9223372036854775807]}";
    assertDoesNotThrow(() -> validator.validateForDeLinkingAccounts(json));
  }

  @ParameterizedTest
  @ValueSource(strings = {"10.9", "18446744073709551626", "-9223372036854775809", "1e2147483648"})
  void validateForDeLinkingAccounts_shouldRejectIdsThatCannotBeConvertedExactly(String invalidId) {
    String json = "{\"pocketAccountMappingIds\":[" + invalidId + "]}";
    PlatformApiDataValidationException error =
        assertThrows(
            PlatformApiDataValidationException.class,
            () -> validator.validateForDeLinkingAccounts(json));
    assertEquals("pocketAccountMappingId", error.getErrors().getFirst().getParameterName());
  }

  @Test
  void validateForDeLinkingAccounts_shouldThrowOnMissingList() {
    assertThrows(
        PlatformApiDataValidationException.class,
        () -> validator.validateForDeLinkingAccounts("{}"));
  }

  @Test
  void validateForDeLinkingAccounts_shouldThrowOnEmptyList() {
    assertThrows(
        PlatformApiDataValidationException.class,
        () -> validator.validateForDeLinkingAccounts("{\"pocketAccountMappingIds\":[]}"));
  }

  @Test
  void validateForDeLinkingAccounts_shouldThrowOnUnsupportedParameter() {
    assertThrows(
        UnsupportedParameterException.class,
        () -> validator.validateForDeLinkingAccounts("{\"foo\":[1]}"));
  }

  @Test
  void validateForDeLinkingAccounts_shouldThrowOnNonNumericObjectElement() {
    assertThrows(
        PlatformApiDataValidationException.class,
        () -> validator.validateForDeLinkingAccounts("{\"pocketAccountMappingIds\":[{}]}"));
  }

  @Test
  void validateForDeLinkingAccounts_shouldThrowOnNullElement() {
    assertThrows(
        PlatformApiDataValidationException.class,
        () -> validator.validateForDeLinkingAccounts("{\"pocketAccountMappingIds\":[null]}"));
  }

  @Test
  void validateForDeLinkingAccounts_shouldThrowOnNonNumericStringElement() {
    assertThrows(
        PlatformApiDataValidationException.class,
        () -> validator.validateForDeLinkingAccounts("{\"pocketAccountMappingIds\":[\"abc\"]}"));
  }
}
