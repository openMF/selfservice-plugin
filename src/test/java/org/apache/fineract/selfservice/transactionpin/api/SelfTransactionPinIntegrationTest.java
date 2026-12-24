/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.transactionpin.api;

import static io.restassured.RestAssured.given;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.restassured.response.Response;
import io.restassured.specification.RequestSpecification;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.apache.fineract.selfservice.registration.SelfServiceApiConstants;
import org.apache.fineract.selfservice.testing.support.SelfServiceIntegrationTestBase;
import org.apache.fineract.selfservice.testing.support.SelfServiceTestUtils;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * End-to-end transaction PIN (MX-808) over REST against a real Fineract + PostgreSQL: set-up,
 * authorizing a transfer that really moves money, replay and tampering, lockout, the daily total,
 * the staff commands, recovery and the purge.
 *
 * <p>Step-up OTPs are made known the same way as in {@code SelfStepUpIntegrationTest}.
 */
class SelfTransactionPinIntegrationTest extends SelfServiceIntegrationTestBase {

  private static final String DATE_FORMAT = "dd MMMM yyyy";
  private static final DateTimeFormatter FORMATTER =
      DateTimeFormatter.ofPattern(DATE_FORMAT, Locale.ENGLISH);
  private static final String CP = SelfServiceTestUtils.CONTEXT_PATH + "/api/v1";
  private static final String STEPUP = CP + "/self/stepup/challenges";
  private static final String PIN_API = CP + "/self/transaction-pin";
  private static final String AUTHORIZATIONS = CP + "/self/transaction-authorizations/challenges";
  private static final String CONFIRM = CP + "/self/accounttransfers/confirm";
  private static final String KNOWN_OTP = "123456";
  private static final String PIN = "284719";
  private static final String WRONG_PIN = "530926";
  private static final String NEW_PIN = "907314";
  private static final String PIN_ERROR = "error.msg.selfservice.transaction.pin.";
  private static final String AUTHORIZATION_ERROR =
      "error.msg.selfservice.transaction.authorization.";

  private static String today;
  private static Integer roleId;
  private static SeedResult receiver;

  private record SeedResult(Integer clientId, Integer officeId, Integer savingsId) {}

  private record Session(Integer userId, String authHeader, SeedResult account) {}

  @BeforeAll
  static void seed() {
    today = LocalDate.now(ZoneId.of("UTC")).format(FORMATTER);
    roleId =
        given(admin())
            .get(CP + "/roles")
            .then()
            .statusCode(200)
            .extract()
            .path(
                "find { it.name == '" + SelfServiceApiConstants.SELF_SERVICE_USER_ROLE + "' }.id");
    given(admin())
        .body(Map.of("permissions", Map.of("CREATE_ACCOUNTTRANSFER", true)))
        .put(CP + "/roles/" + roleId + "/permissions")
        .then()
        .statusCode(200);
    receiver = seedClient("receiver", 1, false);
  }

  /** All integration test classes share one Fineract, so the PIN and step-up go off again. */
  @AfterAll
  static void restoreSharedSettings() {
    setPinPolicy("enabled", "false");
    setPinPolicy("additionalFactorDailyThreshold", "");
    setStepUp("enabled", "false");
    setStepUp("challengeRateLimit", "5");
    setStepUp("hmacSecret", "change-me-before-enabling");
  }

  @BeforeEach
  void pinOn() {
    setStepUp("hmacSecret", STEP_UP_HMAC_SECRET);
    setStepUp("enabled", "true");
    setStepUp("challengeRateLimit", "50");
    setPinPolicy("enabled", "true");
    setPinPolicy("additionalFactorDailyThreshold", "");
  }

  @Test
  @DisplayName("a wrong password is refused and does not burn the verification code")
  void enrolment_needsTheAccountPassword() {
    Session user = newUser();
    String code = stepUpToken(user, "MANAGE_TRANSACTION_PIN", Map.of());

    assertError(enroll(user, code, "not-the-password"), 403, PIN_ERROR + "password.invalid");
    assertEquals("NOT_ENROLLED", pinStatus(user).path("status"));

    assertEquals(200, enroll(user, code, "password").statusCode());
    assertEquals("ACTIVE", pinStatus(user).path("status"));
  }

