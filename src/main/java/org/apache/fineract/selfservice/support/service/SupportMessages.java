/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.support.service;

import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import org.apache.fineract.selfservice.support.domain.SupportRequest;

/**
 * The two e-mails of a request, as plain text: what a person typed is never rendered as HTML in the
 * mailbox of the institution.
 */
public final class SupportMessages {

  private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm");

  /** Subject and body of an e-mail. */
  public record Email(String subject, String body) {}

  private SupportMessages() {}

  /** For the staff of the area, always in Spanish. */
  public static Email forArea(final SupportRequest request) {
    final SupportRequest.Contact contact = request.contact();
    final List<String> lines = new ArrayList<>();
    lines.add("Folio: " + request.folio());
    lines.add("Área: " + request.topic().label("es"));
    lines.add("Fecha: " + request.createdAt().format(DATE));
    lines.add("Canal: " + request.channel());
    lines.add("");
    lines.add("Cliente: " + known(contact.fullName()));
    lines.add("Número de cliente: " + known(contact.accountNumber()));
    lines.add("Correo: " + known(contact.email()));
    lines.add("Celular: " + known(contact.phone()));
    lines.add("");
    lines.add("Asunto: " + oneLine(request.subject()));
    lines.add("");
    lines.add(request.message());
    lines.add("");
    lines.add("--");
    lines.add(
        contact.email() == null
            ? "El cliente no tiene correo registrado: contáctalo por teléfono."
            : "Responde a este correo para contestar al cliente. Conserva el folio en el asunto.");
    return new Email(
        "[" + request.folio() + "] " + oneLine(request.subject()), String.join("\n", lines));
  }

  /** The acknowledgement for the person. It does not repeat the message. */
  public static Email forCustomer(final SupportRequest request) {
    final boolean english = "en".equals(request.language());
    final String name = oneLine(request.contact().firstName());
    final String greeting = (english ? "Hello" : "Hola") + (name.isEmpty() ? "" : " " + name) + ",";
    final List<String> lines =
        english
            ? List.of(
                greeting,
                "",
                "We received your request. Keep this tracking number:",
                "",
                "    " + request.folio(),
                "",
                "Area: " + request.topic().label("en"),
                "Subject: " + oneLine(request.subject()),
                "Date: " + request.createdAt().format(DATE),
                "",
                "You can also see it in the app, in Activity.",
                "To add something, reply to this e-mail without changing the subject.",
                "",
                "We will never ask you for your password, PIN or dynamic key.")
            : List.of(
                greeting,
                "",
                "Recibimos tu solicitud. Guarda este folio de seguimiento:",
                "",
                "    " + request.folio(),
                "",
                "Área: " + request.topic().label("es"),
                "Asunto: " + oneLine(request.subject()),
                "Fecha: " + request.createdAt().format(DATE),
                "",
                "También puedes consultarlo en la app, en Actividad.",
                "Si quieres agregar algo, responde a este correo sin cambiar el asunto.",
                "",
                "Nunca te pediremos tu contraseña, tu NIP ni tu clave dinámica.");
    return new Email(
        "["
            + request.folio()
            + "] "
            + (english ? "We received your request" : "Recibimos tu solicitud"),
        String.join("\n", lines));
  }

  private static String known(final String value) {
    final String clean = oneLine(value);
    return clean.isEmpty() ? "No registrado" : clean;
  }

  /** Line breaks would let a person forge other fields, or headers in the subject. */
  static String oneLine(final String value) {
    return value == null ? "" : value.replaceAll("[\\p{Cntrl}\\u2028\\u2029]+", " ").trim();
  }
}
