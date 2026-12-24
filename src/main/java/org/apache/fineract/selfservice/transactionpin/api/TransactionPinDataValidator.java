/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.transactionpin.api;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.reflect.TypeToken;
import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.apache.commons.lang3.StringUtils;
import org.apache.fineract.infrastructure.core.data.ApiParameterError;
import org.apache.fineract.infrastructure.core.data.DataValidatorBuilder;
import org.apache.fineract.infrastructure.core.exception.InvalidJsonException;
import org.apache.fineract.infrastructure.core.exception.PlatformApiDataValidationException;
import org.apache.fineract.infrastructure.core.serialization.FromJsonHelper;
import org.apache.fineract.selfservice.stepup.domain.StepUpAction;
import org.apache.fineract.selfservice.stepup.service.StepUpPayloadHasher;
import org.springframework.stereotype.Component;

/**
 * Validates the bodies of the PIN endpoints. A PIN is NEVER passed to {@code
 * DataValidatorBuilder.value(...)}: Fineract echoes rejected values in its error body ({@code
 * value} of {@code ApiParameterError}), which would put the PIN into a response and, through access
 * logs, into logs. Only presence and a length cap are checked here; format and strength are checked
 * by the service without echoing anything.
 */
@Component
@RequiredArgsConstructor
public class TransactionPinDataValidator {

  public static final String RESOURCE = "transaction.pin";
  public static final String PIN = "pin";
  public static final String CONFIRM_PIN = "confirmPin";
  public static final String CURRENT_PIN = "currentPin";
  public static final String NEW_PIN = "newPin";
  public static final String PASSWORD = "password";
  static final int MAX_PASSWORD_LENGTH = 256;

  static final Set<String> ENROLL_PARAMETERS = Set.of(PIN, CONFIRM_PIN, PASSWORD);
  static final Set<String> CHANGE_PARAMETERS = Set.of(CURRENT_PIN, NEW_PIN, CONFIRM_PIN, PASSWORD);
  static final Set<String> RESET_PARAMETERS = Set.of(NEW_PIN, CONFIRM_PIN);
  static final Set<String> VERIFY_PARAMETERS = Set.of(PIN);
  static final Set<String> CHALLENGE_PARAMETERS = Set.of("operationType", "payload", "details");

  /** Display-only keys a client may send; anything else is refused. */
  static final Set<String> DETAILS_KEYS =
      Set.of("amount", "currency", "fee", "destinationLabel", "reference");

  static final int MAX_DETAIL_LENGTH = 100;
  static final String AUTHORIZATION_RESOURCE = "transaction.authorization";

  private static final Type MAP_TYPE = new TypeToken<Map<String, Object>>() {}.getType();
  private static final int MAX_INPUT_LENGTH = 16;

  private final FromJsonHelper fromApiJsonHelper;

  /**
   * A new PIN and its confirmation, plus the account password when the request carries one
   * (enrolment only; recovery has none).
   */
  public record NewPinRequest(String pin, String confirmation, String password) {
    public NewPinRequest(final String pin, final String confirmation) {
      this(pin, confirmation, null);
    }

    @Override
    public String toString() {
      return "NewPinRequest[redacted]";
    }
  }

  /** The current PIN plus a new PIN and its confirmation. */
  public record ChangePinRequest(
      String currentPin, String newPin, String confirmation, String password) {
    @Override
    public String toString() {
      return "ChangePinRequest[redacted]";
    }
  }

  /** The operation to authorize and the parameters it will be executed with. */
  public record ChallengeRequest(
      StepUpAction operation, Map<String, String> payloadValues, Map<String, String> details) {}

  /** Body of {@code POST /transaction-authorizations/challenges}. */
  public ChallengeRequest validateChallenge(final String json) {
    final JsonElement element = parse(json, CHALLENGE_PARAMETERS);
    final List<ApiParameterError> errors = new ArrayList<>();
    final DataValidatorBuilder validator =
        new DataValidatorBuilder(errors).resource(AUTHORIZATION_RESOURCE);
    final String raw = fromApiJsonHelper.extractStringNamed("operationType", element);
    StepUpAction operation = null;
    if (StringUtils.isBlank(raw)) {
      validator
          .reset()
          .parameter("operationType")
          .failWithCode("cannot.be.blank", "The parameter 'operationType' is mandatory.");
    } else {
      try {
        operation = StepUpAction.valueOf(raw.trim().toUpperCase(java.util.Locale.ROOT));
      } catch (IllegalArgumentException e) {
        validator
            .reset()
            .parameter("operationType")
            .failWithCode("unsupported", "The operation type is not supported.");
      }
      if (operation != null && operation.managesTransactionPin()) {
        validator
            .reset()
            .parameter("operationType")
            .failWithCode("unsupported", "The PIN cannot authorize its own management.");
        operation = null;
      }
    }
    throwIfErrors(errors);

    final JsonElement payloadElement = element.getAsJsonObject().get("payload");
    JsonObject payload = null;
    if (payloadElement != null && !payloadElement.isJsonNull()) {
      if (!payloadElement.isJsonObject()) {
        validator
            .reset()
            .parameter("payload")
            .failWithCode("must.be.an.object", "The payload must be a JSON object.");
        throwIfErrors(errors);
      }
      payload = payloadElement.getAsJsonObject();
    }
    final Map<String, String> values = StepUpPayloadHasher.valuesFromJson(operation, payload);
    for (final String missing : StepUpPayloadHasher.missingRequiredFields(operation, values)) {
      validator
          .reset()
          .parameter("payload." + missing)
          .failWithCode("required", "The payload field '" + missing + "' is required.");
    }
    final Map<String, String> details =
        validateDetails(element.getAsJsonObject().get("details"), validator);
    throwIfErrors(errors);
    return new ChallengeRequest(operation, values, details);
  }

