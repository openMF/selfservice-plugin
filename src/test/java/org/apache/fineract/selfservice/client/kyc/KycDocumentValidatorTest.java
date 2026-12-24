/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.client.kyc;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import org.apache.fineract.infrastructure.core.exception.PlatformApiDataValidationException;
import org.junit.jupiter.api.Test;

class KycDocumentValidatorTest {

  private static final byte[] JPEG = {
    (byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 0, 16, 'J', 'F', 'I', 'F'
  };
  private static final byte[] PNG = {
    (byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 13
  };
  private static final byte[] WEBM = {0x1A, 0x45, (byte) 0xDF, (byte) 0xA3, 1, 2, 3, 4};
  private static final byte[] MP4 = {0, 0, 0, 0x18, 'f', 't', 'y', 'p', 'i', 's', 'o', 'm'};

  private final KycDocumentValidator validator = new KycDocumentValidator();

  private static InputStream in(final byte[] bytes) {
    return new ByteArrayInputStream(bytes);
  }

  @Test
  void acceptsAJpegSelfieAndComputesItsHash() {
    final ValidatedKycDocument doc = validator.validate("selfie", "image/jpeg", in(JPEG), null);
    assertEquals(KycDocumentType.SELFIE, doc.type());
    assertEquals("image/jpeg", doc.mediaType());
    assertEquals("jpg", doc.extension());
    assertEquals(JPEG.length, doc.size());
    assertArrayEquals(JPEG, doc.content());
    assertEquals(KycDocumentValidator.sha256(JPEG), doc.sha256());
  }

  @Test
  void acceptsVideoAndEvidenceTypes() {
    assertEquals(
        "webm",
        validator.validate("LIVENESS_VIDEO", "video/webm;codecs=vp8", in(WEBM), null).extension());
    assertEquals(
        "mp4", validator.validate("LIVENESS_VIDEO", "video/mp4", in(MP4), null).extension());
    final byte[] json = "{\"passed\":true}".getBytes(StandardCharsets.UTF_8);
    assertEquals(
        "json",
        validator.validate("LIVENESS_EVIDENCE", "application/json", in(json), null).extension());
    assertEquals("png", validator.validate("ID_FRONT", "image/png", in(PNG), null).extension());
  }

  @Test
  void treatsImageJpgAsJpeg() {
    assertEquals(
        "image/jpeg", validator.validate("ID_BACK", "image/jpg", in(JPEG), null).mediaType());
  }

  @Test
  void rejectsAMissingFileAsAValidationError() {
    final PlatformApiDataValidationException error =
        assertThrows(
            PlatformApiDataValidationException.class,
            () -> validator.validate("SELFIE", null, null, null));
    assertEquals(
        "validation.msg.selfservice.kyc.document.file.required",
        error.getErrors().get(0).getUserMessageGlobalisationCode());
  }

  @Test
  void rejectsUnknownType() {
    assertThrows(
        PlatformApiDataValidationException.class,
        () -> validator.validate("TAX_FORM", "image/jpeg", in(JPEG), null));
    assertThrows(
        PlatformApiDataValidationException.class,
        () -> validator.validate(null, "image/jpeg", in(JPEG), null));
  }

  @Test
  void rejectsMediaTypeNotAllowedForTheType() {
    assertThrows(
        PlatformApiDataValidationException.class,
        () -> validator.validate("SELFIE", "video/webm", in(WEBM), null));
    assertThrows(
        PlatformApiDataValidationException.class,
        () -> validator.validate("LIVENESS_VIDEO", "image/jpeg", in(JPEG), null));
  }

  @Test
  void rejectsContentThatIsNotWhatItClaims() {
    // A PNG (or anything else) sent as image/jpeg.
    assertThrows(
        PlatformApiDataValidationException.class,
        () -> validator.validate("SELFIE", "image/jpeg", in(PNG), null));
    final byte[] html = "<html>".getBytes(StandardCharsets.UTF_8);
    assertThrows(
        PlatformApiDataValidationException.class,
        () -> validator.validate("ID_FRONT", "image/png", in(html), null));
  }

  @Test
  void rejectsEmptyAndOversizedFiles() {
    assertThrows(
        PlatformApiDataValidationException.class,
        () -> validator.validate("SELFIE", "image/jpeg", in(new byte[0]), null));
    final byte[] big =
        Arrays.copyOf(JPEG, (int) KycDocumentType.LIVENESS_EVIDENCE.getMaxBytes() + 1);
    big[0] = '{';
    assertThrows(
        PlatformApiDataValidationException.class,
        () -> validator.validate("LIVENESS_EVIDENCE", "application/json", in(big), null));
  }

  @Test
  void checksTheHashSentByTheApp() {
    final String good = KycDocumentValidator.sha256(JPEG);
    assertEquals(
        good, validator.validate("SELFIE", "image/jpeg", in(JPEG), good.toUpperCase()).sha256());
    assertThrows(
        PlatformApiDataValidationException.class,
        () -> validator.validate("SELFIE", "image/jpeg", in(JPEG), "00ff"));
  }

  @Test
  void documentNamesMapBackToTheirType() {
    assertEquals(
        KycDocumentType.ID_FRONT,
        KycDocumentType.fromDocumentName("KYC_ID_FRONT_20261213T010000Z").orElseThrow());
    assertEquals(
        KycDocumentType.LIVENESS_VIDEO,
        KycDocumentType.fromDocumentName("KYC_LIVENESS_VIDEO_x").orElseThrow());
    assertEquals(false, KycDocumentType.fromDocumentName("Contrato").isPresent());
    assertEquals(
        KycDocumentType.INCORPORATION_DEED,
        KycDocumentType.fromDocumentName("KYC_INCORPORATION_DEED_20261214T010000Z").orElseThrow());
    assertEquals(
        true, KycDocumentType.INCORPORATION_DEED.getMediaTypes().contains("application/pdf"));
  }
}
