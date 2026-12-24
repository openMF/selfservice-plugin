/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.transactionprofile.domain;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.math.BigDecimal;
import java.util.Collections;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Stream;

/**
 * The operations a client expects to do with the account, as declared. Values are canonical text
 * ({@code 15000}, {@code true}, {@code SALARY}), so two profiles that say the same are equal.
 */
public final class TransactionProfile {

  private static final Gson GSON = new Gson();

  private final Map<ProfileField, String> values;

  private TransactionProfile(final Map<ProfileField, String> values) {
    this.values = Collections.unmodifiableMap(values);
  }

  /**
   * @throws IllegalArgumentException when a field is missing or is not a value of its kind; limits
   *     and catalogues are the validator's
   */
  public static TransactionProfile of(final Map<ProfileField, String> raw) {
    final Map<ProfileField, String> values = new EnumMap<>(ProfileField.class);
    for (final ProfileField field : ProfileField.values()) {
      values.put(field, canonical(field, raw.get(field)));
    }
    return new TransactionProfile(values);
  }

  public static TransactionProfile fromJson(final String json) {
    final JsonObject object = JsonParser.parseString(json).getAsJsonObject();
    final Map<ProfileField, String> raw = new EnumMap<>(ProfileField.class);
    for (final ProfileField field : ProfileField.values()) {
      final JsonElement value = object.get(field.key());
      raw.put(field, value == null || value.isJsonNull() ? null : value.getAsString());
    }
    return of(raw);
  }

  /** The canonical text of one value. */
  public static String canonical(final ProfileField field, final String raw) {
    final String value = raw == null ? "" : raw.trim();
    final boolean valid =
        switch (field.kind()) {
          case CHOICE -> value.matches("[A-Z][A-Z_]{1,39}");
          case AMOUNT -> value.matches("\\d{1,12}(\\.\\d{1,2}0*)?");
          case COUNT -> value.matches("\\d{1,6}");
          case FLAG -> value.equals("true") || value.equals("false");
        };
    if (!valid) {
      throw new IllegalArgumentException(field.key());
    }
    return switch (field.kind()) {
      case AMOUNT, COUNT -> {
        final BigDecimal number = new BigDecimal(value);
        yield number.signum() == 0 ? "0" : number.stripTrailingZeros().toPlainString();
      }
      case CHOICE, FLAG -> value;
    };
  }

  public String get(final ProfileField field) {
    return values.get(field);
  }

  public BigDecimal number(final ProfileField field) {
    return new BigDecimal(values.get(field));
  }

  public boolean flag(final ProfileField field) {
    return Boolean.parseBoolean(values.get(field));
  }

  /** What is different from {@code previous}; everything when there was no profile. */
  public List<ProfileField> changedFrom(final TransactionProfile previous) {
    return Stream.of(ProfileField.values())
        .filter(field -> previous == null || !previous.get(field).equals(get(field)))
        .toList();
  }

  /** Typed values by API name: numbers as numbers and flags as booleans. */
  public Map<String, Object> toMap() {
    final Map<String, Object> out = new LinkedHashMap<>();
    values.forEach((field, value) -> out.put(field.key(), typed(field, value)));
    return out;
  }

  public Object typed(final ProfileField field) {
    return typed(field, values.get(field));
  }

  private static Object typed(final ProfileField field, final String value) {
    return switch (field.kind()) {
      case AMOUNT, COUNT -> new BigDecimal(value);
      case FLAG -> Boolean.valueOf(value);
      case CHOICE -> value;
    };
  }

  public String toJson() {
    return GSON.toJson(toMap());
  }

  @Override
  public boolean equals(final Object other) {
    return other instanceof TransactionProfile profile && values.equals(profile.values);
  }

  @Override
  public int hashCode() {
    return Objects.hash(values);
  }

  /** Never prints what the person declared. */
  @Override
  public String toString() {
    return "TransactionProfile";
  }
}
