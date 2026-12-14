/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.client.kyc;

import java.util.Locale;
import java.util.Optional;
import java.util.Set;

/**
 * Files a self-service user may attach to their own client for remote identification (KYC,
 * CNBV / SOFIPO onboarding). Each type fixes the media types it accepts and its maximum size; the
 * stored Fineract document is named {@code KYC_<TYPE>_<timestamp>} so it can be told apart from
 * back-office documents.
 */
public enum KycDocumentType {
  /** Best frontal frame taken during the liveness check. */
  SELFIE(Set.of("image/jpeg", "image/png"), 8L * 1024 * 1024),
  /** Front of the INE / IFE voter card. */
  ID_FRONT(Set.of("image/jpeg", "image/png"), 8L * 1024 * 1024),
  /** Back of the INE / IFE voter card. */
  ID_BACK(Set.of("image/jpeg", "image/png"), 8L * 1024 * 1024),
  /** Photo page of a passport. */
  PASSPORT(Set.of("image/jpeg", "image/png"), 8L * 1024 * 1024),
  /** Video recorded while the user completed the liveness challenges. */
  LIVENESS_VIDEO(Set.of("video/webm", "video/mp4"), 30L * 1024 * 1024),
  /** JSON evidence of the liveness check and face match (scores, challenges, hashes, device). */
  LIVENESS_EVIDENCE(Set.of("application/json"), 256L * 1024),
  /** Proof of address (image or PDF). */
  PROOF_OF_ADDRESS(Set.of("image/jpeg", "image/png", "application/pdf"), 10L * 1024 * 1024),
  /** Deed of incorporation (acta constitutiva) of a company client (image or PDF). */
  INCORPORATION_DEED(Set.of("image/jpeg", "image/png", "application/pdf"), 20L * 1024 * 1024);

  /** Prefix of the Fineract document name for every KYC file. */
  public static final String NAME_PREFIX = "KYC_";

  private final Set<String> mediaTypes;
  private final long maxBytes;

  KycDocumentType(final Set<String> mediaTypes, final long maxBytes) {
    this.mediaTypes = mediaTypes;
    this.maxBytes = maxBytes;
  }

  public Set<String> getMediaTypes() {
    return mediaTypes;
  }

  public long getMaxBytes() {
    return maxBytes;
  }

  /** Case-insensitive lookup; empty when the value is blank or unknown. */
  public static Optional<KycDocumentType> from(final String value) {
    if (value == null || value.isBlank()) {
      return Optional.empty();
    }
    try {
      return Optional.of(valueOf(value.trim().toUpperCase(Locale.ROOT)));
    } catch (IllegalArgumentException e) {
      return Optional.empty();
    }
  }

  /** Type encoded in a stored document name ({@code KYC_SELFIE_...}), if any. */
  public static Optional<KycDocumentType> fromDocumentName(final String name) {
    if (name == null || !name.startsWith(NAME_PREFIX)) {
      return Optional.empty();
    }
    final String rest = name.substring(NAME_PREFIX.length());
    for (KycDocumentType type : values()) {
      if (rest.equals(type.name()) || rest.startsWith(type.name() + "_")) {
        return Optional.of(type);
      }
    }
    return Optional.empty();
  }
}
