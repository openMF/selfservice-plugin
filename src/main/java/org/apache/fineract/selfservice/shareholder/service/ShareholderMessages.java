/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.shareholder.service;

import org.apache.fineract.selfservice.shareholder.domain.Shareholder;
import org.apache.fineract.selfservice.shareholder.service.ShareholderSettings.OneLine;

/** The invitation. Plain text, in Spanish. */
final class ShareholderMessages {

  /** Subject and body of an e-mail. */
  record Email(String subject, String body) {}

  private ShareholderMessages() {}

  static Email invitation(
      final Shareholder shareholder, final String link, final ShareholderSettings settings) {
    final String company = OneLine.of(shareholder.companyName());
    final String share = shareholder.percentage().stripTrailingZeros().toPlainString();
    final boolean correcting = shareholder.correction() != null;
    final String why =
        correcting
            ? "Revisamos tu información y necesitamos que corrijas o completes algo."
            : company
                + " está abriendo una cuenta en "
                + settings.institution()
                + " y te registró como accionista con "
                + share
                + " %.";
    final String body =
        String.join(
            "\n",
            "Hola, " + OneLine.of(shareholder.fullName()) + ":",
            "",
            why,
            "",
            correcting
                ? "Abre tu enlace personal para continuar:"
                : "La regulación para prevenir el lavado de dinero nos pide verificar la identidad"
                    + " de quienes tienen 25 % o más de una empresa. Complétala aquí:",
            "",
            link,
            "",
            "Ten a la mano:",
            "- Tu INE vigente. Si no tienes nacionalidad mexicana, tu pasaporte.",
            "- Un comprobante de domicilio de los últimos 3 meses, si no vives donde dice tu INE.",
            "- Los últimos 4 dígitos del celular que registró la empresa.",
            "",
            "El enlace es solo para ti y vence en "
                + settings.linkDays()
                + (settings.linkDays() == 1 ? " día." : " días.")
                + " No lo compartas.",
            "Folio: " + shareholder.folio(),
            "",
            "Si no tienes relación con esta empresa, no abras el enlace y responde a este correo.",
            "Nunca te pediremos contraseñas, códigos ni datos de tus tarjetas.",
            "",
            settings.institution());
    return new Email(
        settings.institution()
            + ": "
            + (correcting ? "corrige tu verificación" : "verifica tu identidad como accionista"),
        body);
  }
}
