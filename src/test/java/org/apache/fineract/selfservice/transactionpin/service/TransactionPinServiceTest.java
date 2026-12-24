/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.transactionpin.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import org.apache.fineract.infrastructure.core.util.TransactionDateUtil;
import org.apache.fineract.selfservice.stepup.domain.StepUpAction;
import org.apache.fineract.selfservice.stepup.service.StepUpSettings;
import org.apache.fineract.selfservice.stepup.service.StepUpSettingsProvider;
import org.apache.fineract.selfservice.transactionpin.data.TransactionPinStatusData;
import org.apache.fineract.selfservice.transactionpin.domain.TransactionAuthorizationChallenge;
import org.apache.fineract.selfservice.transactionpin.domain.TransactionAuthorizationChallengeRepository;
import org.apache.fineract.selfservice.transactionpin.domain.TransactionAuthorizationGrant;
import org.apache.fineract.selfservice.transactionpin.domain.TransactionAuthorizationGrantRepository;
import org.apache.fineract.selfservice.transactionpin.domain.TransactionPinCredential;
import org.apache.fineract.selfservice.transactionpin.domain.TransactionPinCredentialRepository;
import org.apache.fineract.selfservice.transactionpin.domain.TransactionPinHistory;
import org.apache.fineract.selfservice.transactionpin.domain.TransactionPinHistoryRepository;
import org.apache.fineract.selfservice.transactionpin.exception.TransactionPinException;
import org.apache.fineract.selfservice.transactionpin.security.PepperSource;
import org.apache.fineract.selfservice.transactionpin.security.TransactionPinHasher;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.context.ApplicationEventPublisher;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class TransactionPinServiceTest {

  private static final Long USER = 7L;
  private static final String BINDING = "binding-7";
  private static final String PIN = "284719";
  private static final String OTHER_PIN = "530926";
  private static final String IP = "10.0.0.9";
  private static final LocalDateTime T0 = LocalDateTime.of(2026, 12, 21, 12, 0, 0);
  private static final String PEPPER = "unit-test-pepper-unit-test-pepper-0001";

  @Mock private TransactionPinCredentialRepository credentialRepository;
  @Mock private TransactionPinHistoryRepository historyRepository;
  @Mock private TransactionPinSettingsProvider settingsProvider;
  @Mock private StepUpSettingsProvider stepUpSettingsProvider;
  @Mock private TransactionPinBindingResolver bindingResolver;
  @Mock private TransactionAuthorizationChallengeRepository challengeRepository;
  @Mock private TransactionAuthorizationGrantRepository grantRepository;
  @Mock private TransactionDateUtil transactionDateUtil;
  @Mock private ApplicationEventPublisher eventPublisher;

  private final List<TransactionPinHistory> history = new ArrayList<>();
  private LocalDateTime now = T0;
  private TransactionPinHasher hasher;
  private TransactionPinService service;

  private static TransactionPinSettings pinSettings(final String... keyValues) {
    final Map<String, String> props = new java.util.HashMap<>();
    props.put("enabled", "true");
    props.put("additionalFactorThreshold", "5000");
    props.put("postResetRestrictionHours", "24");
    for (int i = 0; i + 1 < keyValues.length; i += 2) {
      props.put(keyValues[i], keyValues[i + 1]);
    }
    return TransactionPinSettings.fromProperties(props);
  }

  @BeforeEach
  void setUp() {
    final PepperSource pepper =
        new PepperSource() {
          @Override
          public int currentVersion() {
            return 1;
          }

          @Override
          public Optional<byte[]> pepper(final int version) {
            return version == 1
                ? Optional.of(PEPPER.getBytes(StandardCharsets.UTF_8))
                : Optional.empty();
          }
        };
    hasher =
        new TransactionPinHasher(
            pepper, new TransactionPinHasher.Parameters(64, 1, 1), new SecureRandom());
    when(settingsProvider.current()).thenReturn(pinSettings());
    when(stepUpSettingsProvider.current())
        .thenReturn(StepUpSettings.fromProperties(Map.of("enabled", "true")));
    when(bindingResolver.forUser(USER)).thenReturn(BINDING);
    when(transactionDateUtil.getCurrentTenantLocalDateTime()).thenAnswer(i -> now);
    when(credentialRepository.saveAndFlush(any(TransactionPinCredential.class)))
        .thenAnswer(i -> i.getArgument(0));
    when(historyRepository.save(any(TransactionPinHistory.class)))
        .thenAnswer(
            i -> {
              history.add(i.getArgument(0));
              return i.getArgument(0);
            });
    when(historyRepository.findByAppUserIdOrderByCreatedAtDescIdDesc(USER))
        .thenAnswer(
            i -> {
              final List<TransactionPinHistory> newestFirst = new ArrayList<>(history);
              java.util.Collections.reverse(newestFirst);
              return newestFirst;
            });
    org.mockito.Mockito.doAnswer(
            i -> {
              history.removeAll((Collection<?>) i.getArgument(0));
              return null;
            })
        .when(historyRepository)
        .deleteAll(anyList());
    when(challengeRepository.findByUserAndStatusIn(any(), anyList())).thenReturn(List.of());
    service =
        new TransactionPinService(
            credentialRepository,
            historyRepository,
            settingsProvider,
            stepUpSettingsProvider,
            hasher,
            bindingResolver,
            challengeRepository,
            grantRepository,
            transactionDateUtil,
            eventPublisher);
  }

  private TransactionPinCredential enrolled(final String pin) {
    final TransactionPinCredential credential =
        TransactionPinCredential.enroll(USER, hasher.hash(pin, BINDING).encoded(), 1, T0);
    when(credentialRepository.findByAppUserIdForUpdate(USER)).thenReturn(Optional.of(credential));
    when(credentialRepository.findByAppUserId(USER)).thenReturn(Optional.of(credential));
    return credential;
  }

  private static String code(final TransactionPinException e) {
    return e.getErrorCode().substring(e.getErrorCode().lastIndexOf("pin.") + 4);
  }

  // Enrol ---------------------------------------------------------------------------------------

  @Test
  void enroll_storesOnlyAnArgon2idHash_afterTheGrantIsConsumed() {
    when(credentialRepository.findByAppUserIdForUpdate(USER)).thenReturn(Optional.empty());
    final AtomicBoolean authorized = new AtomicBoolean();

    final var result = service.enroll(USER, PIN, PIN, IP, () -> authorized.set(true));

    assertTrue(authorized.get());
    assertEquals("ACTIVE", result.status());
    final ArgumentCaptor<TransactionPinCredential> saved =
        ArgumentCaptor.forClass(TransactionPinCredential.class);
    verify(credentialRepository).saveAndFlush(saved.capture());
    final String stored = saved.getValue().getPinHash();
    assertTrue(stored.startsWith("$argon2id$"));
    assertFalse(stored.contains(PIN));
    assertTrue(hasher.matches(PIN, BINDING, stored, saved.getValue().getPepperVersion()));
  }

  @Test
  void enroll_weakPin_isRefusedBeforeTheVerificationCodeIsConsumed() {
    when(credentialRepository.findByAppUserIdForUpdate(USER)).thenReturn(Optional.empty());
    final AtomicBoolean authorized = new AtomicBoolean();

    final TransactionPinException e =
        assertThrows(
            TransactionPinException.class,
            () -> service.enroll(USER, "123456", "123456", IP, () -> authorized.set(true)));

    assertEquals("weak", code(e));
    assertEquals(400, e.getHttpStatus());
    assertFalse(authorized.get());
    verify(credentialRepository, never()).saveAndFlush(any());
  }

  @Test
  void enroll_confirmationMustMatch() {
    when(credentialRepository.findByAppUserIdForUpdate(USER)).thenReturn(Optional.empty());
    final TransactionPinException e =
        assertThrows(
            TransactionPinException.class,
            () -> service.enroll(USER, PIN, OTHER_PIN, IP, () -> {}));
    assertEquals("confirmation.mismatch", code(e));
  }

  @Test
  void enroll_twiceIsAConflict_andDoesNotConsumeTheGrant() {
    enrolled(PIN);
    final AtomicBoolean authorized = new AtomicBoolean();
    final TransactionPinException e =
        assertThrows(
            TransactionPinException.class,
            () -> service.enroll(USER, OTHER_PIN, OTHER_PIN, IP, () -> authorized.set(true)));
    assertEquals("already.enrolled", code(e));
    assertEquals(409, e.getHttpStatus());
    assertFalse(authorized.get());
  }

  @Test
  void enroll_losingARaceOnTheUniqueConstraint_isAConflictNotAServerError() {
    when(credentialRepository.findByAppUserIdForUpdate(USER)).thenReturn(Optional.empty());
    when(credentialRepository.saveAndFlush(any(TransactionPinCredential.class)))
        .thenThrow(new org.springframework.dao.DataIntegrityViolationException("uq"));

    final TransactionPinException e =
        assertThrows(
            TransactionPinException.class, () -> service.enroll(USER, PIN, PIN, IP, () -> {}));

    assertEquals("already.enrolled", code(e));
    assertEquals(409, e.getHttpStatus());
  }

  @Test
  void enroll_isRefusedWhileStepUpIsOff() {
    when(stepUpSettingsProvider.current()).thenReturn(StepUpSettings.defaults());
    final TransactionPinException e =
        assertThrows(
            TransactionPinException.class, () -> service.enroll(USER, PIN, PIN, IP, () -> {}));
    assertEquals("feature.disabled", code(e));
  }

  // Verify --------------------------------------------------------------------------------------

  @Test
  void verify_correctPin_isAccepted() {
    enrolled(PIN);
    assertTrue(service.verify(USER, PIN, 1L, IP).accepted());
  }

  @Test
  void verify_wrongPins_lockThePerUserCounterAtTheLimit() {
    final TransactionPinCredential credential = enrolled(PIN);
    for (int remaining = 4; remaining >= 1; remaining--) {
      final TransactionPinService.Verification v = service.verify(USER, OTHER_PIN, 1L, IP);
      assertEquals(TransactionPinService.Outcome.REJECTED, v.outcome());
      assertEquals(remaining, v.failuresRemaining());
    }
    final TransactionPinService.Verification fifth = service.verify(USER, OTHER_PIN, 2L, IP);
    assertEquals(TransactionPinService.Outcome.REJECTED, fifth.outcome());
    assertEquals(0, fifth.failuresRemaining());
    assertEquals(1800, fifth.retryAfterSeconds());
    assertTrue(credential.isLocked(now));

    // Even the right PIN is not checked while locked, whatever the challenge.
    final TransactionPinService.Verification locked = service.verify(USER, PIN, 3L, IP);
    assertEquals(TransactionPinService.Outcome.LOCKED, locked.outcome());
    assertEquals(5, credential.getFailedAttempts());
  }

  @Test
  void verify_lockEnds_afterTheLockout() {
    final TransactionPinCredential credential = enrolled(PIN);
    for (int i = 0; i < 5; i++) {
      service.verify(USER, OTHER_PIN, 1L, IP);
    }
    now = T0.plusSeconds(1801);
    assertTrue(service.verify(USER, PIN, 9L, IP).accepted());
    assertEquals(0, credential.getFailedAttempts());
  }

  @Test
  void verify_malformedInputCountsAsAWrongPin() {
    final TransactionPinCredential credential = enrolled(PIN);
    assertFalse(service.verify(USER, "12ab", 1L, IP).accepted());
    assertFalse(service.verify(USER, null, 1L, IP).accepted());
    assertEquals(2, credential.getFailedAttempts());
  }

  @Test
  void verify_neverCountsAFailureWhenThePepperIsMissing() {
    final TransactionPinCredential credential =
        TransactionPinCredential.enroll(USER, hasher.hash(PIN, BINDING).encoded(), 9, T0);
    when(credentialRepository.findByAppUserIdForUpdate(USER)).thenReturn(Optional.of(credential));
    final TransactionPinException e =
        assertThrows(TransactionPinException.class, () -> service.verify(USER, PIN, 1L, IP));
    assertEquals("misconfigured", code(e));
    assertEquals(0, credential.getFailedAttempts());
  }

  @Test
  void verify_notEnrolled() {
    when(credentialRepository.findByAppUserIdForUpdate(USER)).thenReturn(Optional.empty());
    final TransactionPinException e =
        assertThrows(TransactionPinException.class, () -> service.verify(USER, PIN, 1L, IP));
    assertEquals("not.enrolled", code(e));
    assertEquals(409, e.getHttpStatus());
  }

  // Change --------------------------------------------------------------------------------------

  @Test
  void change_wrongCurrentPin_consumesTheGrant_andCountsAgainstTheSameLimit() {
    final TransactionPinCredential credential = enrolled(PIN);
    final AtomicBoolean authorized = new AtomicBoolean();
    final TransactionPinException e =
        assertThrows(
            TransactionPinException.class,
            () ->
                service.change(
                    USER, "907314", OTHER_PIN, OTHER_PIN, IP, () -> authorized.set(true)));
    assertEquals("invalid", code(e));
    assertEquals(4, e.getDetails().get("attemptsRemaining"));
    assertTrue(authorized.get());
    assertEquals(1, credential.getFailedAttempts());
  }

  @Test
  void change_replacesTheHash_keepsHistory_andCancelsOpenPinChallenges() {
    final TransactionPinCredential credential = enrolled(PIN);
    final String oldHash = credential.getPinHash();
    final TransactionAuthorizationChallenge open = mock(TransactionAuthorizationChallenge.class);
    when(challengeRepository.findByUserAndStatusIn(eq(USER), anyList())).thenReturn(List.of(open));

    service.change(USER, PIN, OTHER_PIN, OTHER_PIN, IP, () -> {});

    assertTrue(hasher.matches(OTHER_PIN, BINDING, credential.getPinHash(), 1));
    assertEquals(1, history.size());
    assertEquals(oldHash, history.get(0).getPinHash());
    assertEquals(T0, credential.getChangedAt());
    verify(open).supersede();
    verify(grantRepository)
        .revokeIssued(
            USER,
            TransactionAuthorizationGrant.Status.ISSUED,
            TransactionAuthorizationGrant.Status.REVOKED);
    assertEquals(2L, credential.getCredentialVersion());
  }

  @Test
  void change_toTheSamePinIsRefused() {
    enrolled(PIN);
    final TransactionPinException e =
        assertThrows(
            TransactionPinException.class, () -> service.change(USER, PIN, PIN, PIN, IP, () -> {}));
    assertEquals("same.as.current", code(e));
  }

  @Test
  void change_backToARecentPinIsRefused() {
    enrolled(PIN);
    service.change(USER, PIN, OTHER_PIN, OTHER_PIN, IP, () -> {});
    final TransactionPinException e =
        assertThrows(
            TransactionPinException.class,
            () -> service.change(USER, OTHER_PIN, PIN, PIN, IP, () -> {}));
    assertEquals("reused", code(e));
  }

  @Test
  void change_historyIsTrimmedToItsSize() {
    enrolled(PIN);
    final String[] pins = {"530926", "907314", "418263", "736051", "295847"};
    String current = PIN;
    for (final String next : pins) {
      service.change(USER, current, next, next, IP, () -> {});
      current = next;
    }
    assertEquals(3, history.size());
  }

  // Recover -------------------------------------------------------------------------------------

  @Test
  void recover_clearsTheLock_andStartsThePostRecoveryRestriction() {
    final TransactionPinCredential credential = enrolled(PIN);
    for (int i = 0; i < 5; i++) {
      service.verify(USER, OTHER_PIN, 1L, IP);
    }
    assertTrue(credential.isLocked(now));
    final AtomicBoolean authorized = new AtomicBoolean();

    final var result = service.recover(USER, "907314", "907314", IP, () -> authorized.set(true));

    assertTrue(authorized.get());
    assertEquals("ACTIVE", result.status());
    assertFalse(credential.isLocked(now));
    assertEquals(T0, credential.getResetAt());
    assertEquals(
        Optional.of("recent.recovery"),
        service.additionalFactorReason(USER, StepUpAction.TPT_TRANSFER, BigDecimal.TEN));
    now = T0.plusHours(25);
    assertTrue(
        service.additionalFactorReason(USER, StepUpAction.TPT_TRANSFER, BigDecimal.TEN).isEmpty());
  }

  @Test
  void recover_cannotReuseTheCurrentPin() {
    enrolled(PIN);
    final TransactionPinException e =
        assertThrows(
            TransactionPinException.class, () -> service.recover(USER, PIN, PIN, IP, () -> {}));
    assertEquals("reused", code(e));
  }

  // Staff ---------------------------------------------------------------------------------------

  private String administer(final TransactionPinAdminCommand command) {
    final var result = service.administer(USER, command, 1L);
    return result.status() + (result.changed() ? "" : " unchanged");
  }

  @Test
  void staff_requireReset_voidsGrants_andOnlyRecoveryMakesThePinUsableAgain() {
    final TransactionPinCredential credential = enrolled(PIN);
    final long version = credential.getCredentialVersion();

    assertEquals("RESET_REQUIRED", administer(TransactionPinAdminCommand.REQUIRE_RESET));
    assertEquals("RESET_REQUIRED unchanged", administer(TransactionPinAdminCommand.REQUIRE_RESET));

    assertEquals(version + 1, credential.getCredentialVersion());
    verify(grantRepository).revokeIssued(eq(USER), any(), any());
    assertEquals(
        "reset.required",
        code(assertThrows(TransactionPinException.class, () -> service.requireUsable(USER))));
    assertEquals("ACTIVE", service.recover(USER, "907314", "907314", IP, () -> {}).status());
  }

  @Test
  void staff_disable_blocksRecovery_andEnableNeverBringsTheOldPinBack() {
    enrolled(PIN);
    assertEquals("DISABLED", administer(TransactionPinAdminCommand.DISABLE));
    assertEquals(
        "disabled",
        code(
            assertThrows(
                TransactionPinException.class,
                () -> service.recover(USER, "907314", "907314", IP, () -> {}))));
    assertEquals(
        "disabled",
        code(
            assertThrows(
                TransactionPinException.class,
                () -> administer(TransactionPinAdminCommand.REQUIRE_RESET))));

    assertEquals("RESET_REQUIRED", administer(TransactionPinAdminCommand.ENABLE));
    assertEquals(
        "reset.required",
        code(assertThrows(TransactionPinException.class, () -> service.requireUsable(USER))));
  }

  @Test
  void staff_enable_doesNothingToAPinThatIsNotDisabled() {
    final TransactionPinCredential credential = enrolled(PIN);
    assertEquals("ACTIVE unchanged", administer(TransactionPinAdminCommand.ENABLE));
    assertEquals(1L, credential.getCredentialVersion());
    verify(eventPublisher, never()).publishEvent(any(Object.class));
  }

  @Test
  void staff_cannotChangeAPinThatDoesNotExist() {
    when(credentialRepository.findByAppUserIdForUpdate(USER)).thenReturn(Optional.empty());
    assertEquals(
        "not.enrolled",
        code(
            assertThrows(
                TransactionPinException.class,
                () -> administer(TransactionPinAdminCommand.DISABLE))));
  }

  // Policy --------------------------------------------------------------------------------------

  @Test
  void additionalFactor_fromTheAmountThreshold() {
    enrolled(PIN);
    assertEquals(
        Optional.of("amount.threshold"),
        service.additionalFactorReason(USER, StepUpAction.TPT_TRANSFER, new BigDecimal("5000.00")));
    assertTrue(
        service
            .additionalFactorReason(USER, StepUpAction.TPT_TRANSFER, new BigDecimal("4999.99"))
            .isEmpty());
  }

  @Test
  void additionalFactor_fromTheDailyTotal_includingThisOperation_untilTheDayEnds() {
    when(settingsProvider.current())
        .thenReturn(pinSettings("additionalFactorDailyThreshold", "1000"));
    enrolled(PIN);
    assertTrue(reason(StepUpAction.TPT_TRANSFER, "600").isEmpty());
    service.recordAuthorizedAmount(USER, StepUpAction.TPT_TRANSFER, new BigDecimal("600"));

    assertTrue(reason(StepUpAction.SEND_REMITTANCE, "399.99").isEmpty());
    assertEquals(
        Optional.of("amount.daily.threshold"), reason(StepUpAction.SEND_REMITTANCE, "400"));
    assertEquals(0, new BigDecimal("600").compareTo(service.status(USER).dailyAmountAuthorized()));

    now = T0.toLocalDate().plusDays(1).atStartOfDay();
    assertTrue(reason(StepUpAction.SEND_REMITTANCE, "400").isEmpty());
    assertEquals(0, service.status(USER).dailyAmountAuthorized().signum());
  }

  @Test
  void dailyTotal_locksThePinRow_evenWhenTheSingleAmountAlreadyNeedsTheFactor() {
    when(settingsProvider.current())
        .thenReturn(pinSettings("additionalFactorDailyThreshold", "1000"));
    enrolled(PIN);

    assertEquals(Optional.of("amount.threshold"), reason(StepUpAction.TPT_TRANSFER, "5000"));

    verify(credentialRepository).findByAppUserIdForUpdate(USER);
  }

  @Test
  void dailyTotal_ignoresBeneficiaryLimitsAndMissingAmounts() {
    when(settingsProvider.current())
        .thenReturn(pinSettings("additionalFactorDailyThreshold", "1000"));
    final TransactionPinCredential credential = enrolled(PIN);

    service.recordAuthorizedAmount(USER, StepUpAction.ADD_BENEFICIARY, new BigDecimal("4000"));
    service.recordAuthorizedAmount(USER, StepUpAction.TPT_TRANSFER, null);

    assertEquals(0, credential.dailyAmountOn(T0.toLocalDate()).signum());
    assertTrue(reason(StepUpAction.ADD_BENEFICIARY, "4000").isEmpty());
  }

  @Test
  void dailyTotal_isNeitherKeptNorLocked_withoutADailyThreshold() {
    enrolled(PIN);

    service.recordAuthorizedAmount(USER, StepUpAction.TPT_TRANSFER, new BigDecimal("600"));

    assertTrue(reason(StepUpAction.TPT_TRANSFER, "600").isEmpty());
    verify(credentialRepository, never()).findByAppUserIdForUpdate(any());
    assertNull(service.status(USER).dailyAmountAuthorized());
  }

  private Optional<String> reason(final StepUpAction action, final String amount) {
    return service.additionalFactorReason(USER, action, new BigDecimal(amount));
  }

  @Test
  void protects_transfersAndPinManagement_onlyWhileStepUpAndPinAreOn() {
    assertTrue(service.protects(StepUpAction.TPT_TRANSFER));
    assertTrue(service.protects(StepUpAction.MANAGE_TRANSACTION_PIN));
    assertTrue(service.protects(StepUpAction.RESET_TRANSACTION_PIN));
    assertFalse(service.protects(StepUpAction.CHANGE_PASSWORD));
    assertTrue(service.requiresPin(StepUpAction.CONFIRM_TRANSFER));
    assertFalse(service.requiresPin(StepUpAction.MANAGE_TRANSACTION_PIN));

    when(stepUpSettingsProvider.current()).thenReturn(StepUpSettings.defaults());
    assertFalse(service.protects(StepUpAction.TPT_TRANSFER));
    assertFalse(service.requiresPin(StepUpAction.TPT_TRANSFER));
  }

  @Test
  void requireUsable_refusesLockedPin() {
    final TransactionPinCredential credential = enrolled(PIN);
    for (int i = 0; i < 5; i++) {
      service.verify(USER, OTHER_PIN, 1L, IP);
    }
    final TransactionPinException e =
        assertThrows(TransactionPinException.class, () -> service.requireUsable(USER));
    assertEquals("locked", code(e));
    assertEquals(429, e.getHttpStatus());
    assertTrue(((Long) e.getDetails().get("retryAfterSeconds")) > 0);
    assertTrue(credential.isLocked(now));
  }

  @Test
  void status_reportsPolicy_andNeverTheHash() {
    when(credentialRepository.findByAppUserId(USER)).thenReturn(Optional.empty());
    final TransactionPinStatusData notEnrolled = service.status(USER);
    assertEquals("NOT_ENROLLED", notEnrolled.status());
    assertNull(notEnrolled.attemptsRemaining());
    assertEquals(6, notEnrolled.pinLength());
    assertEquals(new BigDecimal("5000"), notEnrolled.additionalFactorThreshold());

    enrolled(PIN);
    final TransactionPinStatusData active = service.status(USER);
    assertEquals("ACTIVE", active.status());
    assertEquals(5, active.attemptsRemaining());
    assertFalse(active.toString().contains("argon2id"));
    verify(eventPublisher, never()).publishEvent(any(Object.class));
  }

  @Test
  void eventsNeverCarryThePin() {
    enrolled(PIN);
    service.verify(USER, OTHER_PIN, 1L, IP);
    final ArgumentCaptor<Object> events = ArgumentCaptor.forClass(Object.class);
    verify(eventPublisher, org.mockito.Mockito.atLeastOnce()).publishEvent(events.capture());
    for (final Object event : events.getAllValues()) {
      assertFalse(event.toString().contains(OTHER_PIN));
      assertFalse(event.toString().contains(PIN));
    }
    verify(credentialRepository, never()).findByAppUserId(anyLong());
  }

  @Test
  void authenticatorAlways_needsTheAppForAnyAmountAndForOperationsWithoutOne() {
    enrolled(PIN);
    when(settingsProvider.current()).thenReturn(pinSettings("authenticatorAlways", "true"));

    assertTrue(service.requiresAuthenticator());
    assertTrue(service.status(USER).authenticatorAlways());
    assertEquals(
        Optional.of("authenticator.required"),
        service.additionalFactorReason(USER, StepUpAction.TPT_TRANSFER, BigDecimal.ONE));
    assertEquals(
        Optional.of("authenticator.required"),
        service.additionalFactorReason(USER, StepUpAction.CHANGE_PASSWORD, null));
  }
}
