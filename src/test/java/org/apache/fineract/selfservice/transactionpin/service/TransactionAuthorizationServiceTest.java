/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.transactionpin.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.apache.fineract.infrastructure.core.util.TransactionDateUtil;
import org.apache.fineract.selfservice.account.service.HeldTransferAmountReader;
import org.apache.fineract.selfservice.stepup.domain.StepUpAction;
import org.apache.fineract.selfservice.stepup.exception.StepUpException;
import org.apache.fineract.selfservice.stepup.service.StepUpChallengeService;
import org.apache.fineract.selfservice.stepup.service.StepUpCrypto;
import org.apache.fineract.selfservice.stepup.service.StepUpPayloadHasher;
import org.apache.fineract.selfservice.transactionpin.data.TransactionAuthorizationChallengeData;
import org.apache.fineract.selfservice.transactionpin.data.TransactionAuthorizationResultData;
import org.apache.fineract.selfservice.transactionpin.data.TransactionAuthorizationStatusData;
import org.apache.fineract.selfservice.transactionpin.domain.TransactionAuthorizationChallenge;
import org.apache.fineract.selfservice.transactionpin.domain.TransactionAuthorizationChallengeRepository;
import org.apache.fineract.selfservice.transactionpin.domain.TransactionAuthorizationGrant;
import org.apache.fineract.selfservice.transactionpin.domain.TransactionAuthorizationGrantRepository;
import org.apache.fineract.selfservice.transactionpin.domain.TransactionAuthorizationStatus;
import org.apache.fineract.selfservice.transactionpin.exception.TransactionPinException;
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
class TransactionAuthorizationServiceTest {

  private static final Long USER = 7L;
  private static final String SESSION = StepUpCrypto.sha256Hex("session-token");
  private static final String IP = "10.0.0.9";
  private static final String PIN = "284719";
  private static final LocalDateTime T0 = LocalDateTime.of(2026, 12, 21, 12, 0, 0);
  private static final StepUpAction OP = StepUpAction.TPT_TRANSFER;

  @Mock private TransactionAuthorizationChallengeRepository challengeRepository;
  @Mock private TransactionAuthorizationGrantRepository grantRepository;
  @Mock private TransactionPinService pinService;
  @Mock private StepUpChallengeService stepUpChallengeService;
  @Mock private HeldTransferAmountReader heldTransferAmountReader;
  @Mock private TransactionDateUtil transactionDateUtil;
  @Mock private ApplicationEventPublisher eventPublisher;

  @Mock private StepUpCrypto crypto;
  private LocalDateTime now = T0;
  private TransactionAuthorizationService service;

  private static Map<String, String> payload(final String amount) {
    return Map.of(
        "fromAccountId", "1",
        "fromAccountType", "2",
        "toAccountId", "3",
        "toAccountType", "2",
        "transferAmount", amount);
  }

  private static String hashOf(final String amount) {
    return StepUpPayloadHasher.hash(OP, payload(amount));
  }

  @BeforeEach
  void setUp() {
    when(transactionDateUtil.getCurrentTenantLocalDateTime()).thenAnswer(i -> now);
    when(crypto.newGrantToken()).thenReturn("fresh-token-0123456789");
    when(pinService.requiresPin(OP)).thenReturn(true);
    when(pinService.settings())
        .thenReturn(TransactionPinSettings.fromProperties(Map.of("enabled", "true")));
    when(pinService.additionalFactorReason(any(), any(), any())).thenReturn(Optional.empty());
    when(pinService.currentCredentialVersion(USER)).thenReturn(Optional.of(3L));
    when(challengeRepository.saveAndFlush(any(TransactionAuthorizationChallenge.class)))
        .thenAnswer(i -> i.getArgument(0));
    when(challengeRepository.findByUserAndStatusIn(any(), anyCollection())).thenReturn(List.of());
    when(challengeRepository.countCreatedSince(any(), any())).thenReturn(0L);
    service =
        new TransactionAuthorizationService(
            challengeRepository,
            grantRepository,
            pinService,
            stepUpChallengeService,
            heldTransferAmountReader,
            crypto,
            transactionDateUtil,
            eventPublisher);
  }

