/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.shareholder.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.when;

import com.google.gson.JsonObject;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.apache.fineract.infrastructure.core.util.TransactionDateUtil;
import org.apache.fineract.selfservice.client.kyc.SelfClientDocumentStore;
import org.apache.fineract.selfservice.shareholder.domain.DeclaredShareholder;
import org.apache.fineract.selfservice.shareholder.domain.Shareholder.Status;
import org.apache.fineract.selfservice.shareholder.exception.ShareholderException;
import org.apache.fineract.selfservice.shareholder.service.ShareholderReviewService.Command;
import org.apache.fineract.selfservice.shareholder.service.ShareholderReviewService.Details;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** Two requests at once: the one that waits has to see what the first one did. */
class ShareholderConcurrencyIntegrationTest {

  private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 26, 10, 0);
  private static final Details NOTHING = new Details(null, null, null, null);

  private ShareholderRepository repository;
  private ShareholderRepository atTheLock;
  private TransactionTemplate transaction;
  private ShareholderReviewService review;
  private ShareholderVerificationService verification;
  private Long id;

  private void setUp(final boolean mariaDb) throws Exception {
    final JdbcTemplate jdbc = ShareholderTestDatabase.prepare(mariaDb);
    repository = new ShareholderRepository(jdbc);
    atTheLock = spy(repository);
    transaction = new TransactionTemplate(new DataSourceTransactionManager(jdbc.getDataSource()));
    final var dates = mock(TransactionDateUtil.class);
    when(dates.getCurrentTenantLocalDateTime()).thenReturn(NOW);
    final var settings = mock(ShareholderSettingsProvider.class);
    when(settings.current())
        .thenReturn(
            ShareholderSettings.fromProperties(
                Map.of(
                    "enabled", "true",
                    "portalUrl", "https://portal.example.org/",
                    "institutionName", "Banco de Prueba")));
    review =
        new ShareholderReviewService(
            repository, mock(ShareholderInvitationService.class), dates, transaction);
    verification =
        new ShareholderVerificationService(
            atTheLock,
            settings,
            mock(SelfClientDocumentStore.class),
            mock(AuditUserRunner.class),
            dates,
            transaction);
    repository.insert(
        10L,
        "ACC-1",
        new DeclaredShareholder(
            "ANA PRUEBA", new BigDecimal("30"), "5500001234", "ana@example.org"),
        NOW);
    id = jdbc.queryForObject("SELECT id FROM m_selfservice_shareholder", Long.class);
    jdbc.update("UPDATE m_selfservice_shareholder SET invite_status = 'SENT'");
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void theSecondDecisionDoesNotReplaceTheFirst(final boolean mariaDb) throws Exception {
    setUp(mariaDb);
    repository.markSubmitted(id, "{}", NOW);

    final String second =
        whileLocked(
            () -> repository.decide(id, Status.APPROVED, 5L, null, null, NOW),
            () -> review.run("ACC-1", ".", Command.REJECT, 6L, NOTHING));

    assertThat(second).isEqualTo("bad_state");
    assertThat(repository.findById(id).orElseThrow().status()).isEqualTo(Status.APPROVED);
    assertThat(repository.actions(id)).isEmpty();
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void theRightDigitsDoNotOpenALinkThatWasJustBlocked(final boolean mariaDb) throws Exception {
    setUp(mariaDb);
    final String token = ShareholderTokens.next();
    final LocalDateTime utc = LocalDateTime.now(ZoneOffset.UTC);
    repository.inviteAgain(id, "ana@example.org", utc.minusMinutes(1));
    repository.claimInvitation(
        id, ShareholderTokens.hash(token), utc.plusDays(7), utc, utc.plusMinutes(2));
    for (int i = 0; i < 4; i++) {
      repository.addPhoneFailure(id);
    }
    final JsonObject consents = new JsonObject();
    consents.addProperty("privacy", true);
    consents.addProperty("financial", true);
    consents.addProperty("noticeVersion", ShareholderSettings.NOTICE_VERSION);

    final String second =
        whileLocked(
            () -> repository.addPhoneFailure(id),
            () -> verification.open(token, "1234", consents, "127.0.0.1"));

    assertThat(second).isEqualTo("link_blocked");
    assertThat(repository.findById(id).orElseThrow().phoneFailures()).isEqualTo(5);
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void aSessionThatStaffJustClosedChangesNothing(final boolean mariaDb) throws Exception {
    setUp(mariaDb);
    final String session = ShareholderTokens.next();
    final LocalDateTime utc = LocalDateTime.now(ZoneOffset.UTC);
    repository.openSession(id, ShareholderTokens.hash(session), utc.plusMinutes(15), "{}");
    final JsonObject profile = new JsonObject();
    profile.addProperty("ocupacion", "empresario");
    profile.addProperty("detalleOcupacion", "Comercio");
    profile.addProperty("origenRecursos", "negocio");
    profile.addProperty("cuentaPropia", true);
    profile.addProperty("pep", false);

    // staff send another link after the session was read and before the row is locked
    doAnswer(
            call -> {
              CompletableFuture.runAsync(
                      () -> repository.inviteAgain(id, "ana.new@example.org", utc))
                  .join();
              return call.callRealMethod();
            })
        .when(atTheLock)
        .lock(id);

    assertThatThrownBy(() -> verification.saveSection(session, "perfil", profile))
        .isInstanceOfSatisfying(
            ShareholderException.class,
            error -> assertThat(error.getCode()).isEqualTo("session_expired"));
    assertThat(repository.findById(id).orElseThrow().data()).isNull();
  }

  /**
   * Runs {@code second} while another transaction has the row, which then does {@code first}.
   *
   * @return the code of the error of {@code second}, {@code null} without one
   */
  private String whileLocked(final Runnable first, final Runnable second) throws Exception {
    final CompletableFuture<String> result =
        transaction.execute(
            status -> {
              repository.lock(id);
              final CompletableFuture<String> waiting =
                  CompletableFuture.supplyAsync(
                      () -> {
                        try {
                          second.run();
                          return null;
                        } catch (ShareholderException e) {
                          return e.getCode();
                        }
                      });
              try {
                Thread.sleep(1500); // until it waits for the row
              } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
              }
              assertThat(waiting).as("waits for the row").isNotDone();
              first.run();
              return waiting;
            });
    return result.get(30, TimeUnit.SECONDS);
  }
}
