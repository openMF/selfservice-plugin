/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.support.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.apache.fineract.selfservice.support.SupportRequests;
import org.junit.jupiter.api.Test;

class SupportMessagesTest {

  @Test
  void theAreaGetsTheFolioTheContactAndTheMessage() {
    final SupportMessages.Email email =
        SupportMessages.forArea(
            SupportRequests.sample("ana@example.org", "es", "Cargo", "No lo reconozco.\nGracias"));
    assertEquals("[UNE-20261224-7K3M9Q] Cargo", email.subject());
    assertTrue(email.body().contains("Fecha: 24/12/2026 00:39"));
    assertTrue(email.body().contains("Correo: ana@example.org"));
    assertTrue(email.body().contains("No lo reconozco.\nGracias"));
  }

  @Test
  void theSubjectCannotAddHeadersOrFields() {
    final SupportMessages.Email email =
        SupportMessages.forArea(
            SupportRequests.sample(null, "es", "Hola\r\nBcc: x@example.org", "Mensaje"));
    assertFalse(email.subject().contains("\n") || email.subject().contains("\r"));
    assertTrue(email.body().contains("Asunto: Hola Bcc: x@example.org"));
    assertTrue(email.body().contains("contáctalo por teléfono"));
  }

  @Test
  void theAcknowledgementIsInTheLanguageOfThePersonAndDoesNotRepeatTheMessage() {
    final SupportMessages.Email spanish =
        SupportMessages.forCustomer(
            SupportRequests.sample("ana@example.org", "es", "Cargo", "Texto privado"));
    final SupportMessages.Email english =
        SupportMessages.forCustomer(
            SupportRequests.sample("ana@example.org", "en", "Charge", "Private text"));
    assertTrue(spanish.body().startsWith("Hola Ana,"));
    assertTrue(spanish.body().contains("UNE-20261224-7K3M9Q"));
    assertFalse(spanish.body().contains("Texto privado"));
    assertTrue(english.body().startsWith("Hello Ana,"));
    assertFalse(english.body().contains("Private text"));
  }
}
