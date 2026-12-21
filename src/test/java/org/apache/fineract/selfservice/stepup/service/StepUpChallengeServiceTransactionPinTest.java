/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.stepup.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import org.apache.fineract.infrastructure.core.util.TransactionDateUtil;
import org.apache.fineract.selfservice.stepup.data.StepUpChallengeData;
import org.apache.fineract.selfservice.stepup.data.StepUpGrantData;
import org.apache.fineract.selfservice.stepup.domain.StepUpAction;
import org.apache.fineract.selfservice.stepup.domain.StepUpChallenge;
import org.apache.fineract.selfservice.stepup.domain.StepUpChallengeRepository;
import org.apache.fineract.selfservice.stepup.domain.StepUpChannel;
import org.apache.fineract.selfservice.stepup.domain.StepUpStatus;
import org.apache.fineract.selfservice.stepup.exception.StepUpException;
import org.apache.fineract.selfservice.stepup.totp.TotpService;
import org.apache.fineract.selfservice.transactionpin.exception.TransactionPinException;
import org.apache.fineract.selfservice.transactionpin.service.TransactionPinService;
import org.apache.fineract.selfservice.transactionpin.service.TransactionPinSettings;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.context.ApplicationEventPublisher;

/** PIN challenges: created only for PIN-protected operations, verified by the PIN service. */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class StepUpChallengeServiceTransactionPinTest {

  private static final String SECRET = "unit-test-secret-unit-test-secret-1234";
  private static final Long USER = 7L;
  private static final String SESSION = StepUpCrypto.sha256Hex("session-token");
  private static final LocalDateTime T0 = LocalDateTime.of(2026, 12, 21, 12, 0, 0);

  @Mock private StepUpChallengeRepository repository;
  @Mock private StepUpSettingsProvider settingsProvider;
  @Mock private TotpService totpService;
  @Mock private StepUpDeliveryChannel smsChannel;
  @Mock private StepUpDeliveryChannel emailChannel;
  @Mock private TransactionDateUtil transactionDateUtil;
  @Mock private ApplicationEventPublisher eventPublisher;
  @Mock private TransactionPinService transactionPinService;

  private final StepUpCrypto crypto = new StepUpCrypto(SECRET, new SecureRandom());
  private final StepUpContact contact =
      new StepUpContact(USER, "ana", "Ana", "Perez", "ana@example.com", "5519500324");

  private StepUpChallengeService service;

  private static Map<String, String> tptPayload() {
    return Map.of(
        "fromAccountId", "1",
        "fromAccountType", "2",
        "toAccountId", "2",
        "toAccountType", "2",
        "transferAmount", "100");
  }

  @BeforeEach
  void setUp() {
    when(transactionDateUtil.getCurrentTenantLocalDateTime()).thenReturn(T0);
    // Step-up on, transfers NOT in its own list: only the PIN protects them.
    when(settingsProvider.current())
        .thenReturn(
            StepUpSettings.fromProperties(
                Map.of("enabled", "true", "protectedActions", "CHANGE_PASSWORD")));
    when(smsChannel.channel()).thenReturn(StepUpChannel.SMS);
    when(emailChannel.channel()).thenReturn(StepUpChannel.EMAIL);
    when(repository.saveAndFlush(any(StepUpChallenge.class))).thenAnswer(i -> i.getArgument(0));
    when(repository.findByUserActionAndStatusIn(any(), any(), anyList())).thenReturn(List.of());
    when(repository.findActiveLockouts(any(), any(), any(), any())).thenReturn(List.of());
    when(repository.countCreatedSince(any(), any())).thenReturn(0L);
    when(transactionPinService.protects(StepUpAction.TPT_TRANSFER)).thenReturn(true);
    when(transactionPinService.requiresPin(StepUpAction.TPT_TRANSFER)).thenReturn(true);
    when(transactionPinService.protects(StepUpAction.MANAGE_TRANSACTION_PIN)).thenReturn(true);
    when(transactionPinService.settings())
        .thenReturn(TransactionPinSettings.fromProperties(Map.of("enabled", "true")));
    service =
        new StepUpChallengeService(
            repository,
            settingsProvider,
            crypto,
            totpService,
            List.of(smsChannel, emailChannel),
            transactionDateUtil,
            eventPublisher,
            transactionPinService);
  }

  private StepUpChallenge pendingPinChallenge() {
    final StepUpChallenge challenge =
        StepUpChallenge.issue(
            USER,
            SESSION,
            StepUpAction.TPT_TRANSFER,
            StepUpPayloadHasher.hash(StepUpAction.TPT_TRANSFER, tptPayload()),
            StepUpChannel.TRANSACTION_PIN,
            null,
            null,
            5,
            T0,
            T0.plusSeconds(120),
            "10.0.0.1");
    when(repository.findOwnedForUpdate(eq(99L), eq(USER), eq(SESSION)))
        .thenReturn(Optional.of(challenge));
    return challenge;
  }

  @Test
  void createsAPinChallenge_withThePinPolicyTtl_andSendsNothing() {
    final StepUpChallengeData data =
        service.createChallenge(
            contact,
            SESSION,
            StepUpAction.TPT_TRANSFER,
            StepUpChannel.TRANSACTION_PIN,
            tptPayload(),
            Locale.US,
            "10.0.0.1");

    assertNotNull(data);
    verify(transactionPinService).requireUsable(USER);
    verify(smsChannel, never()).deliver(any(), any(), any(), anyInt(), any(), any());
    verify(emailChannel, never()).deliver(any(), any(), any(), anyInt(), any(), any());
  }

  @Test
  void aPinChallengeIsRefusedWhenThePinCannotBeUsed() {
    doThrow(TransactionPinException.notEnrolled()).when(transactionPinService).requireUsable(USER);
    final TransactionPinException ex =
        assertThrows(
            TransactionPinException.class,
            () ->
                service.createChallenge(
                    contact,
                    SESSION,
                    StepUpAction.TPT_TRANSFER,
                    StepUpChannel.TRANSACTION_PIN,
                    tptPayload(),
                    Locale.US,
                    "10.0.0.1"));
    assertEquals("error.msg.selfservice.transaction.pin.not.enrolled", ex.getErrorCode());
  }

  @Test
  void thePinCanNeverAuthoriseItsOwnManagement() {
    final StepUpException ex =
        assertThrows(
            StepUpException.class,
            () ->
                service.createChallenge(
                    contact,
                    SESSION,
                    StepUpAction.MANAGE_TRANSACTION_PIN,
                    StepUpChannel.TRANSACTION_PIN,
                    Map.of(),
                    Locale.US,
                    "10.0.0.1"));
    assertEquals("error.msg.selfservice.stepup.channel.unavailable", ex.getErrorCode());
  }

  @Test
  void correctPin_issuesAShortLivedGrant() {
    final StepUpChallenge challenge = pendingPinChallenge();
    when(transactionPinService.verify(eq(USER), eq("284719"), any(), any()))
        .thenReturn(
            new TransactionPinService.Verification(TransactionPinService.Outcome.ACCEPTED, 5, 0));

    final StepUpGrantData grant =
        service.verify(99L, null, null, "284719", USER, SESSION, "10.0.0.1");

    assertNotNull(grant.stepUpToken());
    assertEquals(StepUpStatus.VERIFIED, challenge.getStatus());
    assertEquals(T0.plusSeconds(60), challenge.getGrantExpiresAt());
  }

  @Test
  void wrongPin_isAForbiddenWithTheAttemptsLeft() {
    pendingPinChallenge();
    when(transactionPinService.verify(eq(USER), eq("000001"), any(), any()))
        .thenReturn(
            new TransactionPinService.Verification(TransactionPinService.Outcome.REJECTED, 3, 0));

    final TransactionPinException ex =
        assertThrows(
            TransactionPinException.class,
            () -> service.verify(99L, null, null, "000001", USER, SESSION, "10.0.0.1"));

    assertEquals("error.msg.selfservice.transaction.pin.invalid", ex.getErrorCode());
    assertEquals(403, ex.getHttpStatus());
    assertEquals(3, ex.getDetails().get("attemptsRemaining"));
  }

  @Test
  void theFailureThatReachesTheLimit_isA429() {
    pendingPinChallenge();
    when(transactionPinService.verify(eq(USER), any(), any(), any()))
        .thenReturn(
            new TransactionPinService.Verification(
                TransactionPinService.Outcome.REJECTED, 0, 1800));

    final TransactionPinException ex =
        assertThrows(
            TransactionPinException.class,
            () -> service.verify(99L, null, null, "000001", USER, SESSION, "10.0.0.1"));

    assertEquals("error.msg.selfservice.transaction.pin.locked", ex.getErrorCode());
    assertEquals(429, ex.getHttpStatus());
  }

  @Test
  void anOtpSentToAPinChallengeIsCheckedAsAWrongPin() {
    pendingPinChallenge();
    when(transactionPinService.verify(eq(USER), isNull(), any(), any()))
        .thenReturn(
            new TransactionPinService.Verification(TransactionPinService.Outcome.REJECTED, 4, 0));

    assertThrows(
        TransactionPinException.class,
        () -> service.verify(99L, "123456", null, null, USER, SESSION, "10.0.0.1"));
    verify(transactionPinService).verify(eq(USER), isNull(), any(), any());
  }

  @Test
  void thePinCannotBeResent() {
    pendingPinChallenge();
    final StepUpException ex =
        assertThrows(
            StepUpException.class,
            () -> service.resend(99L, contact, SESSION, Locale.US, "10.0.0.1"));
    assertEquals("error.msg.selfservice.stepup.resend.unsupported", ex.getErrorCode());
  }
}
