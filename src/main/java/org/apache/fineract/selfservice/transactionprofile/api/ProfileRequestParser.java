/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.transactionprofile.api;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import org.apache.commons.lang3.StringUtils;
import org.apache.fineract.infrastructure.core.data.ApiParameterError;
import org.apache.fineract.infrastructure.core.exception.PlatformApiDataValidationException;
import org.apache.fineract.selfservice.transactionprofile.domain.ProfileCatalog;
import org.apache.fineract.selfservice.transactionprofile.domain.ProfileField;
import org.apache.fineract.selfservice.transactionprofile.domain.TransactionProfile;
import org.apache.fineract.selfservice.transactionprofile.service.ProfileSettings;

/** Reads and validates the body of the two endpoints that receive a profile. */
final class ProfileRequestParser {

  private static final Pattern REQUEST_ID = Pattern.compile("[0-9A-Za-z-]{8,36}");
  private static final Pattern CHANNEL = Pattern.compile("[A-Z][A-Z_]{1,19}");
  private static final Set<String> COMMON =
      Set.of("requestId", "channel", "locale", "declarationAccepted", "declarationVersion");

  /** A valid request. */
  record ProfileRequest(
      String requestId, String channel, String declarationVersion, TransactionProfile profile) {}

  private ProfileRequestParser() {}

  /**
   * @param declaration version of the declaration the person has to accept, {@code null} when none
   *     is needed (staff)
   */
  static ProfileRequest parse(
      final String body,
      final ProfileSettings settings,
      final String defaultChannel,
      final String declaration) {
    final JsonObject json = object(body);
    final List<ApiParameterError> errors = new ArrayList<>();
    for (final String name : json.keySet()) {
      if (!COMMON.contains(name) && ProfileField.of(name).isEmpty()) {
        errors.add(error("unsupported", "Unsupported parameter '" + name + "'.", name));
      }
    }
    final String requestId = string(json, "requestId");
    if (!REQUEST_ID.matcher(requestId).matches()) {
      errors.add(error("requestId.invalid", "Send a unique requestId (a UUID).", "requestId"));
    }
    final String channel = StringUtils.defaultIfBlank(string(json, "channel"), defaultChannel);
    if (!CHANNEL.matcher(channel).matches()) {
      errors.add(error("channel.invalid", "Invalid channel.", "channel"));
    }
    if (declaration != null
        && !("true".equals(string(json, "declarationAccepted"))
            && declaration.equals(string(json, "declarationVersion")))) {
      errors.add(
          error(
              "declaration.required",
              "The current declaration has to be accepted.",
              "declarationAccepted"));
    }
    final Map<ProfileField, String> values = new EnumMap<>(ProfileField.class);
    for (final ProfileField field : ProfileField.values()) {
      try {
        final String value = TransactionProfile.canonical(field, string(json, field.key()));
        if (isAllowed(field, value, settings)) {
          values.put(field, value);
          continue;
        }
      } catch (IllegalArgumentException e) {
        // reported below
      }
      errors.add(error(field.key() + ".invalid", "Missing or invalid value.", field.key()));
    }
    checkPair(
        values, ProfileField.MONTHLY_DEPOSIT_COUNT, ProfileField.MONTHLY_DEPOSIT_AMOUNT, errors);
    checkPair(
        values,
        ProfileField.MONTHLY_WITHDRAWAL_COUNT,
        ProfileField.MONTHLY_WITHDRAWAL_AMOUNT,
        errors);
    if (!errors.isEmpty()) {
      throw new PlatformApiDataValidationException(errors);
    }
    return new ProfileRequest(requestId, channel, declaration, TransactionProfile.of(values));
  }

  private static boolean isAllowed(
      final ProfileField field, final String value, final ProfileSettings settings) {
    return switch (field) {
      case ECONOMIC_ACTIVITY -> ProfileCatalog.contains(ProfileCatalog.ECONOMIC_ACTIVITIES, value);
      case SOURCE_OF_FUNDS -> ProfileCatalog.contains(ProfileCatalog.SOURCES_OF_FUNDS, value);
      case ACCOUNT_PURPOSE -> ProfileCatalog.contains(ProfileCatalog.ACCOUNT_PURPOSES, value);
      case MONTHLY_DEPOSIT_COUNT, MONTHLY_WITHDRAWAL_COUNT ->
          Integer.parseInt(value) <= settings.maxCount();
      case MONTHLY_INCOME, MONTHLY_DEPOSIT_AMOUNT, MONTHLY_WITHDRAWAL_AMOUNT ->
          new java.math.BigDecimal(value).compareTo(settings.maxAmount()) <= 0;
      case CASH_OPERATIONS, INTERNATIONAL_TRANSFERS -> true;
    };
  }

  /** Operations without an amount, or an amount without operations, is a mistake. */
  private static void checkPair(
      final Map<ProfileField, String> values,
      final ProfileField count,
      final ProfileField amount,
      final List<ApiParameterError> errors) {
    if (values.containsKey(count)
        && values.containsKey(amount)
        && values.get(count).equals("0") != values.get(amount).equals("0")) {
      errors.add(
          error(
              amount.key() + ".inconsistent",
              "The number of operations and their amount must both be zero or none.",
              amount.key()));
    }
  }

  private static JsonObject object(final String body) {
    try {
      final JsonElement el = StringUtils.isBlank(body) ? null : JsonParser.parseString(body);
      if (el != null && el.isJsonObject()) {
        return el.getAsJsonObject();
      }
    } catch (JsonParseException ignored) {
      // reported below
    }
    throw new PlatformApiDataValidationException(
        List.of(error("body.invalid", "The body must be a JSON object.", "body")));
  }

  static String string(final JsonObject json, final String name) {
    final JsonElement el = json.get(name);
    return el == null || !el.isJsonPrimitive() ? "" : el.getAsString().trim();
  }

  static ApiParameterError error(final String code, final String message, final String parameter) {
    return ApiParameterError.parameterError(
        "validation.msg.selfservice.transactionprofile." + code, message, parameter);
  }
}
