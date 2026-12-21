/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.infrastructure.core.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import org.apache.fineract.infrastructure.core.domain.FineractPlatformTenant;
import org.apache.fineract.infrastructure.core.repository.TenantDatePreferenceRepository;
import org.apache.fineract.infrastructure.core.service.ThreadLocalContextUtil;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

class TransactionDateUtilTest {

  private final TransactionDateUtil dates =
      new TransactionDateUtil(mock(TenantDatePreferenceRepository.class));

  @BeforeEach
  void setUp() {
    ThreadLocalContextUtil.setTenant(
        FineractPlatformTenant.builder()
            .id(1L)
            .tenantIdentifier("default")
            .timezoneId("UTC")
            .build());
  }

  @AfterEach
  void tearDown() {
    ThreadLocalContextUtil.clearTenant();
  }

  @ParameterizedTest
  @ValueSource(strings = {"fr_FR", "fr-FR"})
  void parsesFrenchDateWithoutFallingBackToTenantToday(String locale) {
    String result =
        dates.formatTransactionDateForFineract("15 février 2025", "dd MMMM yyyy", locale);

    assertEquals(LocalDate.of(2025, 2, 15), OffsetDateTime.parse(result).toLocalDate());
  }

  @ParameterizedTest
  @ValueSource(strings = {"fr_FR", "fr-FR"})
  void formatsTenantDateInFrench(String locale) {
    assertTenantDate(locale, Locale.FRANCE);
  }

  @ParameterizedTest
  @NullAndEmptySource
  @ValueSource(strings = {" ", "en", "en_US", "en-US"})
  void formatsTenantDateInEnglishForEnglishOrMissingLocale(String locale) {
    assertTenantDate(locale, Locale.ENGLISH);
  }

  private void assertTenantDate(String locale, Locale expectedLocale) {
    String pattern = "EEEE dd MMMM yyyy";
    DateTimeFormatter formatter = DateTimeFormatter.ofPattern(pattern, expectedLocale);
    LocalDate before = LocalDate.now(ZoneOffset.UTC);
    String result = dates.getCurrentDateForFineract(pattern, locale);
    LocalDate after = LocalDate.now(ZoneOffset.UTC);

    // Allow for midnight UTC during the call.
    assertTrue(
        result.equals(before.format(formatter)) || result.equals(after.format(formatter)),
        () -> "Unexpected tenant date for " + locale + ": " + result);
  }
}
