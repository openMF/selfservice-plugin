/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.account.exception;

import lombok.Getter;

/**
 * Thrown when a mutating SINPE gateway call fails with an outcome that cannot be assumed to be a
 * rejection (such as a read timeout, connection drop after send, or 5xx response).
 */
@Getter
public class SinpeGatewayUncertainOutcomeException extends RuntimeException {

  private final String operation;
  private final String reason;
  private final Integer httpStatus;

  public SinpeGatewayUncertainOutcomeException(
      String operation, String reason, Integer httpStatus) {
    super(buildMessage(operation, reason, httpStatus));
    this.operation = operation;
    this.reason = reason;
    this.httpStatus = httpStatus;
  }

  private static String buildMessage(String operation, String reason, Integer httpStatus) {
    if (httpStatus != null) {
      return String.format(
          "SINPE gateway outcome uncertain during %s (%s, HTTP %d)", operation, reason, httpStatus);
    }
    return String.format("SINPE gateway outcome uncertain during %s (%s)", operation, reason);
  }
}