  private TransactionAuthorizationChallenge open(final String amount) {
    final TransactionAuthorizationChallenge challenge =
        TransactionAuthorizationChallenge.issue(
            "pub-1",
            USER,
            SESSION,
            OP,
            hashOf(amount),
            new BigDecimal(amount),
            5,
            T0,
            T0.plusSeconds(120),
            IP,
            null);
    when(challengeRepository.findOwnedForUpdate("pub-1", USER, SESSION))
        .thenReturn(Optional.of(challenge));
    return challenge;
  }

  private static TransactionPinService.Verification accepted() {
    return new TransactionPinService.Verification(TransactionPinService.Outcome.ACCEPTED, 5, 0);
  }

  private static String code(final TransactionPinException e) {
    return e.getErrorCode().substring("error.msg.selfservice.transaction.".length());
  }

  // Create --------------------------------------------------------------------------------------

  @Test
  void createChallenge_isBoundToTheOperationAndAnswersWithTheTtl() {
    final TransactionAuthorizationChallengeData data =
        service.createChallenge(USER, SESSION, OP, payload("100"), Map.of(), IP);

    assertEquals("TPT_TRANSFER", data.operationType());
    assertEquals(List.of("TRANSACTION_PIN"), data.authorizationMethods());
    assertEquals(120, data.expiresIn());
    assertEquals("PENDING", data.status());
    final ArgumentCaptor<TransactionAuthorizationChallenge> saved =
        ArgumentCaptor.forClass(TransactionAuthorizationChallenge.class);
    verify(challengeRepository).saveAndFlush(saved.capture());
    assertEquals(hashOf("100"), saved.getValue().getPayloadHash());
    assertEquals(0, new BigDecimal("100").compareTo(saved.getValue().getAmount()));
    verify(pinService).requireUsable(USER);
  }

  @Test
  void createChallenge_keepsTheDetailsForDisplayButOutOfTheBinding() {
    final Map<String, String> details = new java.util.TreeMap<>();
    details.put("amount", "100.00");
    details.put("currency", "USD");

    final TransactionAuthorizationChallengeData data =
        service.createChallenge(USER, SESSION, OP, payload("100"), details, IP);

    assertEquals(details, data.details());
    final ArgumentCaptor<TransactionAuthorizationChallenge> saved =
        ArgumentCaptor.forClass(TransactionAuthorizationChallenge.class);
    verify(challengeRepository).saveAndFlush(saved.capture());
    assertEquals("{\"amount\":\"100.00\",\"currency\":\"USD\"}", saved.getValue().getDetailsJson());
    assertEquals(hashOf("100"), saved.getValue().getPayloadHash());
  }

  @Test
  void createChallenge_ofASecondSignature_carriesTheAmountOfTheHeldTransfer() {
    final StepUpAction approve = StepUpAction.APPROVE_SECOND_SIGNATURE;
    when(pinService.requiresPin(approve)).thenReturn(true);
    when(heldTransferAmountReader.amountFor(5L, USER)).thenReturn(Optional.of(BigDecimal.TEN));

    service.createChallenge(USER, SESSION, approve, Map.of("approvalId", "5"), Map.of(), IP);
    service.createChallenge(USER, SESSION, approve, Map.of("approvalId", "6"), Map.of(), IP);
    service.createChallenge(USER, SESSION, approve, Map.of("approvalId", "5.0"), Map.of(), IP);

    final ArgumentCaptor<TransactionAuthorizationChallenge> saved =
        ArgumentCaptor.forClass(TransactionAuthorizationChallenge.class);
    verify(challengeRepository, org.mockito.Mockito.times(3)).saveAndFlush(saved.capture());
    assertEquals(BigDecimal.TEN, saved.getAllValues().get(0).getAmount());
    assertNull(saved.getAllValues().get(1).getAmount());
    assertEquals(BigDecimal.TEN, saved.getAllValues().get(2).getAmount());
  }

  // Status --------------------------------------------------------------------------------------

