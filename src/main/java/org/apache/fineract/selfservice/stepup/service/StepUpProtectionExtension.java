/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.stepup.service;

import org.apache.fineract.selfservice.stepup.domain.StepUpAction;

/**
 * Lets another security domain (for example the transaction authorization framework) use step-up
 * as a verification factor without step-up knowing about it.
 *
 * <p>Step-up itself only protects the actions of its own tenant configuration. An extension adds:
 *
 * <ul>
 *   <li>actions whose step-up grant the guard must <b>require</b> ({@link #enforces}), and
 *   <li>actions for which a step-up challenge may be <b>issued</b> although step-up does not
 *       require it on its own ({@link #allowsChallenges}), for example to obtain an additional
 *       factor.
 * </ul>
 */
public interface StepUpProtectionExtension {

  /** {@code true} when {@code action} must carry a step-up grant (the guard enforces it). */
  boolean enforces(StepUpAction action);

  /** {@code true} when a step-up challenge may be created for {@code action}. */
  boolean allowsChallenges(StepUpAction action);
}
