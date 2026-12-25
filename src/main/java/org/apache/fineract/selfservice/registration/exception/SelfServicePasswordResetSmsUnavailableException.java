/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.registration.exception;

import org.apache.fineract.infrastructure.core.exception.AbstractPlatformDomainRuleException;
import org.apache.fineract.selfservice.registration.SelfServiceApiConstants;

/**
 * Raised when the password-reset code would go to the mobile number and the server has no channel
 * to deliver it.
 */
public class SelfServicePasswordResetSmsUnavailableException
    extends AbstractPlatformDomainRuleException {

  public SelfServicePasswordResetSmsUnavailableException() {
    super(
        SelfServiceApiConstants.ERROR_SMS_UNAVAILABLE,
        "The code cannot be sent to the mobile number right now. No code was created.");
  }
}
