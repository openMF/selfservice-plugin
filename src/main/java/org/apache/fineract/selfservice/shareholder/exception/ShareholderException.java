/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.shareholder.exception;

import java.util.Map;

/** An error of the verification of a shareholder, with the message the person reads. */
public final class ShareholderException extends RuntimeException {

  private final int status;
  private final String code;
  private final transient Map<String, String> fields;

  private ShareholderException(
      final int status, final String code, final String message, final Map<String, String> fields) {
    super(message);
    this.status = status;
    this.code = code;
    this.fields = fields;
  }

  public int getStatus() {
    return status;
  }

  public String getCode() {
    return code;
  }

  /** Message of each field that is wrong, by its name. */
  public Map<String, String> getFields() {
    return fields;
  }

  public static ShareholderException disabled() {
    return new ShareholderException(
        503, "disabled", "La verificación en línea no está disponible.", Map.of());
  }

  /** The same answer for a link that never existed, was replaced or is over. */
  public static ShareholderException badLink() {
    return new ShareholderException(
        410,
        "link_expired",
        "Este enlace ya no es válido. Pide a la empresa o a la institución que te envíe otro.",
        Map.of());
  }

  public static ShareholderException badPhone(final int remaining) {
    final String message = "Los dígitos no coinciden con el celular que registró la empresa.";
    return new ShareholderException(
        403,
        "bad_phone",
        message
            + (remaining == 1 ? " Te queda 1 intento." : " Te quedan " + remaining + " intentos."),
        Map.of("phoneDigits", message));
  }

  public static ShareholderException blocked() {
    return new ShareholderException(
        410,
        "link_blocked",
        "Bloqueamos el enlace por seguridad. Pide a la institución que te envíe otro.",
        Map.of());
  }

  public static ShareholderException sessionExpired() {
    return new ShareholderException(
        401,
        "session_expired",
        "Tu sesión terminó por seguridad. Abre otra vez el enlace de tu correo.",
        Map.of());
  }

  /** It was already sent, so it can no longer change. */
  public static ShareholderException closed() {
    return new ShareholderException(
        409, "closed", "Tu información ya se envió y no se puede cambiar.", Map.of());
  }

  public static ShareholderException invalid(final Map<String, String> fields) {
    return new ShareholderException(422, "invalid", "Revisa los datos marcados.", fields);
  }

  public static ShareholderException incomplete(final String message) {
    return new ShareholderException(409, "incomplete", message, Map.of());
  }

  public static ShareholderException document(final String message) {
    return new ShareholderException(422, "document", message, Map.of());
  }

  public static ShareholderException notFound() {
    return new ShareholderException(404, "not_found", "No encontrado.", Map.of());
  }

  /** For staff: the person sent it again after the staff member read it. */
  public static ShareholderException changed() {
    return new ShareholderException(
        409, "changed", "La información cambió. Revísala otra vez antes de decidir.", Map.of());
  }

  /** For staff: the command does not apply to the state it is in. */
  public static ShareholderException badState(final String status) {
    return new ShareholderException(
        409, "bad_state", "No se puede hacer en el estado " + status + ".", Map.of());
  }
}
