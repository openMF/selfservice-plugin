/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.client.kyc;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import org.apache.fineract.infrastructure.core.data.ApiParameterError;
import org.apache.fineract.infrastructure.core.exception.PlatformApiDataValidationException;
import org.springframework.stereotype.Component;

/**
 * Checks a KYC upload before it reaches Fineract's document store:
 *
 * <ul>
 *   <li>a file was sent;
 *   <li>known {@link KycDocumentType};
 *   <li>declared media type allowed for that type;
 *   <li>content really is that format (magic bytes), so a renamed file is refused;
 *   <li>not empty and not above the type's size limit (the stream is read with a hard cap);
 *   <li>optional SHA-256 sent by the app matches the received bytes (integrity of the evidence).
 * </ul>
 */
@Component
public class KycDocumentValidator {

  private static final String CODE = "validation.msg.selfservice.kyc.document.";

  public ValidatedKycDocument validate(
      final String typeValue,
      final String declaredMediaType,
      final InputStream stream,
      final String clientSha256) {
    final List<ApiParameterError> errors = new ArrayList<>();

    if (stream == null) {
      errors.add(error("file.required", "The file is required.", "file"));
      throw new PlatformApiDataValidationException(errors);
    }

    final KycDocumentType type = KycDocumentType.from(typeValue).orElse(null);
    if (type == null) {
      errors.add(error("type.invalid", "Unknown KYC document type: " + typeValue, "type"));
      throw new PlatformApiDataValidationException(errors);
    }

    final String mediaType = normalize(declaredMediaType);
    if (!type.getMediaTypes().contains(mediaType)) {
      errors.add(
          error(
              "mediatype.not.allowed",
              "Media type " + mediaType + " is not allowed for " + type + ".",
              "file"));
      throw new PlatformApiDataValidationException(errors);
    }

    final byte[] content = readCapped(stream, type.getMaxBytes(), errors);
    if (!errors.isEmpty()) {
      throw new PlatformApiDataValidationException(errors);
    }
    if (content.length == 0) {
      errors.add(error("empty", "The file is empty.", "file"));
      throw new PlatformApiDataValidationException(errors);
    }

    final String detected = detect(content);
    if (detected == null || !detected.equals(mediaType)) {
      errors.add(
          error(
              "content.mismatch",
              "The file content does not match " + mediaType + ".",
              "file"));
      throw new PlatformApiDataValidationException(errors);
    }

    final String sha256 = sha256(content);
    if (clientSha256 != null
        && !clientSha256.isBlank()
        && !clientSha256.trim().equalsIgnoreCase(sha256)) {
      errors.add(
          error("sha256.mismatch", "The file was altered in transit (SHA-256 mismatch).", "sha256"));
      throw new PlatformApiDataValidationException(errors);
    }

    return new ValidatedKycDocument(type, content, mediaType, extension(mediaType), sha256);
  }

  static String normalize(final String mediaType) {
    if (mediaType == null) {
      return "";
    }
    final int semicolon = mediaType.indexOf(';');
    final String base = semicolon >= 0 ? mediaType.substring(0, semicolon) : mediaType;
    final String value = base.trim().toLowerCase(Locale.ROOT);
    return "image/jpg".equals(value) ? "image/jpeg" : value;
  }

  /** Media type recognised from the first bytes, or null. */
  static String detect(final byte[] b) {
    if (startsWith(b, 0xFF, 0xD8, 0xFF)) {
      return "image/jpeg";
    }
    if (startsWith(b, 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)) {
      return "image/png";
    }
    if (startsWith(b, 0x25, 0x50, 0x44, 0x46)) {
      return "application/pdf";
    }
    if (startsWith(b, 0x1A, 0x45, 0xDF, 0xA3)) {
      return "video/webm";
    }
    if (b.length >= 12 && b[4] == 'f' && b[5] == 't' && b[6] == 'y' && b[7] == 'p') {
      return "video/mp4";
    }
    final String head =
        new String(b, 0, Math.min(b.length, 64), StandardCharsets.UTF_8).stripLeading();
    if (head.startsWith("{")) {
      return "application/json";
    }
    return null;
  }

  private static boolean startsWith(final byte[] b, final int... signature) {
    if (b.length < signature.length) {
      return false;
    }
    for (int i = 0; i < signature.length; i++) {
      if ((b[i] & 0xFF) != signature[i]) {
        return false;
      }
    }
    return true;
  }

  private static String extension(final String mediaType) {
    return switch (mediaType) {
      case "image/jpeg" -> "jpg";
      case "image/png" -> "png";
      case "application/pdf" -> "pdf";
      case "video/webm" -> "webm";
      case "video/mp4" -> "mp4";
      default -> "json";
    };
  }

  private static byte[] readCapped(
      final InputStream stream, final long maxBytes, final List<ApiParameterError> errors) {
    final ByteArrayOutputStream out = new ByteArrayOutputStream();
    final byte[] buffer = new byte[64 * 1024];
    long total = 0;
    try (stream) {
      int read;
      while ((read = stream.read(buffer)) != -1) {
        total += read;
        if (total > maxBytes) {
          errors.add(
              error(
                  "too.large",
                  "The file exceeds the maximum of " + maxBytes + " bytes for this type.",
                  "file"));
          return new byte[0];
        }
        out.write(buffer, 0, read);
      }
    } catch (IOException e) {
      errors.add(error("unreadable", "The file could not be read.", "file"));
      return new byte[0];
    }
    return out.toByteArray();
  }

  static String sha256(final byte[] content) {
    try {
      return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content));
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException("SHA-256 not available", e);
    }
  }

  private static ApiParameterError error(
      final String code, final String message, final String parameter) {
    return ApiParameterError.parameterError(CODE + code, message, parameter);
  }
}
