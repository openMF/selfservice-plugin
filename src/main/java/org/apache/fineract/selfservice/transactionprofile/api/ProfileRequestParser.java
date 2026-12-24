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
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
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
import org.apache.fineract.selfservice.transactionprofile.domain.ProfileOption;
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
      final ProfileCatalog catalog,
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
      final String raw = TransactionProfile.text(json.get(field.key()));
      if (raw == null && !catalog.asks(field)) {
        continue;
      }
      try {
        final String value = TransactionProfile.canonical(field, raw);
        if (isAllowed(field, value, settings, catalog)) {
          values.put(field, value);
          continue;
        }
      } catch (IllegalArgumentException e) {
        // reported below
      }
      errors.add(error(field.key() + ".invalid", "Missing or invalid value.", field.key()));
    }
    checkSector(values, catalog, errors);
    if (!errors.isEmpty()) {
      throw new PlatformApiDataValidationException(errors);
    }
    return new ProfileRequest(requestId, channel, declaration, TransactionProfile.of(values));
  }

  private static boolean isAllowed(
      final ProfileField field,
      final String value,
      final ProfileSettings settings,
      final ProfileCatalog catalog) {
    return switch (field.kind()) {
      case CHOICE -> catalog.canChoose(field, value);
      case CHOICES ->
          Arrays.stream(value.split(",")).allMatch(key -> catalog.canChoose(field, key));
      case AMOUNT -> new BigDecimal(value).compareTo(settings.maxAmount()) <= 0;
      case FLAG -> true;
    };
  }

  /** The sector has to be the one of the activity. */
  private static void checkSector(
      final Map<ProfileField, String> values,
      final ProfileCatalog catalog,
      final List<ApiParameterError> errors) {
    final String activity = values.get(ProfileField.ECONOMIC_ACTIVITY);
    final String sector = values.get(ProfileField.ACTIVITY_SECTOR);
    if (activity != null
        && sector != null
        && !catalog
            .find(ProfileField.ECONOMIC_ACTIVITY, activity)
            .map(ProfileOption::parentKey)
            .filter(sector::equals)
            .isPresent()) {
      errors.add(
          error(
              "activitySector.mismatch",
              "The sector is not the one of the economic activity.",
              ProfileField.ACTIVITY_SECTOR.key()));
    }
  }

  static JsonObject object(final String body) {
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
