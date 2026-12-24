/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.transactionprofile.domain;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeSet;
import java.util.stream.Stream;

/**
 * The operations a client expects to do with the account, as declared. Values are canonical text
 * ({@code 15000}, {@code true}, {@code CASH,TRANSFER}), so two profiles that say the same are
 * equal. A value is {@code null} when the tenant did not ask it.
 */
public final class TransactionProfile {

  private static final Gson GSON = new GsonBuilder().serializeNulls().create();
  private static final String OPTION = "[A-Z0-9][A-Z0-9_]{0,39}";

  private final Map<ProfileField, String> values;

  private TransactionProfile(final Map<ProfileField, String> values) {
    this.values = Collections.unmodifiableMap(values);
  }

  /**
   * @throws IllegalArgumentException when a value is not of its kind; what is required, its limits
   *     and its catalogue are the validator's
   */
  public static TransactionProfile of(final Map<ProfileField, String> raw) {
    final Map<ProfileField, String> values = new EnumMap<>(ProfileField.class);
    for (final ProfileField field : ProfileField.values()) {
      final String value = raw.get(field);
      values.put(field, value == null ? null : canonical(field, value));
    }
    return new TransactionProfile(values);
  }

  /** Reads a stored profile, also one of the first version of the form. */
  public static TransactionProfile fromJson(final String json) {
    final JsonObject stored = JsonParser.parseString(json).getAsJsonObject();
    final JsonObject object =
        FirstProfileVersion.is(stored) ? FirstProfileVersion.upgrade(stored) : stored;
    final Map<ProfileField, String> raw = new EnumMap<>(ProfileField.class);
    for (final ProfileField field : ProfileField.values()) {
      raw.put(field, text(object.get(field.key())));
    }
    return of(raw);
  }

  /** The text of a JSON value, a list with commas; {@code null} when there is none. */
  public static String text(final JsonElement element) {
    if (element == null || element.isJsonNull()) {
      return null;
    }
    if (element.isJsonArray()) {
      final List<String> items = new ArrayList<>();
      for (final JsonElement item : element.getAsJsonArray()) {
        items.add(item.isJsonPrimitive() ? item.getAsString() : "?");
      }
      return String.join(",", items);
    }
    return element.isJsonPrimitive() ? element.getAsString() : "?";
  }

  /** The canonical text of one value. */
  public static String canonical(final ProfileField field, final String raw) {
    final String value = raw == null ? "" : raw.trim();
    final boolean valid =
        switch (field.kind()) {
          case CHOICE -> value.matches(OPTION);
          case CHOICES -> value.matches(OPTION + "(," + OPTION + ")*");
          case AMOUNT -> value.matches("\\d{1,12}(\\.\\d{1,2}0*)?");
          case FLAG -> value.equals("true") || value.equals("false");
        };
    if (!valid) {
      throw new IllegalArgumentException(field.key());
    }
    return switch (field.kind()) {
      case AMOUNT -> {
        final BigDecimal number = new BigDecimal(value);
        yield number.signum() == 0 ? "0" : number.stripTrailingZeros().toPlainString();
      }
      case CHOICES -> String.join(",", new TreeSet<>(List.of(value.split(","))));
      case CHOICE, FLAG -> value;
    };
  }

  public String get(final ProfileField field) {
    return values.get(field);
  }

  /** The chosen keys: none, one, or several. */
  public List<String> keys(final ProfileField field) {
    return keysOf(values.get(field));
  }

  public Optional<BigDecimal> number(final ProfileField field) {
    return Optional.ofNullable(values.get(field)).map(BigDecimal::new);
  }

  /** What is different from {@code previous}; everything declared when there was no profile. */
  public List<ProfileField> changedFrom(final TransactionProfile previous) {
    return Stream.of(ProfileField.values())
        .filter(field -> !Objects.equals(previous == null ? null : previous.get(field), get(field)))
        .toList();
  }

  /** Typed values by API name: numbers, booleans and lists. */
  public Map<String, Object> toMap() {
    final Map<String, Object> out = new LinkedHashMap<>();
    values.keySet().forEach(field -> out.put(field.key(), typed(field)));
    return out;
  }

  public Object typed(final ProfileField field) {
    final String value = values.get(field);
    if (value == null) {
      return null;
    }
    return switch (field.kind()) {
      case AMOUNT -> new BigDecimal(value);
      case FLAG -> Boolean.valueOf(value);
      case CHOICES -> keysOf(value);
      case CHOICE -> value;
    };
  }

  /**
   * The values as the authorization of the person sees them: the same text the JSON sent by the
   * client has, with the lists in alphabetical order.
   */
  public Map<String, String> toPayload() {
    final Map<String, String> out = new LinkedHashMap<>();
    values.forEach(
        (field, value) -> {
          if (value != null) {
            out.put(
                field.key(),
                field.kind() == ProfileField.Kind.CHOICES ? GSON.toJson(keysOf(value)) : value);
          }
        });
    return out;
  }

  public String toJson() {
    return GSON.toJson(toMap());
  }

  private static List<String> keysOf(final String value) {
    return value == null ? List.of() : List.of(value.split(","));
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
