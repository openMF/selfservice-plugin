/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.shareholder.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Random;
import org.apache.fineract.selfservice.shareholder.domain.DeclaredShareholder;
import org.apache.fineract.selfservice.shareholder.domain.Shareholder;
import org.apache.fineract.selfservice.shareholder.domain.Shareholder.Status;
import org.apache.fineract.selfservice.shareholder.domain.ShareholderDocumentKind;
import org.apache.fineract.selfservice.shareholder.service.ShareholderRepository.StaffAction;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.jdbc.core.JdbcTemplate;

/** Runs changelog 113 and every query of the repository on PostgreSQL and MariaDB. */
class ShareholderRepositoryIntegrationTest {

  private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 26, 10, 0);
  private static final LocalDateTime EXPIRES = NOW.plusDays(7);
  private static final String HEAD = ".";
  private static final String NORTH = ".2.";
  private static final String SOUTH = ".3.";

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void followsAShareholderFromTheEnrolmentToTheDecision(boolean mariaDb) throws Exception {
    final var jdbc = ShareholderTestDatabase.prepare(mariaDb);
    final var repository = new ShareholderRepository(jdbc);
    repository.insertOwnership(10L, false, NOW);
    repository.insert(10L, "ACC-1", declared("25", "ana@example.org"), NOW);
    assertThat(repository.findNoMajorShareholders(10L)).contains(false);
    assertThat(repository.findNoMajorShareholders(11L)).isEmpty();

    // nobody is invited before the representative is active
    repository.releaseActivated(NOW);
    assertThat(repository.dueInvitations(NOW, 50)).isEmpty();
    jdbc.update("UPDATE m_appselfservice_user SET enabled = ? WHERE id = 1", true);
    repository.releaseActivated(NOW);
    final List<Long> due = repository.dueInvitations(NOW, 50);
    assertThat(due).hasSize(1);
    final Long id = due.get(0);

    // of two nodes only one gets the invitation, and a failure is tried again later
    assertThat(repository.claimInvitation(id, "t1", EXPIRES, NOW, NOW.plusMinutes(1))).contains(1);
    assertThat(repository.claimInvitation(id, "t2", EXPIRES, NOW, NOW.plusMinutes(1))).isEmpty();
    repository.markInviteError(id, "t1", "refused", NOW.plusMinutes(5), false);
    assertThat(repository.dueInvitations(NOW.plusMinutes(4), 50)).isEmpty();
    final LocalDateTime later = NOW.plusMinutes(5);
    assertThat(repository.claimInvitation(id, "t3", EXPIRES, later, later.plusMinutes(1)))
        .contains(2);
    repository.markInvited(id, "t3", NOW);
    assertThat(repository.findByTokenHash("t1")).isEmpty();
    assertThat(repository.findByTokenHash("t3")).isPresent();
    repository.releaseActivated(later);
    assertThat(repository.dueInvitations(NOW.plusDays(1), 50)).isEmpty();

    // the session of the person
    repository.addPhoneFailure(id);
    assertThat(repository.findById(id).orElseThrow().phoneFailures()).isEqualTo(1);
    assertThat(repository.findConsents(id)).isEmpty();
    repository.openSession(id, "s1", NOW.plusMinutes(15), "{\"privacy\":true}");
    assertThat(repository.findConsents(id)).contains("{\"privacy\":true}");
    assertThat(repository.findBySession("s1", NOW.plusMinutes(15))).isEmpty();
    assertThat(repository.findBySession("s1", NOW.plusMinutes(14)))
        .hasValueSatisfying(found -> assertThat(found.status()).isEqualTo(Status.IN_PROGRESS));

    // the largest file goes in and comes out as it was; what is not sent is deleted
    final byte[] largest = new byte[ShareholderDocumentKind.MAX_BYTES];
    new Random(1).nextBytes(largest); // like a photo: MariaDB escapes some of the bytes
    repository.putDocument(id, ShareholderDocumentKind.ID_FRONT, "image/png", new byte[] {1});
    repository.putDocument(id, ShareholderDocumentKind.ID_FRONT, "image/jpeg", largest);
    repository.putDocument(id, ShareholderDocumentKind.PASSPORT, "image/png", new byte[] {2});
    final var documents = repository.documents(id);
    assertThat(documents).hasSize(2);
    assertThat(documents.get(0).size()).isEqualTo(largest.length);
    assertThat(repository.content(documents.get(0).id())).isEqualTo(largest);
    repository.moveDocument(documents.get(0).id(), 77L);
    repository.removeUnsentDocuments(id);
    assertThat(repository.documents(id))
        .singleElement()
        .satisfies(document -> assertThat(document.documentId()).isEqualTo(77L));
    assertThat(count(jdbc, "m_selfservice_shareholder_document WHERE content IS NOT NULL"))
        .isZero();

    // staff
    repository.saveData(id, "{}");
    repository.markSubmitted(id, "{}", NOW);
    repository.decide(id, Status.IN_PROGRESS, 5L, null, "La foto no se lee", NOW);
    repository.insertAction(id, new StaffAction("RETURN", 5L, NOW, null, "La foto no se lee"));
    repository.inviteAgain(id, "ana.new@example.org", NOW);
    repository.insertAction(id, new StaffAction("RESEND", 6L, NOW, "ana@example.org", null));
    assertThat(repository.findByTokenHash("t3")).isEmpty();
    assertThat(repository.findBySession("s1", NOW)).isEmpty();
    assertThat(repository.actions(id))
        .containsExactly(
            new StaffAction("RETURN", 5L, NOW, null, "La foto no se lee"),
            new StaffAction("RESEND", 6L, NOW, "ana@example.org", null));
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void staffOnlySeeTheCompaniesOfTheirOffices(boolean mariaDb) throws Exception {
    final var repository = new ShareholderRepository(ShareholderTestDatabase.prepare(mariaDb));
    repository.insert(10L, "ACC-1", declared("50.5", "ana@example.org"), NOW);

    for (final String allowed : List.of(HEAD, NORTH)) {
      assertThat(repository.isVisible(10L, allowed)).isTrue();
      assertThat(repository.findByFolio("ACC-1", allowed)).isPresent();
      assertThat(repository.findByStatus(Status.DECLARED, allowed, 50, 0))
          .extracting(Shareholder::percentage)
          .containsExactly(new BigDecimal("50.50"));
    }
    assertThat(repository.isVisible(10L, SOUTH)).isFalse();
    assertThat(repository.findByFolio("ACC-1", SOUTH)).isEmpty();
    assertThat(repository.findByStatus(Status.DECLARED, SOUTH, 50, 0)).isEmpty();
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void deletesOnlyWhatWasNeverSent(boolean mariaDb) throws Exception {
    final var jdbc = ShareholderTestDatabase.prepare(mariaDb);
    final var repository = new ShareholderRepository(jdbc);
    final Long abandoned = started(jdbc, repository, "ACC-1");
    final Long submitted = started(jdbc, repository, "ACC-2");
    final Long returned = started(jdbc, repository, "ACC-3");
    for (final Long sent : List.of(submitted, returned)) {
      repository.moveDocument(repository.documents(sent).get(0).id(), 77L);
      repository.markSubmitted(sent, "{}", NOW);
    }
    repository.decide(returned, Status.IN_PROGRESS, 5L, null, "x", NOW);
    repository.putDocument(returned, ShareholderDocumentKind.PASSPORT, "image/png", new byte[] {1});

    assertThat(repository.purgeAbandoned(EXPIRES)).isZero();
    assertThat(repository.documents(returned)).hasSize(2);
    assertThat(repository.purgeAbandoned(EXPIRES.plusSeconds(1))).isEqualTo(1);
    assertThat(repository.purgeAbandoned(EXPIRES.plusSeconds(1))).isZero();

    assertThat(repository.findById(abandoned).orElseThrow().data()).isNull();
    assertThat(repository.findConsents(abandoned)).isEmpty();
    assertThat(repository.documents(abandoned)).isEmpty();
    for (final Long kept : List.of(submitted, returned)) {
      assertThat(repository.findById(kept).orElseThrow().data()).isEqualTo("{\"a\":1}");
      assertThat(repository.findConsents(kept)).isPresent();
      assertThat(repository.documents(kept))
          .extracting(ShareholderRepository.StoredDocument::documentId)
          .containsExactly(77L);
    }

    // the consents of what was sent do not change when the link is opened again
    repository.openSession(submitted, "later", NOW, "{\"later\":true}");
    assertThat(repository.findConsents(submitted)).contains("{}");
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void startsSwitchedOffAndGivesNobodyThePermissions(boolean mariaDb) throws Exception {
    final var jdbc = ShareholderTestDatabase.prepare(mariaDb); // the changelog ran twice

    assertThat(
            jdbc.queryForObject(
                "SELECT value FROM c_external_service_properties WHERE name = 'enabled'",
                String.class))
        .isEqualTo("false");
    assertThat(count(jdbc, "c_external_service_properties")).isEqualTo(6);
    assertThat(count(jdbc, "m_permission")).isEqualTo(3);
    assertThat(count(jdbc, "m_role_permission")).isZero();
  }

  private static Long started(JdbcTemplate jdbc, ShareholderRepository repository, String folio) {
    repository.insert(10L, folio, declared("25", "ana@example.org"), NOW);
    final Long id =
        jdbc.queryForObject(
            "SELECT id FROM m_selfservice_shareholder WHERE folio = ?", Long.class, folio);
    jdbc.update(
        "UPDATE m_selfservice_shareholder SET token_expires_at = ? WHERE id = ?", EXPIRES, id);
    repository.openSession(id, "session-" + folio, NOW, "{}");
    repository.saveData(id, "{\"a\":1}");
    repository.putDocument(id, ShareholderDocumentKind.ID_FRONT, "image/png", new byte[] {1});
    return id;
  }

  private static DeclaredShareholder declared(String percentage, String email) {
    return new DeclaredShareholder("ANA PRUEBA", new BigDecimal(percentage), "5500000001", email);
  }

  private static int count(JdbcTemplate jdbc, String from) {
    return jdbc.queryForObject("SELECT COUNT(*) FROM " + from, Integer.class);
  }
}