  @Test
  @DisplayName("a transfer needs the PIN; its token works once and only for that transfer")
  void transfer_isAuthorizedOnce_andOnlyAsDeclared() {
    Session user = enrolledUser();
    Map<String, Object> transfer = transfer(user, "100.00");
    BigDecimal before = balance(user.account());

    assertError(confirm(user, transfer, null), 403, AUTHORIZATION_ERROR + "required");
    String token = authorize(user, transfer);
    assertError(
        confirm(user, transfer(user, "100.01"), token),
        403,
        AUTHORIZATION_ERROR + "operation.mismatch");
    Session other = newUser();
    assertError(
        confirm(other, transfer(other, "100.00"), token), 403, AUTHORIZATION_ERROR + "invalid");
    assertEquals(0, before.compareTo(balance(user.account())), "nothing was moved so far");

    Response done = confirm(user, transfer, token);
    assertEquals(200, done.statusCode(), done.asString());
    assertError(confirm(user, transfer, token), 409, AUTHORIZATION_ERROR + "consumed");

    assertEquals(0, before.subtract(new BigDecimal("100.00")).compareTo(balance(user.account())));
  }

  @Test
  @DisplayName("five wrong PINs lock the PIN, also for a new challenge and the right PIN")
  void wrongPins_lockThePin() {
    Session user = enrolledUser();
    String challenge = challenge(user, transfer(user, "10.00"));
    for (int left = 4; left > 0; left--) {
      Response wrong = verifyPin(user, challenge, WRONG_PIN);
      assertError(wrong, 403, PIN_ERROR + "invalid");
      assertEquals(left, (int) wrong.path("attemptsRemaining"));
    }
    assertError(verifyPin(user, challenge, WRONG_PIN), 429, PIN_ERROR + "locked");

    assertError(verifyPin(user, challenge, PIN), 429, PIN_ERROR + "locked");
    assertError(createChallenge(user, transfer(user, "10.00")), 429, PIN_ERROR + "locked");
    assertEquals("TEMPORARILY_LOCKED", pinStatus(user).path("status"));
  }

  @Test
  @DisplayName("the PIN can be changed after wrong tries, which are then forgotten")
  void change_worksAfterWrongPins() {
    Session user = enrolledUser();
    Map<String, Object> transfer = transfer(user, "10.00");
    assertError(verifyPin(user, challenge(user, transfer), WRONG_PIN), 403, PIN_ERROR + "invalid");
    Response wrongCurrent = change(user, WRONG_PIN);
    assertError(wrongCurrent, 403, PIN_ERROR + "invalid");
    assertEquals(3, (int) wrongCurrent.path("attemptsRemaining"));

    Response changed = change(user, PIN);
    assertEquals(200, changed.statusCode(), changed.asString());

    assertEquals(5, (int) pinStatus(user).path("attemptsRemaining"));
    assertError(verifyPin(user, challenge(user, transfer), PIN), 403, PIN_ERROR + "invalid");
    assertEquals(
        "AUTHORIZED", verifyPin(user, challenge(user, transfer), NEW_PIN).path("status"));
  }

  @Test
  @DisplayName("the PIN can be changed once a temporary lock has ended")
  void change_worksAfterALockHasEnded() {
    Session user = enrolledUser();
    String challenge = challenge(user, transfer(user, "10.00"));
    for (int i = 0; i < 5; i++) {
      verifyPin(user, challenge, WRONG_PIN);
    }
    assertError(change(user, PIN), 429, PIN_ERROR + "locked");
    executeSqlInPostgres(
        "UPDATE m_selfservice_transaction_pin SET locked_until = '2020-01-01' WHERE appuser_id ="
            + " %s;",
        user.userId());

    Response changed = change(user, PIN);
    assertEquals(200, changed.statusCode(), changed.asString());
    assertEquals("ACTIVE", pinStatus(user).path("status"));
  }

