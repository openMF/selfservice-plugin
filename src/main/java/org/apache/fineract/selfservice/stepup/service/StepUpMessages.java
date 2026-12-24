/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.stepup.service;

import java.util.Locale;
import org.apache.fineract.selfservice.stepup.domain.StepUpAction;

/** Human readable action names used inside the OTP message (Spanish default, English fallback). */
final class StepUpMessages {

  private StepUpMessages() {}

  static String actionLabel(final StepUpAction action, final Locale locale) {
    final boolean english = locale != null && "en".equalsIgnoreCase(locale.getLanguage());
    return switch (action) {
      case TPT_TRANSFER -> english ? "third-party transfer" : "transferencia a terceros";
      case OWN_TRANSFER ->
          english ? "transfer between your accounts" : "transferencia entre tus cuentas";
      case CONFIRM_TRANSFER -> english ? "transfer confirmation" : "confirmación de transferencia";
      case CHANGE_PASSWORD -> english ? "password change" : "cambio de contraseña";
      case MANAGE_AUTHENTICATOR ->
          english ? "authenticator app change" : "cambio de la app de autenticación";
      case APPROVE_SECOND_SIGNATURE ->
          english ? "transfer approval" : "aprobación de transferencia";
      case MANAGE_TRANSACTION_PIN ->
          english ? "transaction PIN setup or change" : "configuración o cambio del NIP";
      case RESET_TRANSACTION_PIN ->
          english ? "transaction PIN recovery" : "recuperación del NIP de transacciones";
      case ADD_BENEFICIARY -> english ? "adding a beneficiary" : "alta de beneficiario";
      case UPDATE_BENEFICIARY -> english ? "changing a beneficiary" : "cambio de beneficiario";
      case DELETE_BENEFICIARY -> english ? "removing a beneficiary" : "baja de beneficiario";
      case SEND_REMITTANCE -> english ? "sending a remittance" : "envío de remesa";
      case UPDATE_TRANSACTION_PROFILE ->
          english ? "transaction profile update" : "actualización del perfil transaccional";
    };
  }
}
