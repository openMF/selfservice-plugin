/**
 * Licensed to the Apache Software Foundation (ASF) under one or more contributor license
 * agreements. See the NOTICE file distributed with this work for additional information regarding
 * copyright ownership. The ASF licenses this file to you under the Apache License, Version 2.0 (the
 * "License"); you may not use this file except in compliance with the License. You may obtain a
 * copy of the License at
 *
 * <p>http://www.apache.org/licenses/LICENSE-2.0
 *
 * <p>Unless required by applicable law or agreed to in writing, software distributed under the
 * License is distributed on an "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either
 * express or implied. See the License for the specific language governing permissions and
 * limitations under the License.
 */
package org.apache.fineract.selfservice.registration.existingclient;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import jakarta.servlet.http.HttpServletRequest;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.fineract.infrastructure.businessdate.domain.BusinessDateType;
import org.apache.fineract.infrastructure.core.domain.FineractPlatformTenant;
import org.apache.fineract.infrastructure.core.service.ThreadLocalContextUtil;
import org.apache.fineract.infrastructure.core.util.TransactionDateUtil;
import org.apache.fineract.infrastructure.security.domain.BasicPasswordEncodablePlatformUser;
import org.apache.fineract.infrastructure.security.service.PlatformPasswordEncoder;
import org.apache.fineract.portfolio.client.domain.Client;
import org.apache.fineract.portfolio.client.domain.ClientRepositoryWrapper;
import org.apache.fineract.selfservice.notification.SelfServiceNotificationEvent;
import org.apache.fineract.selfservice.notification.util.BusinessDatesContext;
import org.apache.fineract.selfservice.registration.domain.SelfServiceRegistration;
import org.apache.fineract.selfservice.registration.domain.SelfServiceRegistrationRepository;
import org.apache.fineract.selfservice.registration.domain.SelfServiceRequestType;
import org.apache.fineract.selfservice.registration.service.SelfServiceAuthorizationTokenService;
import org.apache.fineract.selfservice.registration.service.SelfServiceRegistrationWritePlatformService;
import org.apache.fineract.selfservice.useradministration.domain.AppSelfServiceUser;
import org.apache.fineract.selfservice.useradministration.domain.AppSelfServiceUserClientMappingRepository;
import org.apache.fineract.selfservice.useradministration.service.AppSelfServiceUserReadPlatformService;
import org.apache.fineract.useradministration.domain.PasswordValidationPolicy;
import org.apache.fineract.useradministration.domain.PasswordValidationPolicyRepository;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Fast onboarding of a client that already has a full profile in Fineract ("Ya soy cliente").
 *
 * <ol>
 *   <li>{@code lookup}: CURP/RFC (external id) + client number. Answers a masked profile and an
 *       opaque {@code lookupId}; any mismatch answers the same 404.
 *   <li>{@code verify}: birth date (person) or constitution date (entity). On a match a code is
 *       sent to the email or the mobile number on file, never to a value typed by the caller.
 *   <li>{@code resend}: new code, with a cooldown and a maximum.
 *   <li>{@code confirm}: checks the code and opens the completion window (biometrics happen in the
 *       app meanwhile).
 *   <li>{@code complete}: sets username (the 10-digit mobile number) and password and creates the
 *       self-service user through {@link
 *       SelfServiceRegistrationWritePlatformService#createSelfServiceUser}.
 * </ol>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ExistingClientOnboardingService {

  public static final String CHANNEL_EMAIL = "email";
  public static final String CHANNEL_MOBILE = "mobile";

  static final String PROP = "fineract.selfservice.existing-client.";

  private static final Pattern EXTERNAL_ID = Pattern.compile("^[A-Z0-9&Ñ]{12,18}$");
  private static final Pattern ACCOUNT_NUMBER = Pattern.compile("^\\d{1,20}$");
  private static final Pattern LOOKUP_ID = Pattern.compile("^[a-f0-9]{32}$");
  private static final Pattern CODE = Pattern.compile("^[A-Za-z0-9]{4,12}$");
  private static final Pattern USERNAME = Pattern.compile("^\\d{10}$");
  private static final int ACCOUNT_NUMBER_PAD = 9;

  private static final Set<String> LOOKUP_PARAMS = Set.of("externalId", "accountNumber", "locale");
  private static final Set<String> VERIFY_PARAMS =
      Set.of("lookupId", "birthDate", "channel", "locale");
  private static final Set<String> RESEND_PARAMS = Set.of("lookupId", "channel", "locale");
  private static final Set<String> CONFIRM_PARAMS = Set.of("lookupId", "code", "locale");
  private static final Set<String> COMPLETE_PARAMS =
      Set.of("lookupId", "code", "username", "password", "locale");

  private final ExistingClientLookupRepository lookupRepository;
  private final ExistingClientRateLimiter rateLimiter;
  private final SelfServiceRegistrationRepository registrationRepository;
  private final ClientRepositoryWrapper clientRepository;
  private final AppSelfServiceUserClientMappingRepository clientMappingRepository;
  private final AppSelfServiceUserReadPlatformService appUserReadPlatformService;
  private final PasswordValidationPolicyRepository passwordValidationPolicyRepository;
  private final PlatformPasswordEncoder platformPasswordEncoder;
  private final SelfServiceAuthorizationTokenService tokenService;
  private final SelfServiceRegistrationWritePlatformService registrationWriteService;
  private final TransactionDateUtil transactionDateUtil;
  private final ApplicationEventPublisher applicationEventPublisher;
  private final Environment env;

  // ---------------------------------------------------------------------------------- lookup

  @Transactional
  public Map<String, Object> lookup(String json, HttpServletRequest httpRequest) {
    JsonObject body = parse(json, LOOKUP_PARAMS);
    String externalId = upper(string(body, "externalId"));
    String accountNumber = trim(string(body, "accountNumber"));
    if (externalId == null || !EXTERNAL_ID.matcher(externalId).matches()) {
      throw invalid("externalId");
    }
    if (accountNumber == null || !ACCOUNT_NUMBER.matcher(accountNumber).matches()) {
      throw invalid("accountNumber");
    }

    String ip = clientIp(httpRequest);
    throttle("ip:" + ip, intProp("lookups-per-ip", 10));
    throttle("xid:" + externalId, intProp("lookups-per-external-id", 5));

    ExistingClientRecord client =
        lookupRepository
            .findClient(externalId, accountNumberCandidates(accountNumber))
            .filter(ExistingClientRecord::isActive)
            .orElseThrow(ExistingClientOnboardingService::notFound);

    if (clientMappingRepository.existsByClientId(client.clientId())) {
      throw new ExistingClientOnboardingException(
          409,
          ExistingClientOnboardingException.ALREADY_LINKED,
          "This client already has mobile banking access.");
    }
    List<String> channels = channels(client);
    if (channels.isEmpty()) {
      throw new ExistingClientOnboardingException(
          409,
          ExistingClientOnboardingException.NO_CONTACT,
          "The client has no email or mobile number on file.");
    }

    LocalDateTime now = now();
    ExistingClientLookup lookup = new ExistingClientLookup();
    lookup.setToken(UUID.randomUUID().toString().replace("-", ""));
    lookup.setClientId(client.clientId());
    lookup.setCreatedAt(now);
    lookup.setExpiresAt(now.plusMinutes(intProp("lookup-ttl-minutes", 15)));
    lookup.setClientIp(ip);
    lookupRepository.insert(lookup);

    Map<String, Object> out = new LinkedHashMap<>();
    out.put("lookupId", lookup.getToken());
    out.put("legalForm", client.isEntity() ? "ENTITY" : "PERSON");
    out.put("maskedName", ExistingClientMasker.maskName(client.nameForDisplay()));
    out.put("maskedEmail", ExistingClientMasker.maskEmail(client.email()));
    out.put("maskedMobile", ExistingClientMasker.maskMobile(client.mobile()));
    out.put("channels", channels);
    out.put("expiresInSeconds", secondsUntil(now, lookup.getExpiresAt()));
    return out;
  }

  // ---------------------------------------------------------------------------------- verify

  @Transactional(noRollbackFor = ExistingClientOnboardingException.class)
  public Map<String, Object> verify(String json) {
    JsonObject body = parse(json, VERIFY_PARAMS);
    ExistingClientLookup lookup = activeLookup(string(body, "lookupId"));
    LocalDate typed = date(string(body, "birthDate"));
    String channel = channel(string(body, "channel"));
    ExistingClientRecord client = clientOf(lookup);

    LocalDate expected = client.referenceDate();
    if (expected == null) {
      throw new ExistingClientOnboardingException(
          409,
          ExistingClientOnboardingException.NO_REFERENCE_DATE,
          "The client profile has no birth or constitution date.");
    }
    if (!lookup.isBirthDateVerified()) {
      if (!expected.equals(typed)) {
        int max = intProp("max-birthdate-attempts", 3);
        lookup.setBirthDateFailures(lookup.getBirthDateFailures() + 1);
        int remaining = Math.max(0, max - lookup.getBirthDateFailures());
        if (remaining == 0) {
          lookup.setConsumed(true);
        }
        lookupRepository.update(lookup);
        throw new ExistingClientOnboardingException(
            403,
            ExistingClientOnboardingException.VERIFICATION_FAILED,
            "The data does not match.",
            Map.of("attemptsRemaining", remaining));
      }
      lookup.setBirthDateVerified(true);
    } else if (!expected.equals(typed)) {
      throw new ExistingClientOnboardingException(
          403, ExistingClientOnboardingException.VERIFICATION_FAILED, "The data does not match.");
    }
    return sendCode(lookup, client, channel);
  }

  @Transactional
  public Map<String, Object> resend(String json) {
    JsonObject body = parse(json, RESEND_PARAMS);
    ExistingClientLookup lookup = activeLookup(string(body, "lookupId"));
    if (!lookup.isBirthDateVerified()) {
      throw sessionExpired();
    }
    String requested = string(body, "channel");
    String channel = requested == null ? lookup.getChannel() : channel(requested);
    return sendCode(lookup, clientOf(lookup), channel);
  }

  // ---------------------------------------------------------------------------------- confirm

  @Transactional(noRollbackFor = ExistingClientOnboardingException.class)
  public Map<String, Object> confirm(String json) {
    JsonObject body = parse(json, CONFIRM_PARAMS);
    ExistingClientLookup lookup = activeLookup(string(body, "lookupId"));
    SelfServiceRegistration registration = checkCode(lookup, string(body, "code"));

    LocalDateTime now = now();
    LocalDateTime window = now.plusMinutes(intProp("completion-window-minutes", 30));
    // Biometric capture happens between confirm and complete: keep the code usable meanwhile.
    registration.setExpiresAt(window);
    registrationRepository.saveAndFlush(registration);
    lookup.setCodeVerified(true);
    lookup.setExpiresAt(window);
    lookupRepository.update(lookup);

    ExistingClientRecord client = clientOf(lookup);
    String username = ExistingClientMasker.usernameFromMobile(client.mobile());
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("verified", true);
    out.put("usernameRequired", username == null);
    out.put("maskedUsername", username == null ? null : ExistingClientMasker.maskMobile(username));
    out.put("expiresInSeconds", secondsUntil(now, window));
    return out;
  }

  // ---------------------------------------------------------------------------------- complete

  @Transactional(noRollbackFor = ExistingClientOnboardingException.class)
  public Map<String, Object> complete(String json, HttpServletRequest httpRequest) {
    JsonObject body = parse(json, COMPLETE_PARAMS);
    ExistingClientLookup lookup = activeLookup(string(body, "lookupId"));
    if (!lookup.isCodeVerified()) {
      throw sessionExpired();
    }
    String code = string(body, "code");
    SelfServiceRegistration registration = checkCode(lookup, code);
    ExistingClientRecord client = clientOf(lookup);

    String typedUsername = trim(string(body, "username"));
    String username =
        typedUsername != null
            ? typedUsername
            : ExistingClientMasker.usernameFromMobile(client.mobile());
    if (username == null || !USERNAME.matcher(username).matches()) {
      throw new ExistingClientOnboardingException(
          400,
          ExistingClientOnboardingException.USERNAME_INVALID,
          "The username must be a 10-digit mobile number.",
          Map.of("parameter", "username"));
    }
    if (appUserReadPlatformService.isUsernameExist(username)) {
      throw new ExistingClientOnboardingException(
          409,
          ExistingClientOnboardingException.DUPLICATE_USERNAME,
          "Username already exists",
          Map.of("parameter", "username"));
    }
    String password = string(body, "password");
    validatePassword(password);

    registration.assignCredentials(username, encode(password));
    registrationRepository.saveAndFlush(registration);

    JsonObject createUser = new JsonObject();
    createUser.addProperty("requestId", registration.getId());
    createUser.addProperty("authenticationToken", code);
    AppSelfServiceUser user =
        registrationWriteService.createSelfServiceUser(createUser.toString(), httpRequest);

    lookup.setConsumed(true);
    lookupRepository.update(lookup);

    Map<String, Object> out = new LinkedHashMap<>();
    out.put("userId", user == null ? null : user.getId());
    out.put("username", username);
    return out;
  }

  // ---------------------------------------------------------------------------------- helpers

  private Map<String, Object> sendCode(
      ExistingClientLookup lookup, ExistingClientRecord client, String channel) {
    if (!channels(client).contains(channel)) {
      throw new ExistingClientOnboardingException(
          400,
          ExistingClientOnboardingException.CHANNEL_UNAVAILABLE,
          "That channel is not available for this client.",
          Map.of("parameter", "channel"));
    }
    LocalDateTime now = now();
    int cooldown = intProp("resend-cooldown-seconds", 60);
    if (lookup.getLastSentAt() != null) {
      long elapsed = Duration.between(lookup.getLastSentAt(), now).getSeconds();
      if (elapsed < cooldown) {
        long wait = cooldown - elapsed;
        throw new ExistingClientOnboardingException(
            429,
            ExistingClientOnboardingException.RESEND_TOO_SOON,
            "Wait before asking for another code.",
            Map.of("retryAfterSeconds", wait));
      }
    }
    if (lookup.getSendCount() >= intProp("max-sends", 6)) {
      throw new ExistingClientOnboardingException(
          429,
          ExistingClientOnboardingException.RESEND_LIMIT,
          "No more codes can be sent; start again later.");
    }

    // A new code replaces the previous one.
    if (lookup.getRegistrationId() != null) {
      registrationRepository
          .findById(lookup.getRegistrationId())
          .ifPresent(
              previous -> {
                previous.markConsumed();
                registrationRepository.save(previous);
              });
    }

    Client fineractClient = clientRepository.findOneWithNotFoundDetection(client.clientId());
    String token = tokenService.generateToken();
    boolean entity = client.isEntity();
    String firstName = entity ? client.nameForDisplay() : client.firstName();
    String lastName = entity ? "" : client.lastName();
    SelfServiceRegistration registration =
        new SelfServiceRegistration(
            fineractClient,
            client.accountNumber(),
            firstName == null ? "" : firstName,
            entity ? null : client.middleName(),
            lastName == null ? "" : lastName,
            client.mobile(),
            client.hasEmail() ? client.email() : "",
            token,
            token,
            // Placeholder until complete(): unique and not a valid login name.
            "xc-" + lookup.getToken(),
            encode(UUID.randomUUID().toString()),
            SelfServiceRequestType.REGISTRATION,
            tokenService.calculateExpiry(now),
            now);
    registration = registrationRepository.saveAndFlush(registration);

    lookup.setRegistrationId(registration.getId());
    lookup.setChannel(channel);
    lookup.setLastSentAt(now);
    lookup.setSendCount(lookup.getSendCount() + 1);
    lookup.setCodeFailures(0);
    lookup.setCodeVerified(false);
    lookupRepository.update(lookup);

    publishToken(registration, CHANNEL_EMAIL.equals(channel));

    Map<String, Object> out = new LinkedHashMap<>();
    out.put("channel", channel);
    out.put(
        "maskedDestination",
        CHANNEL_EMAIL.equals(channel)
            ? ExistingClientMasker.maskEmail(client.email())
            : ExistingClientMasker.maskMobile(client.mobile()));
    out.put("codeExpiresInSeconds", secondsUntil(now, registration.getExpiresAt()));
    out.put("resendAfterSeconds", cooldown);
    out.put("sendsRemaining", Math.max(0, intProp("max-sends", 6) - lookup.getSendCount()));
    return out;
  }

  private SelfServiceRegistration checkCode(ExistingClientLookup lookup, String code) {
    if (lookup.getRegistrationId() == null || !lookup.isBirthDateVerified()) {
      throw sessionExpired();
    }
    if (code == null || !CODE.matcher(code.trim()).matches()) {
      throw invalid("code");
    }
    SelfServiceRegistration registration =
        registrationRepository.getRequestByIdAndAuthenticationToken(
            lookup.getRegistrationId(), code.trim(), SelfServiceRequestType.REGISTRATION);
    if (registration == null) {
      int max = intProp("max-code-attempts", 5);
      lookup.setCodeFailures(lookup.getCodeFailures() + 1);
      int remaining = Math.max(0, max - lookup.getCodeFailures());
      if (remaining == 0) {
        lookup.setConsumed(true);
      }
      lookupRepository.update(lookup);
      throw new ExistingClientOnboardingException(
          403,
          ExistingClientOnboardingException.CODE_INVALID,
          "The code is not valid.",
          Map.of("attemptsRemaining", remaining));
    }
    if (registration.isConsumed() || registration.isExpired(now())) {
      throw new ExistingClientOnboardingException(
          403, ExistingClientOnboardingException.CODE_EXPIRED, "The code expired.");
    }
    return registration;
  }

  private ExistingClientLookup activeLookup(String lookupId) {
    if (lookupId == null || !LOOKUP_ID.matcher(lookupId).matches()) {
      throw sessionExpired();
    }
    return lookupRepository
        .findByToken(lookupId)
        .filter(l -> l.isUsable(now()))
        .orElseThrow(ExistingClientOnboardingService::sessionExpired);
  }

  private ExistingClientRecord clientOf(ExistingClientLookup lookup) {
    return lookupRepository
        .findClientById(lookup.getClientId())
        .filter(ExistingClientRecord::isActive)
        .orElseThrow(ExistingClientOnboardingService::sessionExpired);
  }

  static List<String> channels(ExistingClientRecord client) {
    List<String> channels = new ArrayList<>();
    if (client.hasEmail()) {
      channels.add(CHANNEL_EMAIL);
    }
    if (client.hasMobile()) {
      channels.add(CHANNEL_MOBILE);
    }
    return channels;
  }

  static List<String> accountNumberCandidates(String typed) {
    Set<String> values = new LinkedHashSet<>();
    values.add(typed);
    String unpadded = typed.replaceFirst("^0+(?=\\d)", "");
    values.add(unpadded);
    if (unpadded.length() < ACCOUNT_NUMBER_PAD) {
      values.add("0".repeat(ACCOUNT_NUMBER_PAD - unpadded.length()) + unpadded);
    }
    return new ArrayList<>(values);
  }

  private void validatePassword(String password) {
    PasswordValidationPolicy policy =
        passwordValidationPolicyRepository.findActivePasswordValidationPolicy();
    boolean ok =
        password != null
            && !password.isBlank()
            && password.length() <= 100
            && (policy == null || Pattern.compile(policy.getRegex()).matcher(password).matches());
    if (!ok) {
      String description = policy == null ? "Invalid password." : policy.getDescription();
      throw new ExistingClientOnboardingException(
          400,
          ExistingClientOnboardingException.PASSWORD_INVALID,
          description,
          Map.of("parameter", "password"));
    }
  }

  private void throttle(String key, int maxHits) {
    long wait = rateLimiter.tryAcquire(key, maxHits, intProp("lookup-window-seconds", 900));
    if (wait > 0) {
      throw new ExistingClientOnboardingException(
          429,
          ExistingClientOnboardingException.TOO_MANY_REQUESTS,
          "Too many attempts; try again later.",
          Map.of("retryAfterSeconds", wait));
    }
  }

  private void publishToken(SelfServiceRegistration registration, boolean emailMode) {
    FineractPlatformTenant tenant = null;
    try {
      tenant = ThreadLocalContextUtil.getTenant();
    } catch (RuntimeException ignored) {
      // no tenant bound (tests)
    }
    HashMap<BusinessDateType, LocalDate> dates = null;
    try {
      Map<BusinessDateType, LocalDate> current = BusinessDatesContext.get();
      dates = current != null ? new HashMap<>(current) : null;
    } catch (RuntimeException ignored) {
      // no business dates bound
    }
    final FineractPlatformTenant tenantSnapshot = tenant;
    final HashMap<BusinessDateType, LocalDate> datesSnapshot = dates;
    final Map<String, Object> contextData = new HashMap<>();
    contextData.put("requestId", String.valueOf(registration.getId()));
    contextData.put("authCode", registration.getAuthenticationToken());

    Runnable task =
        () -> {
          try {
            applicationEventPublisher.publishEvent(
                new SelfServiceNotificationEvent(
                    ExistingClientOnboardingService.this,
                    SelfServiceNotificationEvent.Type.ENROLLMENT_TOKEN,
                    registration.getId(),
                    registration.getFirstName(),
                    registration.getLastName(),
                    registration.getUsername(),
                    registration.getEmail(),
                    registration.getMobileNumber(),
                    emailMode,
                    null,
                    LocaleContextHolder.getLocale(),
                    tenantSnapshot,
                    datesSnapshot,
                    contextData));
          } catch (Exception e) {
            log.warn(
                "Existing-client onboarding: could not publish the code for registrationId={}",
                registration.getId(),
                e);
          }
        };
    if (TransactionSynchronizationManager.isSynchronizationActive()) {
      TransactionSynchronizationManager.registerSynchronization(
          new TransactionSynchronization() {
            @Override
            public void afterCommit() {
              task.run();
            }
          });
    } else {
      task.run();
    }
  }

  private String encode(String raw) {
    return platformPasswordEncoder.encode(
        new BasicPasswordEncodablePlatformUser().setPassword(raw));
  }

  private LocalDateTime now() {
    return transactionDateUtil.getCurrentTenantLocalDateTime();
  }

  private int intProp(String name, int defaultValue) {
    Integer value = env.getProperty(PROP + name, Integer.class, defaultValue);
    return value == null ? defaultValue : value;
  }

  private static long secondsUntil(LocalDateTime now, LocalDateTime until) {
    return until == null ? 0 : Math.max(0, Duration.between(now, until).getSeconds());
  }

  private static JsonObject parse(String json, Set<String> allowed) {
    JsonElement element;
    try {
      element = json == null ? null : JsonParser.parseString(json);
    } catch (JsonParseException e) {
      element = null;
    }
    if (element == null || !element.isJsonObject()) {
      throw invalid("body");
    }
    JsonObject object = element.getAsJsonObject();
    for (String key : object.keySet()) {
      if (!allowed.contains(key)) {
        throw invalid(key);
      }
    }
    return object;
  }

  private static String string(JsonObject body, String name) {
    JsonElement value = body.get(name);
    if (value == null || value.isJsonNull()) {
      return null;
    }
    if (!value.isJsonPrimitive()) {
      throw invalid(name);
    }
    return value.getAsString();
  }

  private static LocalDate date(String value) {
    try {
      return LocalDate.parse(value == null ? "" : value.trim());
    } catch (DateTimeParseException e) {
      throw invalid("birthDate");
    }
  }

  private static String channel(String value) {
    String channel =
        value == null ? CHANNEL_EMAIL : value.trim().toLowerCase(java.util.Locale.ROOT);
    if (!CHANNEL_EMAIL.equals(channel) && !CHANNEL_MOBILE.equals(channel)) {
      throw invalid("channel");
    }
    return channel;
  }

  private static String trim(String value) {
    if (value == null) {
      return null;
    }
    String trimmed = value.trim();
    return trimmed.isEmpty() ? null : trimmed;
  }

  private static String upper(String value) {
    String trimmed = trim(value);
    return trimmed == null ? null : trimmed.toUpperCase(java.util.Locale.ROOT);
  }

  static String clientIp(HttpServletRequest request) {
    if (request == null) {
      return "unknown";
    }
    String forwarded = request.getHeader("X-Forwarded-For");
    if (forwarded != null && !forwarded.isBlank()) {
      return forwarded.split(",")[0].trim();
    }
    String remote = request.getRemoteAddr();
    return remote == null ? "unknown" : remote;
  }

  private static ExistingClientOnboardingException invalid(String parameter) {
    return new ExistingClientOnboardingException(
        400,
        ExistingClientOnboardingException.INVALID_INPUT,
        "Invalid or missing parameter: " + parameter,
        Map.of("parameter", parameter));
  }

  private static ExistingClientOnboardingException notFound() {
    return new ExistingClientOnboardingException(
        404, ExistingClientOnboardingException.NOT_FOUND, "No client matches the data provided.");
  }

  private static ExistingClientOnboardingException sessionExpired() {
    return new ExistingClientOnboardingException(
        410,
        ExistingClientOnboardingException.SESSION_EXPIRED,
        "The verification expired; start again.");
  }
}