  @Test
  @DisplayName("the transfer that reaches the daily total also needs a one-time code")
  void dailyTotal_asksForTheAdditionalFactor() {
    setPinPolicy("additionalFactorDailyThreshold", "150");
    Session user = enrolledUser();
    Map<String, Object> transfer = transfer(user, "100.00");
    assertEquals(200, confirm(user, transfer, authorize(user, transfer)).statusCode());
    assertEquals(100f, ((Number) pinStatus(user).path("dailyAmountAuthorized")).floatValue());

    String challenge = challenge(user, transfer);
    Response pending = verifyPin(user, challenge, PIN);
    assertEquals("PENDING_ADDITIONAL_FACTOR", pending.path("status"), pending.asString());
    assertEquals("amount.daily.threshold", pending.path("additionalFactorReason"));

    Response complete =
        given(sessionSpec(user))
            .header("X-Step-Up-Token", stepUpToken(user, "CONFIRM_TRANSFER", payload(transfer)))
            .post(AUTHORIZATIONS + "/" + challenge + "/additional-factor");
    assertEquals("AUTHORIZED", complete.path("status"), complete.asString());
    Response done = confirm(user, transfer, complete.path("authorizationToken"));
    assertEquals(200, done.statusCode(), done.asString());
    assertEquals(200f, ((Number) pinStatus(user).path("dailyAmountAuthorized")).floatValue());
  }

  @Test
  @DisplayName("staff can require a reset, disable and enable; the old PIN never works again")
  void staffCommands_blockThePinUntilTheUserRecoversIt() {
    Session user = enrolledUser();
    Map<String, Object> transfer = transfer(user, "10.00");
    String unusedToken = authorize(user, transfer);

    assertEquals("RESET_REQUIRED", staff(user, "requireReset").path("status"));
    assertError(confirm(user, transfer, unusedToken), 403, AUTHORIZATION_ERROR + "invalid");
    assertError(createChallenge(user, transfer), 409, PIN_ERROR + "reset.required");

    assertEquals("DISABLED", staff(user, "disable").path("status"));
    String recovery = stepUpToken(user, "RESET_TRANSACTION_PIN", Map.of());
    assertError(recover(user, recovery), 409, PIN_ERROR + "disabled");

    Response enabled = staff(user, "enable");
    assertEquals("RESET_REQUIRED", enabled.path("status"));
    assertEquals(true, enabled.path("changed"));
    assertEquals(false, staff(user, "enable").path("changed"));

    assertEquals(200, recover(user, recovery).statusCode());
    assertEquals("ACTIVE", pinStatus(user).path("status"));
    // A PIN that was just recovered also needs the one-time code for a while.
    Response verified = verifyPin(user, challenge(user, transfer), NEW_PIN);
    assertEquals("recent.recovery", verified.path("additionalFactorReason"), verified.asString());
  }

  @Test
  @DisplayName("the activity history shows wrong PINs and the change, never a correct PIN")
  void activity_listsWrongPinsAndTheChange() {
    Session user = enrolledUser();
    Map<String, Object> transfer = transfer(user, "10.00");
    authorize(user, transfer);
    verifyPin(user, challenge(user, transfer), WRONG_PIN);
    assertEquals(403, change(user, WRONG_PIN).statusCode());
    assertEquals(200, change(user, PIN).statusCode());

    assertEquals(
        List.of(
            "TRANSACTION_PIN_CHANGED SUCCESS",
            "TRANSACTION_PIN_FAILED FAILURE",
            "TRANSACTION_PIN_FAILED FAILURE",
            "TRANSACTION_PIN_CREATED SUCCESS"),
        pinActivity(user));
    assertEquals(
        "0",
        querySingleValueInPostgres(
            "SELECT COUNT(*) FROM m_selfservice_activity WHERE activity_type LIKE"
                + " 'TRANSACTION_PIN_%' AND details IS NOT NULL"));
  }

