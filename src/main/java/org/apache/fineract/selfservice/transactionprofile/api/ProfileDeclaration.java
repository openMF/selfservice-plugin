/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.transactionprofile.api;

/** The text a person accepts before confirming. Give it a new version when the text changes. */
final class ProfileDeclaration {

  static final String VERSION = "2026-12";

  private ProfileDeclaration() {}

  static String text(final String language) {
    return "en".equals(language)
        ? "I confirm and agree that the information provided is true and up to date, and matches"
            + " the operations I expect to carry out through my account."
        : "Confirmo y estoy de acuerdo que la información proporcionada es verídica, se encuentra"
            + " actualizada y corresponde a las operaciones que estimo realizar a través de mi"
            + " cuenta.";
  }
}
