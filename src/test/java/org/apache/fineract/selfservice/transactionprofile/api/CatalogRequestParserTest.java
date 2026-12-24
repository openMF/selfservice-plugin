/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.transactionprofile.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.apache.fineract.infrastructure.core.exception.PlatformApiDataValidationException;
import org.apache.fineract.selfservice.transactionprofile.domain.ProfileField;
import org.junit.jupiter.api.Test;

class CatalogRequestParserTest {

  private static void refused(final ProfileField field, final String options) {
    assertThrows(
        PlatformApiDataValidationException.class,
        () -> CatalogRequestParser.parse(field, "{\"options\":" + options + "}"));
  }

  @Test
  void readsActivitiesWithTheirSector() {
    final var options =
        CatalogRequestParser.parse(
            ProfileField.ECONOMIC_ACTIVITY,
            "{\"options\":[{\"key\":\"0111\",\"name\":\" Cultivo \",\"parentKey\":\"S1\"}]}");
    assertEquals("Cultivo", options.get(0).name());
    assertEquals("S1", options.get(0).parentKey());
    refused(ProfileField.ECONOMIC_ACTIVITY, "[{\"key\":\"0111\",\"name\":\"Cultivo\"}]");
  }

  @Test
  void rangesAndPeriodsNeedTheirNumbers() {
    refused(ProfileField.DEPOSIT_AMOUNT, "[{\"key\":\"A\",\"name\":\"De 1 a 5\"}]");
    refused(ProfileField.DEPOSIT_AMOUNT, "[{\"key\":\"A\",\"name\":\"X\",\"min\":5,\"max\":1}]");
    refused(ProfileField.INCOME_PERIOD, "[{\"key\":\"A\",\"name\":\"Nunca\",\"min\":0}]");
    refused(ProfileField.OCCUPATION, "[{\"key\":\"A\",\"name\":\"X\",\"min\":1}]");
  }

  @Test
  void aRepeatedKeyOrAnEmptyRequiredCatalogueIsRefused() {
    refused(
        ProfileField.OCCUPATION, "[{\"key\":\"A\",\"name\":\"X\"},{\"key\":\"A\",\"name\":\"Y\"}]");
    refused(ProfileField.SOURCE_OF_FUNDS, "[]");
    assertEquals(0, CatalogRequestParser.parse(ProfileField.OCCUPATION, "{\"options\":[]}").size());
  }
}