  @Test
  @DisplayName("the activity history shows the lock, what the staff did and the recovery")
  void activity_listsTheLockTheStaffCommandsAndTheRecovery() {
    Session user = enrolledUser();
    String challenge = challenge(user, transfer(user, "10.00"));
    for (int i = 0; i < 6; i++) {
      verifyPin(user, challenge, WRONG_PIN);
    }
    staff(user, "requireReset");
    staff(user, "disable");
    staff(user, "enable");
    staff(user, "enable");
    String recovery = stepUpToken(user, "RESET_TRANSACTION_PIN", Map.of());
    assertEquals(200, recover(user, recovery).statusCode());

    assertEquals(
        List.of(
            "TRANSACTION_PIN_RECOVERED SUCCESS",
            "TRANSACTION_PIN_ENABLED SUCCESS",
            "TRANSACTION_PIN_DISABLED SUCCESS",
            "TRANSACTION_PIN_RESET_REQUIRED SUCCESS",
            "TRANSACTION_PIN_LOCKED FAILURE",
            "TRANSACTION_PIN_FAILED FAILURE",
            "TRANSACTION_PIN_FAILED FAILURE",
            "TRANSACTION_PIN_FAILED FAILURE",
            "TRANSACTION_PIN_FAILED FAILURE",
            "TRANSACTION_PIN_CREATED SUCCESS"),
        pinActivity(user));
    assertEquals(
        "3",
        querySingleValueInPostgres(
            "SELECT COUNT(*) FROM m_selfservice_activity WHERE activity_type LIKE"
                + " 'TRANSACTION_PIN_%' AND ip_masked IS NULL AND appuser_id = "
                + user.userId()),
        "the address of the staff is not kept");
  }

  @Test
  @DisplayName("only staff can use the staff endpoint, with a known command and an enrolled user")
  void staffCommands_areRefusedOtherwise() {
    Session user = enrolledUser();
    String path = CP + "/selfservice/users/" + user.userId() + "/transaction-pin";

    int own = given(sessionSpec(user)).put(path + "?command=disable").statusCode();
    assertTrue(own == 401 || own == 403, "a self-service session got " + own);
    assertEquals(400, given(admin()).put(path + "?command=reveal").statusCode());
    assertError(staff(newUser(), "disable"), 409, PIN_ERROR + "not.enrolled");
    assertEquals("ACTIVE", pinStatus(user).path("status"));
  }

  @Test
  @DisplayName("the purge removes old challenges with their grants and keeps recent ones")
  void purge_removesOldAuthorizations() throws Exception {
    Session user = enrolledUser();
    authorize(user, transfer(user, "10.00"));
    executeSqlInPostgres(
        "UPDATE m_selfservice_transaction_authorization_challenge SET created_at = created_at -"
            + " INTERVAL '31 days' WHERE appuser_id = "
            + user.userId()
            + ";");
    authorize(user, transfer(user, "20.00"));

    for (int i = 0; i < 30 && !"1".equals(count("challenge", user)); i++) {
      Thread.sleep(1000);
    }

    assertEquals("1", count("challenge", user));
    assertEquals("1", count("grant", user));
  }

  // helpers: PIN and authorizations --------------------------------------------------------------

  private static Session enrolledUser() {
    Session user = newUser();
    Response enrolled =
        enroll(user, stepUpToken(user, "MANAGE_TRANSACTION_PIN", Map.of()), "password");
    assertEquals(200, enrolled.statusCode(), enrolled.asString());
    return user;
  }

  private static Response enroll(Session user, String stepUpToken, String password) {
    return given(sessionSpec(user))
        .header("X-Step-Up-Token", stepUpToken)
        .body(Map.of("pin", PIN, "confirmPin", PIN, "password", password))
        .post(PIN_API + "/enroll");
  }

  /** Changes the PIN to {@link #NEW_PIN} with a new verification code. */
  private static Response change(Session user, String currentPin) {
    return given(sessionSpec(user))
        .header("X-Step-Up-Token", stepUpToken(user, "MANAGE_TRANSACTION_PIN", Map.of()))
        .body(
            Map.of(
                "currentPin",
                currentPin,
                "newPin",
                NEW_PIN,
                "confirmPin",
                NEW_PIN,
                "password",
                "password"))
        .post(PIN_API + "/change");
  }

  private static Response recover(Session user, String stepUpToken) {
    return given(sessionSpec(user))
        .header("X-Step-Up-Token", stepUpToken)
        .body(Map.of("newPin", NEW_PIN, "confirmPin", NEW_PIN))
        .post(PIN_API + "/reset/confirm");
  }