  @Test
  void status_showsAnOpenChallengeWithTheTimeLeftAndItsDetails() {
    final TransactionAuthorizationChallenge challenge =
        TransactionAuthorizationChallenge.issue(
            "pub-9",
            USER,
            SESSION,
            OP,
            hashOf("5"),
            new BigDecimal("5"),
            5,
            T0,
            T0.plusSeconds(120),
            IP,
            "{\"reference\":\"quote-1\"}");
    when(challengeRepository.findOwned("pub-9", USER, SESSION)).thenReturn(Optional.of(challenge));

    final TransactionAuthorizationStatusData status = service.status("pub-9", USER, SESSION);

    assertEquals("PENDING", status.status());
    assertEquals(120, status.expiresIn());
    assertEquals(5, status.attemptsRemaining());
    assertNull(status.additionalFactorReason());
    assertEquals(Map.of("reference", "quote-1"), status.details());
  }

  @Test
  void status_reportsAnOpenChallengePastItsExpiryAsExpiredWithoutWritingIt() {
    final TransactionAuthorizationChallenge challenge =
        TransactionAuthorizationChallenge.issue(
            "pub-9",
            USER,
            SESSION,
            OP,
            "h",
            null,
            5,
            T0.minusSeconds(300),
            T0.minusSeconds(1),
            IP,
            null);
    when(challengeRepository.findOwned("pub-9", USER, SESSION)).thenReturn(Optional.of(challenge));

    final TransactionAuthorizationStatusData status = service.status("pub-9", USER, SESSION);

    assertEquals("EXPIRED", status.status());
    assertEquals(0, status.expiresIn());
    assertEquals(TransactionAuthorizationStatus.PENDING, challenge.getStatus());
    verify(challengeRepository, never()).saveAndFlush(any());
  }

  @Test
  void status_answersLikeAnInvalidChallengeForSomeoneElsesOrUnknownIds() {
    when(challengeRepository.findOwned("pub-9", USER, SESSION)).thenReturn(Optional.empty());

    final TransactionPinException ex =
        assertThrows(TransactionPinException.class, () -> service.status("pub-9", USER, SESSION));

    assertEquals("authorization.invalid", code(ex));
  }

  @Test
  void createChallenge_replacesAnOpenChallengeOfTheSameOperationOnly() {
    final TransactionAuthorizationChallenge sameOperation = open("10");
    final TransactionAuthorizationChallenge other =
        TransactionAuthorizationChallenge.issue(
            "pub-2", USER, SESSION, StepUpAction.CONFIRM_TRANSFER, "h", null, 5, T0, T0, IP, null);
    when(challengeRepository.findByUserAndStatusIn(any(), anyCollection()))
        .thenReturn(List.of(sameOperation, other));

    service.createChallenge(USER, SESSION, OP, payload("100"), Map.of(), IP);

    assertEquals(TransactionAuthorizationStatus.SUPERSEDED, sameOperation.getStatus());
    assertEquals(TransactionAuthorizationStatus.PENDING, other.getStatus());
  }

  @Test
  void createChallenge_refusesAnOperationThePinDoesNotProtect() {
    when(pinService.requiresPin(OP)).thenReturn(false);
    final TransactionPinException e =
        assertThrows(
            TransactionPinException.class,
            () -> service.createChallenge(USER, SESSION, OP, payload("1"), Map.of(), IP));
    assertEquals("authorization.not.required", code(e));
    verify(challengeRepository, never()).saveAndFlush(any());
  }

  @Test
  void createChallenge_isRateLimited() {
    when(challengeRepository.countCreatedSince(any(), any())).thenReturn(10L);
    final StepUpException e =
        assertThrows(
            StepUpException.class,
            () -> service.createChallenge(USER, SESSION, OP, payload("1"), Map.of(), IP));
    assertEquals(429, e.getHttpStatus());
  }

  // Verify --------------------------------------------------------------------------------------

  @Test
  void verify_correctPin_issuesASingleUseGrant_storingOnlyItsDigest() {
    final TransactionAuthorizationChallenge challenge = open("100");
    when(pinService.verify(eq(USER), eq(PIN), any(), eq(IP))).thenReturn(accepted());

    final TransactionAuthorizationResultData result =
        service.verify("pub-1", PIN, USER, SESSION, IP);

    assertEquals("AUTHORIZED", result.status());
    assertNotNull(result.authorizationToken());
    assertEquals(60, result.expiresIn());
    assertEquals(TransactionAuthorizationStatus.AUTHORIZED, challenge.getStatus());
    final ArgumentCaptor<TransactionAuthorizationGrant> grant =
        ArgumentCaptor.forClass(TransactionAuthorizationGrant.class);
    verify(grantRepository).save(grant.capture());
    assertEquals(3L, grant.getValue().getCredentialVersion());
    assertFalse(grant.getValue().isAdditionalFactorVerified());
    assertTrue(grant.getValue().isUsableFor(USER, SESSION, OP, hashOf("100"), T0.plusSeconds(10)));
    assertFalse(result.toString().contains(result.authorizationToken()));
  }

