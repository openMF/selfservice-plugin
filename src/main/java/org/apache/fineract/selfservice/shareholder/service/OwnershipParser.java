/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.shareholder.service;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import org.apache.fineract.infrastructure.core.data.ApiParameterError;
import org.apache.fineract.infrastructure.core.exception.PlatformApiDataValidationException;
import org.apache.fineract.selfservice.shareholder.domain.DeclaredShareholder;
import org.apache.fineract.selfservice.shareholder.domain.OwnershipDeclaration;

/**
 * Reads the owners of a company from the body of its enrolment: {@code shareholders}, or {@code
 * noMajorShareholders: true}.
 */
public final class OwnershipParser {

  public static final String SHAREHOLDERS = "shareholders";
  public static final String NONE = "noMajorShareholders";

  /** Share from which a person is a beneficial owner of the company. */
  public static final BigDecimal MIN_PERCENTAGE = BigDecimal.valueOf(25);

  private static final BigDecimal TOTAL = BigDecimal.valueOf(100);
  private static final int MAX_SHAREHOLDERS = 4;
  private static final Set<String> FIELDS = Set.of("fullName", "percentage", "phone", "email");
  private static final String NAME = "[\\p{L}][\\p{L}\\p{M}.'\\- ]{3,149}";
  private static final String EMAIL = "[^\\s@<>,;:\"]{1,64}@[^\\s@<>,;:\"]+\\.[^\\s@<>,;:\".]{2,}";

  private OwnershipParser() {}

  /** Whether the client application sent anything about the owners. */
  public static boolean isSent(final JsonObject body) {
    return body.has(SHAREHOLDERS) || body.has(NONE);
  }

  /**
   * @param company whether the enrolment is of a company; a person has no shareholders
   * @return empty when the client application did not ask it
   * @throws PlatformApiDataValidationException when something is missing or wrong
   */
  public static Optional<OwnershipDeclaration> parse(final JsonObject body, final boolean company) {
    final JsonElement rows = body.get(SHAREHOLDERS);
    final boolean none =
        body.has(NONE) && body.get(NONE).isJsonPrimitive() && body.get(NONE).getAsBoolean();
    final boolean listed = rows != null && !rows.isJsonNull();
    if (!listed && !none) {
      return Optional.empty();
    }
    if (!company) {
      throw invalid("not.a.company", "Only a company has shareholders.", SHAREHOLDERS);
    }
    if (listed && !rows.isJsonArray()) {
      throw invalid("invalid", "Send a list.", SHAREHOLDERS);
    }
    final int count = listed ? rows.getAsJsonArray().size() : 0;
    if (none == count > 0) {
      throw invalid(
          "contradiction", "Send the shareholders, or noMajorShareholders, not both.", NONE);
    }
    if (count > MAX_SHAREHOLDERS) {
      throw invalid("too.many", "At most four people can have 25 % or more.", SHAREHOLDERS);
    }
    final List<ApiParameterError> errors = new ArrayList<>();
    final List<DeclaredShareholder> shareholders = new ArrayList<>();
    for (int i = 0; i < count; i++) {
      final JsonElement row = rows.getAsJsonArray().get(i);
      if (row.isJsonObject()) {
        read(row.getAsJsonObject(), i, errors).ifPresent(shareholders::add);
      } else {
        errors.add(error("invalid", "Send an object.", path(i, "")));
      }
    }
    if (errors.isEmpty()) {
      checkTogether(shareholders, errors);
    }
    if (!errors.isEmpty()) {
      throw new PlatformApiDataValidationException(errors);
    }
    return Optional.of(new OwnershipDeclaration(none, List.copyOf(shareholders)));
  }

  private static Optional<DeclaredShareholder> read(
      final JsonObject row, final int index, final List<ApiParameterError> errors) {
    final int before = errors.size();
    for (final String name : row.keySet()) {
      if (!FIELDS.contains(name)) {
        errors.add(error("unsupported", "Unsupported parameter.", path(index, name)));
      }
    }
    final String name = text(row, "fullName").replaceAll("\\s+", " ").toUpperCase(Locale.ROOT);
    // First and last name at least: one word is not a full name.
    if (!name.matches(NAME) || !name.contains(" ")) {
      errors.add(error("fullName.invalid", "Write the full name.", path(index, "fullName")));
    }
    final String share = text(row, "percentage");
    BigDecimal percentage = BigDecimal.ZERO;
    if (share.matches("\\d{1,3}(\\.\\d{1,2}0*)?")) {
      percentage = new BigDecimal(share);
    }
    if (percentage.compareTo(MIN_PERCENTAGE) < 0 || percentage.compareTo(TOTAL) > 0) {
      errors.add(error("percentage.invalid", "It goes from 25 to 100.", path(index, "percentage")));
    }
    final String phone = text(row, "phone").replaceAll("[\\s()-]", "");
    if (!phone.matches("\\d{10}")) {
      errors.add(error("phone.invalid", "Write 10 digits.", path(index, "phone")));
    }
    final String email = text(row, "email").toLowerCase(Locale.ROOT);
    if (email.length() > 150 || !email.matches(EMAIL)) {
      errors.add(error("email.invalid", "Write a valid e-mail.", path(index, "email")));
    }
    return errors.size() == before
        ? Optional.of(new DeclaredShareholder(name, percentage, phone, email))
        : Optional.empty();
  }

  private static void checkTogether(
      final List<DeclaredShareholder> shareholders, final List<ApiParameterError> errors) {
    final BigDecimal sum =
        shareholders.stream()
            .map(DeclaredShareholder::percentage)
            .reduce(BigDecimal.ZERO, BigDecimal::add);
    if (sum.compareTo(TOTAL) > 0) {
      errors.add(error("percentage.total", "Together they exceed 100 %.", SHAREHOLDERS));
    }
    // Each one verifies their own identity from their own mailbox.
    final Set<String> emails = new HashSet<>();
    for (int i = 0; i < shareholders.size(); i++) {
      if (!emails.add(shareholders.get(i).email())) {
        errors.add(error("email.repeated", "Each one needs their own e-mail.", path(i, "email")));
      }
    }
  }

  private static String text(final JsonObject row, final String name) {
    final JsonElement value = row.get(name);
    return value == null || !value.isJsonPrimitive() ? "" : value.getAsString().trim();
  }

  private static String path(final int index, final String field) {
    return SHAREHOLDERS + "[" + index + "]" + (field.isEmpty() ? "" : "." + field);
  }

  private static ApiParameterError error(
      final String code, final String message, final String parameter) {
    return ApiParameterError.parameterError(
        "validation.msg.selfservice.shareholder." + code, message, parameter);
  }

  private static PlatformApiDataValidationException invalid(
      final String code, final String message, final String parameter) {
    return new PlatformApiDataValidationException(List.of(error(code, message, parameter)));
  }
}