  private static Response pinStatus(Session user) {
    return given(sessionSpec(user)).get(PIN_API + "/status");
  }

  /** Type and outcome of the PIN entries in the user's activity history, newest first. */
  private static List<String> pinActivity(Session user) {
    Response feed = given(sessionSpec(user)).get(CP + "/self/activity?limit=100");
    assertEquals(200, feed.statusCode(), feed.asString());
    List<Map<String, Object>> items = feed.path("pageItems");
    return items.stream()
        .map(item -> item.get("type") + " " + item.get("outcome"))
        .filter(entry -> entry.startsWith("TRANSACTION_PIN_"))
        .toList();
  }

  private static Response staff(Session user, String command) {
    return given(admin())
        .put(CP + "/selfservice/users/" + user.userId() + "/transaction-pin?command=" + command);
  }

  private static Response createChallenge(Session user, Map<String, Object> transfer) {
    return given(sessionSpec(user))
        .body(Map.of("operationType", "CONFIRM_TRANSFER", "payload", payload(transfer)))
        .post(AUTHORIZATIONS);
  }

  private static String challenge(Session user, Map<String, Object> transfer) {
    Response created = createChallenge(user, transfer);
    assertEquals(201, created.statusCode(), created.asString());
    return created.path("challengeId");
  }

  private static Response verifyPin(Session user, String challengeId, String pin) {
    return given(sessionSpec(user))
        .body(Map.of("pin", pin))
        .post(AUTHORIZATIONS + "/" + challengeId + "/verify");
  }

  private static String authorize(Session user, Map<String, Object> transfer) {
    Response verified = verifyPin(user, challenge(user, transfer), PIN);
    assertEquals("AUTHORIZED", verified.path("status"), verified.asString());
    return verified.path("authorizationToken");
  }

  /** Creates a step-up challenge, forces a known OTP, verifies it and returns the token. */
  private static String stepUpToken(Session user, String action, Map<String, Object> payload) {
    Response challenge =
        given(sessionSpec(user))
            .body(Map.of("action", action, "channel", "EMAIL", "payload", payload))
            .post(STEPUP);
    assertEquals(201, challenge.statusCode(), challenge.asString());
    long id = challenge.jsonPath().getLong("challengeId");
    String salt =
        querySingleValueInPostgres(
            "SELECT otp_salt FROM m_selfservice_stepup_challenge WHERE id = " + id);
    executeSqlInPostgres(
        "UPDATE m_selfservice_stepup_challenge SET otp_hash = %s WHERE id = %s;",
        hmacHex(STEP_UP_HMAC_SECRET, "otp:" + salt + ":" + KNOWN_OTP), id);
    return given(sessionSpec(user))
        .body(Map.of("otp", KNOWN_OTP))
        .post(STEPUP + "/" + id + "/verify")
        .then()
        .statusCode(200)
        .extract()
        .path("stepUpToken");
  }

  // helpers: transfers ---------------------------------------------------------------------------

  private static Map<String, Object> transfer(Session user, String amount) {
    Map<String, Object> body = new HashMap<>();
    body.put("fromAccount", String.valueOf(user.account().savingsId()));
    body.put("fromAccountType", 2);
    body.put("toAccount", String.valueOf(receiver.savingsId()));
    body.put("toAccountType", 2);
    body.put("transferType", "SAME_BANK");
    body.put("currencyCode", "USD");
    body.put("transferAmount", new BigDecimal(amount));
    body.put("transferDescription", "MX-808 transaction PIN integration test");
    return body;
  }

  /** The bound parameters: everything but the description. */
  private static Map<String, Object> payload(Map<String, Object> transfer) {
    Map<String, Object> payload = new HashMap<>(transfer);
    payload.remove("transferDescription");
    return payload;
  }

  private static Response confirm(Session user, Map<String, Object> transfer, String token) {
    RequestSpecification request = given(sessionSpec(user)).body(transfer);
    if (token != null) {
      request.header("X-Transaction-Authorization", token);
    }
    return request.post(CONFIRM);
  }