  @Test
  void verify_wrongPin_isForbiddenWithTheAttemptsLeft_andIssuesNothing() {
    open("100");
    when(pinService.verify(any(), any(), any(), any()))
        .thenReturn(
            new TransactionPinService.Verification(TransactionPinService.Outcome.REJECTED, 3, 0));

    final TransactionPinException e =
        assertThrows(
            TransactionPinException.class,
            () -> service.verify("pub-1", "000001", USER, SESSION, IP));

    assertEquals("pin.invalid", code(e));
    assertEquals(403, e.getHttpStatus());
    assertEquals(3, e.getDetails().get("attemptsRemaining"));
    verify(grantRepository, never()).save(any());
  }

  @Test
  void verify_theFailureThatLocksThePin_isA429() {
    open("100");
    when(pinService.verify(any(), any(), any(), any()))
        .thenReturn(
            new TransactionPinService.Verification(
                TransactionPinService.Outcome.REJECTED, 0, 1800));

    final TransactionPinException e =
        assertThrows(
            TransactionPinException.class,
            () -> service.verify("pub-1", "000001", USER, SESSION, IP));

    assertEquals("pin.locked", code(e));
    assertEquals(429, e.getHttpStatus());
  }

  @Test
  void verify_anAlreadyLockedPin_isNotChecked() {
    open("100");
    when(pinService.verify(any(), any(), any(), any()))
        .thenReturn(
            new TransactionPinService.Verification(TransactionPinService.Outcome.LOCKED, 0, 900));
    final TransactionPinException e =
        assertThrows(
            TransactionPinException.class, () -> service.verify("pub-1", PIN, USER, SESSION, IP));
    assertEquals("pin.locked", code(e));
    verify(grantRepository, never()).save(any());
  }

  @Test
  void verify_aChallengeOfAnotherUserOrSessionIsInvalid() {
    when(challengeRepository.findOwnedForUpdate(any(), any(), any())).thenReturn(Optional.empty());
    final TransactionPinException e =
        assertThrows(
            TransactionPinException.class, () -> service.verify("pub-1", PIN, 99L, SESSION, IP));
    assertEquals("authorization.invalid", code(e));
    verify(pinService, never()).verify(anyLong(), any(), any(), any());
  }

  @Test
  void verify_anExpiredChallenge_isExpired_andTheWrongPinIsNotCounted() {
    final TransactionAuthorizationChallenge challenge = open("100");
    now = T0.plusSeconds(121);

    final TransactionPinException e =
        assertThrows(
            TransactionPinException.class, () -> service.verify("pub-1", PIN, USER, SESSION, IP));

    assertEquals("authorization.expired", code(e));
    assertEquals(TransactionAuthorizationStatus.EXPIRED, challenge.getStatus());
    verify(pinService, never()).verify(anyLong(), any(), any(), any());
  }

  @Test
  void verify_aFinishedChallengeCannotBeVerifiedAgain() {
    final TransactionAuthorizationChallenge challenge = open("100");
    challenge.markAuthorized(T0);
    final TransactionPinException e =
        assertThrows(
            TransactionPinException.class, () -> service.verify("pub-1", PIN, USER, SESSION, IP));
    assertEquals("authorization.invalid", code(e));
  }

  // Additional factor ---------------------------------------------------------------------------

