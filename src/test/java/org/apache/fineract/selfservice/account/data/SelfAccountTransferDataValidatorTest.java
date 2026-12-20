/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.account.data;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;

import org.apache.fineract.infrastructure.core.exception.InvalidJsonException;
import org.apache.fineract.infrastructure.core.exception.PlatformApiDataValidationException;
import org.apache.fineract.infrastructure.core.serialization.FromJsonHelper;
import org.apache.fineract.selfservice.account.service.SelfAccountTransferReadService;
import org.apache.fineract.selfservice.account.service.SelfBeneficiariesTPTReadPlatformService;
import org.apache.fineract.selfservice.security.service.PlatformSelfServiceSecurityContext;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class SelfAccountTransferDataValidatorTest {

  private final SelfAccountTransferDataValidator validator =
      new SelfAccountTransferDataValidator(
          mock(PlatformSelfServiceSecurityContext.class),
          mock(SelfAccountTransferReadService.class),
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
}