  private static BigDecimal balance(SeedResult account) {
    Float value =
        given(admin())
            .get(CP + "/savingsaccounts/" + account.savingsId())
            .then()
            .statusCode(200)
            .extract()
            .path("summary.accountBalance");
    return BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP);
  }

  // helpers: settings, assertions and seeding ----------------------------------------------------

  private static void assertError(Response response, int status, String code) {
    assertEquals(status, response.statusCode(), response.asString());
    assertEquals(code, response.path("userMessageGlobalisationCode"), response.asString());
  }

  private static String count(String table, Session user) {
    return querySingleValueInPostgres(
        "SELECT COUNT(*) FROM m_selfservice_transaction_authorization_"
            + table
            + " WHERE appuser_id = "
            + user.userId());
  }

  private static void setStepUp(String name, String value) {
    setExternalServiceProperty("SELF_SERVICE_STEP_UP", name, value);
  }

  private static void setPinPolicy(String name, String value) {
    setExternalServiceProperty("SELF_SERVICE_TRANSACTION_PIN", name, value);
  }

  private static void setExternalServiceProperty(String service, String name, String value) {
    executeSqlInPostgres(
        "UPDATE c_external_service_properties SET value = %s WHERE name = %s AND"
            + " external_service_id = (SELECT id FROM c_external_service WHERE name = %s);",
        value, name, service);
  }

  private static String hmacHex(String secret, String message) {
    try {
      Mac mac = Mac.getInstance("HmacSHA256");
      mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
      return HexFormat.of().formatHex(mac.doFinal(message.getBytes(StandardCharsets.UTF_8)));
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }

  private static RequestSpecification admin() {
    return SelfServiceTestUtils.requestSpecWithAuth(getFineractPort(), "mifos", "password");
  }

  private static RequestSpecification sessionSpec(Session session) {
    return SelfServiceTestUtils.requestSpec(getFineractPort())
        .header("Authorization", session.authHeader());
  }

  private static Session newUser() {
    SeedResult account = seedClient("person", 1, true);
    String username = insertSelfServiceUser(account.clientId(), account.officeId());
    Response response = SelfServiceTestUtils.authenticate(getFineractPort(), username, "password");
    assertEquals(200, response.statusCode(), response.asString());
    String key = response.path("base64EncodedAuthenticationKey");
    assertNotNull(key, "login must return a session key");
    Integer userId =
        Integer.valueOf(
            querySingleValueInPostgres(
                "SELECT id FROM m_appselfservice_user WHERE username = '" + username + "'"));
    return new Session(userId, "Basic " + key, account);
  }

  private static SeedResult seedClient(String label, int legalFormId, boolean funded) {
    String suffix = UUID.randomUUID().toString().substring(0, 8);
    Map<String, Object> client = new HashMap<>();
    client.put("officeId", 1);
    client.put("legalFormId", legalFormId);
    if (legalFormId == 2) {
      client.put("fullname", label + " " + suffix + " SA");
    } else {
      client.put("firstname", label);
      client.put("lastname", suffix);
    }
    client.put("externalId", label + "-" + suffix);
    client.put("dateFormat", DATE_FORMAT);
    client.put("locale", "en_GB");
    client.put("active", true);
    client.put("activationDate", today);
    Integer clientId =
        given(admin())
            .body(client)
            .post(CP + "/clients")
            .then()
            .statusCode(200)
            .extract()
            .path("clientId");
    Integer officeId =
        given(admin())
            .get(CP + "/clients/" + clientId)
            .then()
            .statusCode(200)
            .extract()
            .path("officeId");

    Map<String, Object> product = new HashMap<>();
    product.put("name", "TransactionPin-Product-" + suffix);
    product.put("shortName", nextProductShortName());
    product.put("description", "MX-808 zero-fee savings product");
    product.put("currencyCode", "USD");
    product.put("digitsAfterDecimal", "4");
    product.put("inMultiplesOf", "0");
    product.put("locale", "en_GB");
    product.put("nominalAnnualInterestRate", "0");
    product.put("interestCalculationType", "1");
    product.put("interestCalculationDaysInYearType", "365");
    product.put("interestCompoundingPeriodType", "4");
    product.put("interestPostingPeriodType", "4");
    product.put("accountingRule", "1");
    product.put("charges", List.of());
    Integer productId =
        given(admin())
            .body(product)
            .post(CP + "/savingsproducts")
            .then()
            .statusCode(200)
            .extract()
            .path("resourceId");

    Map<String, Object> account = new HashMap<>();
    account.put("clientId", clientId);
    account.put("productId", productId);
    account.put("locale", "en_GB");
    account.put("dateFormat", DATE_FORMAT);
    account.put("submittedOnDate", today);
    Integer savingsId =
        given(admin())
            .body(account)
            .post(CP + "/savingsaccounts")
            .then()
            .statusCode(200)
            .extract()
            .path("savingsId");
    given(admin())
        .body(Map.of("locale", "en", "dateFormat", DATE_FORMAT, "approvedOnDate", today))
        .post(CP + "/savingsaccounts/" + savingsId + "?command=approve")
        .then()
        .statusCode(200);
    given(admin())
        .body(Map.of("locale", "en", "dateFormat", DATE_FORMAT, "activatedOnDate", today))
        .post(CP + "/savingsaccounts/" + savingsId + "?command=activate")
        .then()
        .statusCode(200);
    if (funded) {
      Map<String, Object> deposit = new HashMap<>();
      deposit.put("locale", "en");
      deposit.put("dateFormat", DATE_FORMAT);
      deposit.put("transactionDate", today);
      deposit.put("transactionAmount", new BigDecimal("100000.00"));
      deposit.put("paymentTypeId", 1);
      given(admin())
          .body(deposit)
          .post(CP + "/savingsaccounts/" + savingsId + "/transactions?command=deposit")
          .then()
          .statusCode(200);
    }
    return new SeedResult(clientId, officeId, savingsId);
  }

  private static String insertSelfServiceUser(Integer clientId, Integer officeId) {
    String username = "sspin_" + UUID.randomUUID().toString().substring(0, 8);
    executeSqlInPostgres(
"""
SELECT setval(
    pg_get_serial_sequence('m_appuser', 'id'),
    GREATEST(
        COALESCE((SELECT MAX(id) FROM m_appuser), 0),
        COALESCE((SELECT MAX(id) FROM m_appselfservice_user), 0)
    )
);

WITH new_appuser AS (
    INSERT INTO m_appuser(
        office_id, username, password, email, firstname, lastname, is_deleted,
        nonexpired, nonlocked, nonexpired_credentials, enabled, firsttime_login_remaining
    )
    VALUES (
        %s, %s, (SELECT password FROM m_appuser WHERE username = 'mifos' LIMIT 1), %s,
        'SS', 'TRANSACTIONPIN', false, true, true, true, true, false
    )
    RETURNING id
), appuser_role AS (
    INSERT INTO m_appuser_role(appuser_id, role_id)
    SELECT id, %s FROM new_appuser
), new_self_user AS (
    INSERT INTO m_appselfservice_user(
        id, office_id, username, password, email, firstname, lastname, is_deleted,
        nonexpired, nonlocked, nonexpired_credentials, enabled, firsttime_login_remaining,
        password_never_expires, is_self_service_user, password_reset_required
    )
    SELECT id, %s, %s, (SELECT password FROM m_appuser WHERE username = 'mifos' LIMIT 1), %s,
        'SS', 'TRANSACTIONPIN', false, true, true, true, true, false, true, true, false
    FROM new_appuser
    RETURNING id
), self_user_role AS (
    INSERT INTO m_appselfservice_user_role(appuser_id, role_id)
    SELECT id, %s FROM new_self_user
)
INSERT INTO m_selfservice_user_client_mapping(appuser_id, client_id)
SELECT id, %s FROM new_self_user;

SELECT setval(
    pg_get_serial_sequence('m_appselfservice_user', 'id'),
    (SELECT MAX(id) FROM m_appselfservice_user)
);
""",
        officeId,
        username,
        username + "@fineract.org",
        roleId,
        officeId,
        username,
        username + "@fineract.org",
        roleId,
        clientId);
    return username;
  }
}