  @Test
  void verify_aboveTheThreshold_isPendingAndIssuesNoGrant() {
    final TransactionAuthorizationChallenge challenge = open("9000");
    when(pinService.verify(any(), any(), any(), any())).thenReturn(accepted());
    when(pinService.additionalFactorReason(eq(USER), eq(OP), any()))
        .thenReturn(Optional.of("amount.threshold"));

    final TransactionAuthorizationResultData result =
        service.verify("pub-1", PIN, USER, SESSION, IP);

    assertEquals("PENDING_ADDITIONAL_FACTOR", result.status());
    assertEquals("amount.threshold", result.additionalFactorReason());
    assertNull(result.authorizationToken());
    assertEquals(TransactionAuthorizationStatus.AWAITING_ADDITIONAL_FACTOR, challenge.getStatus());
    verify(grantRepository, never()).save(any());
  }

  @Test
  void additionalFactor_consumesAStepUpGrantForTheSameOperation_thenIssuesTheGrant() {
    final TransactionAuthorizationChallenge challenge = open("9000");
    challenge.markAwaitingAdditionalFactor("amount.threshold", T0, T0.plusSeconds(120));

    final TransactionAuthorizationResultData result =
        service.completeAdditionalFactor("pub-1", "sms-grant", USER, SESSION, IP);

    assertEquals("AUTHORIZED", result.status());
    verify(stepUpChallengeService).consumeGrant("sms-grant", USER, SESSION, OP, hashOf("9000"), IP);
    final ArgumentCaptor<TransactionAuthorizationGrant> grant =
        ArgumentCaptor.forClass(TransactionAuthorizationGrant.class);
    verify(grantRepository).save(grant.capture());
    assertTrue(grant.getValue().isAdditionalFactorVerified());
  }

  @Test
  void additionalFactor_isRefusedBeforeThePinWasVerified() {
    open("9000");
    final TransactionPinException e =
        assertThrows(
            TransactionPinException.class,
            () -> service.completeAdditionalFactor("pub-1", "sms-grant", USER, SESSION, IP));
    assertEquals("authorization.invalid", code(e));
    verify(stepUpChallengeService, never()).consumeGrant(any(), any(), any(), any(), any(), any());
  }

  // Consume -------------------------------------------------------------------------------------

  private TransactionAuthorizationGrant liveGrant(final boolean factorVerified) {
    final TransactionAuthorizationChallenge challenge = open("100");
    final TransactionAuthorizationGrant grant =
        TransactionAuthorizationGrant.issue(
            challenge, StepUpCrypto.sha256Hex("tok"), 3L, factorVerified, T0, T0.plusSeconds(60));
    when(grantRepository.findByGrantHash(StepUpCrypto.sha256Hex("tok")))
        .thenReturn(Optional.of(grant));
    return grant;
  }

  private void consumeSucceeds(final boolean succeeds) {
    when(grantRepository.consume(any(), any(), any(), any(), any(), anyLong(), any(), any(), any()))
        .thenReturn(succeeds ? 1 : 0);
  }

  private void consume(final String amountInRequest) {
    service.consume(
        "tok", USER, SESSION, OP, hashOf(amountInRequest), new BigDecimal(amountInRequest), IP);
  }

  @Test
  void consume_theGrantOfThisExactOperation_succeeds() {
    liveGrant(false);
    consumeSucceeds(true);
    consume("100");
    verify(pinService).recordAuthorizedAmount(USER, OP, new BigDecimal("100"));
    verify(grantRepository)
        .consume(
            eq(StepUpCrypto.sha256Hex("tok")),
            eq(USER),
            eq(SESSION),
            eq(OP),
            eq(hashOf("100")),
            eq(3L),
            eq(TransactionAuthorizationGrant.Status.ISSUED),
            eq(TransactionAuthorizationGrant.Status.CONSUMED),
            any());
  }

  @Test
  void consume_modifiedParameters_areRejectedAsAMismatch() {
    liveGrant(false);
    consumeSucceeds(false);
    final TransactionPinException e =
        assertThrows(TransactionPinException.class, () -> consume("101"));
    assertEquals("authorization.operation.mismatch", code(e));
    verify(pinService, never()).recordAuthorizedAmount(any(), any(), any());
  }

  @Test
  void consume_anUnknownToken_isInvalid() {
    when(grantRepository.findByGrantHash(any())).thenReturn(Optional.empty());
    consumeSucceeds(false);
    final TransactionPinException e =
        assertThrows(TransactionPinException.class, () -> consume("100"));
    assertEquals("authorization.invalid", code(e));
  }

