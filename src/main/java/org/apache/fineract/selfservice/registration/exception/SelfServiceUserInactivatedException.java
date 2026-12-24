/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.registration.exception;

import org.apache.fineract.infrastructure.core.exception.AbstractPlatformDomainRuleException;

/** Raised when a self-service user inactivated by staff is confirmed with a token. */
public class SelfServiceUserInactivatedException extends AbstractPlatformDomainRuleException {

  public SelfServiceUserInactivatedException() {
    super(
        "error.msg.self.service.user.inactivated",
        "The user was inactivated by staff and can only be activated by staff.");
  }
}