  /**
   * The optional {@code details} object: strings only, known keys only, bounded length. It is shown
   * back to the client and never takes part in the authorization binding.
   */
  private static Map<String, String> validateDetails(
      final JsonElement element, final DataValidatorBuilder validator) {
    if (element == null || element.isJsonNull()) {
      return Map.of();
    }
    if (!element.isJsonObject()) {
      validator
          .reset()
          .parameter("details")
          .failWithCode("must.be.an.object", "The details must be a JSON object.");
      return Map.of();
    }
    final Map<String, String> details = new java.util.TreeMap<>();
    for (final Map.Entry<String, JsonElement> entry : element.getAsJsonObject().entrySet()) {
      final String key = entry.getKey();
      final JsonElement value = entry.getValue();
      if (!DETAILS_KEYS.contains(key)) {
        validator
            .reset()
            .parameter("details." + key)
            .failWithCode("unsupported", "The details field '" + key + "' is not supported.");
      } else if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString()) {
        validator
            .reset()
            .parameter("details." + key)
            .failWithCode("must.be.a.string", "The details field '" + key + "' must be a string.");
      } else if (value.getAsString().length() > MAX_DETAIL_LENGTH) {
        validator
            .reset()
            .parameter("details." + key)
            .failWithCode(
                "too.long",
                "The details field '" + key + "' is at most " + MAX_DETAIL_LENGTH + " characters.");
      } else if (!value.getAsString().isBlank()) {
        details.put(key, value.getAsString().strip());
      }
    }
    return details;
  }

  /** Body of {@code POST /transaction-authorizations/challenges/{id}/verify}: the PIN. */
  public String validateVerifyPin(final String json) {
    final JsonElement element = parse(json, VERIFY_PARAMETERS);
    final List<ApiParameterError> errors = new ArrayList<>();
    final String pin = required(element, PIN, errors);
    throwIfErrors(errors);
    return pin;
  }

  public NewPinRequest validateEnroll(final String json) {
    final JsonElement element = parse(json, ENROLL_PARAMETERS);
    final List<ApiParameterError> errors = new ArrayList<>();
    final String pin = required(element, PIN, errors);
    final String confirmation = required(element, CONFIRM_PIN, errors);
    final String password = optionalPassword(element, errors);
    throwIfErrors(errors);
    return new NewPinRequest(pin, confirmation, password);
  }

  public ChangePinRequest validateChange(final String json) {
    final JsonElement element = parse(json, CHANGE_PARAMETERS);
    final List<ApiParameterError> errors = new ArrayList<>();
    final String current = required(element, CURRENT_PIN, errors);
    final String pin = required(element, NEW_PIN, errors);
    final String confirmation = required(element, CONFIRM_PIN, errors);
    final String password = optionalPassword(element, errors);
    throwIfErrors(errors);
    return new ChangePinRequest(current, pin, confirmation, password);
  }

  public NewPinRequest validateReset(final String json) {
    final JsonElement element = parse(json, RESET_PARAMETERS);
    final List<ApiParameterError> errors = new ArrayList<>();
    final String pin = required(element, NEW_PIN, errors);
    final String confirmation = required(element, CONFIRM_PIN, errors);
    throwIfErrors(errors);
    return new NewPinRequest(pin, confirmation);
  }

  private JsonElement parse(final String json, final Set<String> supported) {
    if (StringUtils.isBlank(json)) {
      throw new InvalidJsonException();
    }
    fromApiJsonHelper.checkForUnsupportedParameters(MAP_TYPE, json, supported);
    return fromApiJsonHelper.parse(json);
  }

  private String required(
      final JsonElement element, final String name, final List<ApiParameterError> errors) {
    final String value = fromApiJsonHelper.extractStringNamed(name, element);
    final DataValidatorBuilder validator = new DataValidatorBuilder(errors).resource(RESOURCE);
    if (StringUtils.isBlank(value)) {
      validator
          .reset()
          .parameter(name)
          .failWithCode("cannot.be.blank", "The parameter '" + name + "' is mandatory.");
      return null;
    }
    if (value.length() > MAX_INPUT_LENGTH) {
      validator
          .reset()
          .parameter(name)
          .failWithCode("exceeds.max.length", "The parameter '" + name + "' is too long.");
      return null;
    }
    return value.trim();
  }

  /**
   * The account password, passed on untouched (never trimmed: spaces can be part of it). Whether it
   * is required depends on the tenant setting, which the service decides.
   */
  private String optionalPassword(final JsonElement element, final List<ApiParameterError> errors) {
    final String value = fromApiJsonHelper.extractStringNamed(PASSWORD, element);
    if (value != null && value.length() > MAX_PASSWORD_LENGTH) {
      new DataValidatorBuilder(errors)
          .resource(RESOURCE)
          .reset()
          .parameter(PASSWORD)
          .failWithCode("exceeds.max.length", "The parameter 'password' is too long.");
      return null;
    }
    return value;
  }

  private static void throwIfErrors(final List<ApiParameterError> errors) {
    if (!errors.isEmpty()) {
      throw new PlatformApiDataValidationException(errors);
    }
  }
}