  @Test
  void consume_aReplayedToken_isAConflict() {
    final TransactionAuthorizationGrant used = mock(TransactionAuthorizationGrant.class);
    when(used.getAppUserId()).thenReturn(USER);
    when(used.getSessionHash()).thenReturn(SESSION);
    when(used.getStatus()).thenReturn(TransactionAuthorizationGrant.Status.CONSUMED);
    when(grantRepository.findByGrantHash(any())).thenReturn(Optional.of(used));
    consumeSucceeds(false);
    final TransactionPinException e =
        assertThrows(TransactionPinException.class, () -> consume("100"));
    assertEquals("authorization.consumed", code(e));
    assertEquals(409, e.getHttpStatus());
  }

  @Test
  void consume_anExpiredGrant_isExpired() {
    liveGrant(false);
    consumeSucceeds(false);
    now = T0.plusSeconds(61);
    final TransactionPinException e =
        assertThrows(TransactionPinException.class, () -> consume("100"));
    assertEquals("authorization.expired", code(e));
  }

  @Test
  void consume_aGrantOfAnotherUser_isInvalid_notAMismatch() {
    liveGrant(false);
    consumeSucceeds(false);
    final TransactionPinException e =
        assertThrows(
            TransactionPinException.class,
            () -> service.consume("tok", 99L, SESSION, OP, hashOf("100"), BigDecimal.TEN, IP));
    assertEquals("authorization.invalid", code(e));
  }

  @Test
  void consume_afterThePinChanged_isInvalid() {
    liveGrant(false);
    consumeSucceeds(false);
    when(pinService.currentCredentialVersion(USER)).thenReturn(Optional.of(4L));
    final TransactionPinException e =
        assertThrows(TransactionPinException.class, () -> consume("100"));
    assertEquals("authorization.invalid", code(e));
  }

  @Test
  void consume_whenTheRealAmountNeedsAFactorTheGrantNeverGot_isRefusedAndNotConsumed() {
    liveGrant(false);
    when(pinService.additionalFactorReason(eq(USER), eq(OP), any()))
        .thenReturn(Optional.of("amount.threshold"));
    consumeSucceeds(true);

    final TransactionPinException e =
        assertThrows(TransactionPinException.class, () -> consume("100"));

    assertEquals("authorization.additional.factor.required", code(e));
    verify(grantRepository, never())
        .consume(any(), any(), any(), any(), any(), anyLong(), any(), any(), any());
  }

  @Test
  void consume_withTheFactorAlreadyVerified_succeeds() {
    liveGrant(true);
    when(pinService.additionalFactorReason(eq(USER), eq(OP), any()))
        .thenReturn(Optional.of("amount.threshold"));
    consumeSucceeds(true);
    consume("100");
  }

  // PIN + authenticator on every operation ------------------------------------------------------

  private void authenticatorAlways() {
    when(pinService.settings())
        .thenReturn(
            TransactionPinSettings.fromProperties(
                Map.of("enabled", "true", "authenticatorAlways", "true")));
  }

  @Test
  void authenticatorAlways_withoutTheApp_refusesBeforeAskingForThePin() {
    authenticatorAlways();
    doThrow(StepUpException.totpNotEnrolled())
        .when(stepUpChallengeService)
        .requireAuthenticator(USER);

    final StepUpException e =
        assertThrows(
            StepUpException.class,
            () -> service.createChallenge(USER, SESSION, OP, payload("10"), Map.of(), IP));

    assertEquals("error.msg.selfservice.stepup.totp.not.enrolled", e.getErrorCode());
    verify(challengeRepository, never()).saveAndFlush(any());
  }

  @Test
  void authenticatorAlways_doesNotAcceptAnSmsGrant() {
    authenticatorAlways();
    open("10").markAwaitingAdditionalFactor("authenticator.required", T0, T0.plusSeconds(120));
    doThrow(StepUpException.invalid())
        .when(stepUpChallengeService)
        .requireAuthenticatorGrant("sms-grant");

    assertThrows(
        StepUpException.class,
        () -> service.completeAdditionalFactor("pub-1", "sms-grant", USER, SESSION, IP));

    verify(stepUpChallengeService, never()).consumeGrant(any(), any(), any(), any(), any(), any());
    verify(grantRepository, never()).save(any());
  }
}
