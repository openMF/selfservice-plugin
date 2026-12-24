/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.support.domain;

import java.util.Locale;
import java.util.Optional;

/** The area of the institution that answers a request. Each tenant sets the e-mail of each area. */
public enum SupportTopic {
  /** Specialised unit for claims and queries (UNE, required of Mexican financial institutions). */
  UNE(
      "UNE",
      "uneEmail",
      "Unidad Especializada de Atención a Usuarios",
      "Specialised User Service Unit"),
  /** Access, rectification, cancellation and objection rights over personal data. */
  ARCO("ARCO", "arcoEmail", "Protección de datos personales", "Personal data protection"),
  CUSTOMER_SERVICE("ATN", "customerServiceEmail", "Atención a clientes", "Customer service"),
  /** A chat: it has a folio and a CRM event like the others, but no mailbox. */
  CHAT("CHAT", null, "Chat", "Chat");

  private final String folioPrefix;
  private final String emailProperty;
  private final String spanish;
  private final String english;

  SupportTopic(
      final String folioPrefix,
      final String emailProperty,
      final String spanish,
      final String english) {
    this.folioPrefix = folioPrefix;
    this.emailProperty = emailProperty;
    this.spanish = spanish;
    this.english = english;
  }

  public String folioPrefix() {
    return folioPrefix;
  }

  /** Property with the e-mail of the area; {@code null} when the topic is not sent by e-mail. */
  public String emailProperty() {
    return emailProperty;
  }

  public String label(final String language) {
    return "en".equals(language) ? english : spanish;
  }

  public static Optional<SupportTopic> parse(final String raw) {
    try {
      return raw == null
          ? Optional.empty()
          : Optional.of(valueOf(raw.trim().toUpperCase(Locale.ROOT)));
    } catch (IllegalArgumentException e) {
      return Optional.empty();
    }
  }
}
