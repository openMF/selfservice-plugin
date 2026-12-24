/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.transactionprofile.api;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.apache.commons.lang3.StringUtils;
import org.apache.fineract.infrastructure.core.exception.PlatformApiDataValidationException;
import org.apache.fineract.selfservice.transactionprofile.domain.ProfileField;
import org.apache.fineract.selfservice.transactionprofile.domain.ProfileOption;

/** Reads and validates a catalogue sent by staff. */
final class CatalogRequestParser {

  static final int MAX_OPTIONS = 5000;

  private static final int MAX_NAME = 200;
  private static final int DAYS = 366;
  private static final String KEY = "[A-Z0-9][A-Z0-9_]{0,39}";
  private static final String NUMBER = "\\d{1,12}(\\.\\d{1,2})?";

  private CatalogRequestParser() {}

  static List<ProfileOption> parse(final ProfileField field, final String body) {
    final JsonElement options = ProfileRequestParser.object(body).get("options");
    if (options == null || !options.isJsonArray()) {
      throw invalid("options.invalid", "Send the list of options.");
    }
    final JsonArray rows = options.getAsJsonArray();
    if (rows.size() > MAX_OPTIONS || rows.isEmpty() && !field.isOptional()) {
      throw invalid("options.size", "Send from 1 to " + MAX_OPTIONS + " options.");
    }
    final Set<String> keys = new HashSet<>();
    final List<ProfileOption> out = new ArrayList<>();
    for (int i = 0; i < rows.size(); i++) {
      final ProfileOption option =
          rows.get(i).isJsonObject() ? option(field, rows.get(i).getAsJsonObject()) : null;
      if (option == null || !keys.add(option.key())) {
        throw invalid(
            "options.row.invalid",
            "Option " + (i + 1) + " is incomplete, not valid, or repeats a key.");
      }
      out.add(option);
    }
    return out;
  }

  /** {@code null} when it is not valid. */
  private static ProfileOption option(final ProfileField field, final JsonObject row) {
    final String key = ProfileRequestParser.string(row, "key");
    final String name = name(row, "name");
    final String nameEn = name(row, "nameEn");
    final String parent = ProfileRequestParser.string(row, "parentKey");
    final BigDecimal min = number(row, "min");
    final BigDecimal max = number(row, "max");
    final boolean valid =
        key.matches(KEY)
            && !name.isEmpty()
            && name.length() <= MAX_NAME
            && nameEn.length() <= MAX_NAME
            && (field == ProfileField.ECONOMIC_ACTIVITY) == parent.matches(KEY)
            && hasItsNumbers(field, min, max);
    return valid
        ? new ProfileOption(
            field,
            key,
            name,
            StringUtils.trimToNull(nameEn),
            StringUtils.trimToNull(parent),
            min,
            max,
            true)
        : null;
  }

  private static boolean hasItsNumbers(
      final ProfileField field, final BigDecimal min, final BigDecimal max) {
    if (field.isRange()) {
      return min != null && (max == null || max.compareTo(min) >= 0);
    }
    if (field == ProfileField.INCOME_PERIOD) {
      return min != null
          && max == null
          && min.signum() > 0
          && min.compareTo(BigDecimal.valueOf(DAYS)) <= 0;
    }
    return min == null && max == null;
  }

  private static String name(final JsonObject row, final String key) {
    return ProfileRequestParser.string(row, key).replaceAll("\\p{Cntrl}+", " ").trim();
  }

  private static BigDecimal number(final JsonObject row, final String key) {
    final String raw = ProfileRequestParser.string(row, key);
    return raw.matches(NUMBER) ? new BigDecimal(raw) : null;
  }

  private static PlatformApiDataValidationException invalid(
      final String code, final String message) {
    return new PlatformApiDataValidationException(
        List.of(ProfileRequestParser.error("catalog." + code, message, "options")));
  }
}
