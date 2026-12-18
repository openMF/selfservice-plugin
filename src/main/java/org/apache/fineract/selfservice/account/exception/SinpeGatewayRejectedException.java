/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.account.exception;

import lombok.Getter;

/**
 * Thrown when the SINPE gateway definitively rejects a request or cannot be reached before any
 * request is sent (e.g., 4xx response, connect timeout, connection refused).
 */
@Getter
public class SinpeGatewayRejectedException extends RuntimeException {

  private final String operation;
  private final String reason;
  private final Integer httpStatus;

  public SinpeGatewayRejectedException(String operation, String reason, Integer httpStatus) {
    super(buildMessage(operation, reason, httpStatus));
    this.operation = operation;
    this.reason = reason;
    this.httpStatus = httpStatus;
  }

  private static String buildMessage(String operation, String reason, Integer httpStatus) {
    if (httpStatus != null) {
      return String.format(
          "SINPE gateway rejected %s (%s, HTTP %d)", operation, reason, httpStatus);
    }
    return String.format("SINPE gateway rejected %s (%s)", operation, reason);
  }
}
