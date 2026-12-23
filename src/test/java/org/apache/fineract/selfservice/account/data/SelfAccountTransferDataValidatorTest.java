/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.account.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Map;
import org.apache.fineract.infrastructure.core.exception.InvalidJsonException;
import org.apache.fineract.infrastructure.core.exception.PlatformApiDataValidationException;
import org.apache.fineract.infrastructure.core.serialization.FromJsonHelper;
import org.apache.fineract.selfservice.account.service.SelfAccountTransferReadService;
import org.apache.fineract.selfservice.account.service.SelfBeneficiariesTPTReadPlatformService;
import org.apache.fineract.selfservice.security.service.PlatformSelfServiceSecurityContext;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class SelfAccountTransferDataValidatorTest {

  private final SelfAccountTransferReadService readService =
      mock(SelfAccountTransferReadService.class);
  private final SelfAccountTransferDataValidator validator =
      new SelfAccountTransferDataValidator(
          mock(PlatformSelfServiceSecurityContext.class),
          readService,
          mock(SelfBeneficiariesTPTReadPlatformService.class),
          new FromJsonHelper());

  @ParameterizedTest
  @ValueSource(strings = {"[]", "\"x\"", "123", "true", "null"})
  void validateCreate_nonObjectJson_throwsInvalidJsonException(String body) {
    assertThrows(InvalidJsonException.class, () -> validator.validateCreate("", body));
  }

  // The ids are read as Long, so a value past Integer.MAX_VALUE must not break the int check.
  @ParameterizedTest
  @ValueSource(
      strings = {
        "fromOfficeId",
        "fromClientId",
        "fromAccountId",
        "toOfficeId",
        "toClientId",
        "toAccountId"
      })
  void validateCreate_idAboveIntRange_isAValidationErrorNotA500(String idField) {
    String body = "{\"" + idField + "\": 3000000000}";

    PlatformApiDataValidationException error =
        assertThrows(
            PlatformApiDataValidationException.class, () -> validator.validateCreate("", body));

    // the other required fields are missing, but a large id itself is a valid Long
    assertFalse(
        error.getErrors().stream().anyMatch(e -> idField.equals(e.getParameterName())), idField);
  }

  @ParameterizedTest
  @CsvSource({
    "fromOfficeId, \"abc\"",
    "fromClientId, 1.5",
    "fromAccountId, \"abc\"",
    "toOfficeId, 1.5",
    "toClientId, \"abc\"",
    "toAccountId, 99999999999999999999"
  })
  void validateCreate_idThatIsNotALong_isAValidationErrorNotA500(String idField, String value) {
    String body = "{\"" + idField + "\": " + value + "}";

    PlatformApiDataValidationException error =
        assertThrows(
            PlatformApiDataValidationException.class, () -> validator.validateCreate("", body));

    assertTrue(
        error.getErrors().stream().anyMatch(e -> idField.equals(e.getParameterName())), idField);
  }

  @Test
  void validateCreate_validIds_returnsTheAccounts() {
    SelfAccountTemplateData from = new SelfAccountTemplateData(11L, 2, 12L, 13L);
    SelfAccountTemplateData to = new SelfAccountTemplateData(21L, 2, 22L, 23L);
    when(readService.retrieveSelfAccountTemplateData(any())).thenReturn(List.of(from, to));
    String body =
        "{\"fromAccountId\": 11, \"fromClientId\": 12, \"fromOfficeId\": 13, \"fromAccountType\":"
            + " 2, \"toAccountId\": \"21\", \"toClientId\": 22, \"toOfficeId\": 23,"
            + " \"toAccountType\": 2, \"transferDate\": \"24 December 2026\", \"dateFormat\": \"dd"
            + " MMMM yyyy\", \"locale\": \"en\", \"transferAmount\": 5, \"transferDescription\":"
            + " \"rent\"}";

    Map<String, Object> result = validator.validateCreate("", body);

    assertEquals(from, result.get("fromAccount"));
    assertEquals(to, result.get("toAccount"));
  }
}
