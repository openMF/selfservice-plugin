/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.shareholder.domain;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/** Files a shareholder uploads. */
public enum ShareholderDocumentKind {
  ID_FRONT("ine_frente", false),
  ID_BACK("ine_reverso", false),
  PASSPORT("pasaporte", false),
  PROOF_OF_ADDRESS("comprobante_domicilio", true);

  /** Largest file accepted. */
  public static final int MAX_BYTES = 10 * 1024 * 1024;

  private final String key;
  private final boolean pdf;

  ShareholderDocumentKind(final String key, final boolean pdf) {
    this.key = key;
    this.pdf = pdf;
  }

  public String key() {
    return key;
  }

  public Set<String> mediaTypes() {
    return pdf
        ? Set.of("image/jpeg", "image/png", "application/pdf")
        : Set.of("image/jpeg", "image/png");
  }

  public static Optional<ShareholderDocumentKind> of(final String key) {
    return Arrays.stream(values()).filter(kind -> kind.key.equals(key)).findFirst();
  }

  /**
   * What a person has to upload.
   *
   * @param mexican an INE is asked to Mexicans and a passport to everybody else
   * @param addressOnId the address is the one of the INE, so it needs no proof
   */
  public static List<ShareholderDocumentKind> required(
      final boolean mexican, final boolean addressOnId) {
    if (!mexican) {
      return List.of(PASSPORT, PROOF_OF_ADDRESS);
    }
    return addressOnId ? List.of(ID_FRONT, ID_BACK) : List.of(ID_FRONT, ID_BACK, PROOF_OF_ADDRESS);
  }
}
