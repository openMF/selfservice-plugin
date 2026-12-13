/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.client.kyc;

/**
 * A KYC file that passed {@link KycDocumentValidator}: its bytes, the media type confirmed by its
 * content, the file extension to store it with and its SHA-256 (hex, lower case).
 */
public record ValidatedKycDocument(
    KycDocumentType type, byte[] content, String mediaType, String extension, String sha256) {

  public long size() {
    return content.length;
  }
}
