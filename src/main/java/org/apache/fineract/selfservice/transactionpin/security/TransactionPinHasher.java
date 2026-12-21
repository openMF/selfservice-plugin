/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.transactionpin.security;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import java.util.Optional;

/**
 * Hashes and verifies transaction PINs with Argon2id (SR-01).
 *
 * <ul>
 *   <li>A fresh 16-byte random salt per hash.
 *   <li>The pepper is the Argon2 secret input K and is never stored; its version is stored next to
 *       the hash, so peppers can be rotated (old hashes are re-hashed on the next correct PIN).
 *   <li>The associated data X binds the hash to the tenant and the user, so a hash copied to
 *       another user or tenant never verifies.
 *   <li>The parameters are part of the stored string (PHC format), so they can be raised later.
 *   <li>The comparison is constant time.
 * </ul>
 *
 * <p>Nothing here logs, and {@link #toString()} reveals nothing.
 */
public final class TransactionPinHasher {

  /** Argon2id parameters (memory in KiB). */
  public record Parameters(int memoryKib, int iterations, int parallelism) {

    /** OWASP 2023+ minimum for Argon2id: 19 MiB, 2 iterations, 1 lane. */
    public static final Parameters DEFAULT = new Parameters(19_456, 2, 1);

    public Parameters {
      if (memoryKib < 8 * parallelism || iterations < 1 || parallelism < 1) {
        throw new IllegalArgumentException("Invalid Argon2id parameters");
      }
    }
  }

  /** What is persisted: the PHC string and the pepper version used. */
  public record HashedPin(String encoded, int pepperVersion) {
    @Override
    public String toString() {
      return "HashedPin[pepperVersion=" + pepperVersion + "]";
    }
  }

  private static final String PREFIX = "$argon2id$v=19$";
  private static final int SALT_BYTES = 16;
  private static final int TAG_BYTES = 32;
  private static final Base64.Encoder B64 = Base64.getEncoder().withoutPadding();
  private static final Base64.Decoder B64D = Base64.getDecoder();

  private final PepperSource pepperSource;
  private final Parameters parameters;
  private final SecureRandom random;

  public TransactionPinHasher(
      final PepperSource pepperSource, final Parameters parameters, final SecureRandom random) {
    this.pepperSource = pepperSource;
    this.parameters = parameters;
    this.random = random;
  }

  /** {@code true} when the current pepper is configured; without it no PIN can be set. */
  public boolean isConfigured() {
    return pepperSource.pepper(pepperSource.currentVersion()).isPresent();
  }

  /**
   * Hashes a PIN for the given binding.
   *
   * @throws IllegalStateException when the current pepper is not configured (fail closed)
   */
  public HashedPin hash(final String pin, final String binding) {
    final int version = pepperSource.currentVersion();
    final byte[] pepper =
        pepperSource
            .pepper(version)
            .orElseThrow(() -> new IllegalStateException("Transaction PIN pepper not configured"));
    final byte[] salt = new byte[SALT_BYTES];
    random.nextBytes(salt);
    final byte[] password = pin.getBytes(StandardCharsets.UTF_8);
    try {
      final byte[] tag =
          Argon2id.hash(
              password,
              salt,
              pepper,
              binding.getBytes(StandardCharsets.UTF_8),
              parameters.iterations(),
              parameters.memoryKib(),
              parameters.parallelism(),
              TAG_BYTES);
      final String encoded =
          PREFIX
              + "m="
              + parameters.memoryKib()
              + ",t="
              + parameters.iterations()
              + ",p="
              + parameters.parallelism()
              + "$"
              + B64.encodeToString(salt)
              + "$"
              + B64.encodeToString(tag);
      Arrays.fill(tag, (byte) 0);
      return new HashedPin(encoded, version);
    } finally {
      Arrays.fill(password, (byte) 0);
      Arrays.fill(pepper, (byte) 0);
    }
  }

  /**
   * {@code true} when {@code pin} matches. A malformed hash or a missing pepper never matches (and
   * never throws), so the caller handles it as a wrong PIN.
   */
  public boolean matches(
      final String pin, final String binding, final String encoded, final int pepperVersion) {
    if (pin == null || encoded == null || binding == null) {
      return false;
    }
    final Optional<Decoded> decoded = decode(encoded);
    final Optional<byte[]> pepper = pepperSource.pepper(pepperVersion);
    if (decoded.isEmpty() || pepper.isEmpty()) {
      return false;
    }
    final Decoded d = decoded.get();
    final byte[] password = pin.getBytes(StandardCharsets.UTF_8);
    final byte[] key = pepper.get();
    try {
      final byte[] actual =
          Argon2id.hash(
              password,
              d.salt(),
              key,
              binding.getBytes(StandardCharsets.UTF_8),
              d.parameters().iterations(),
              d.parameters().memoryKib(),
              d.parameters().parallelism(),
              d.tag().length);
      final boolean equal = MessageDigest.isEqual(actual, d.tag());
      Arrays.fill(actual, (byte) 0);
      return equal;
    } finally {
      Arrays.fill(password, (byte) 0);
      Arrays.fill(key, (byte) 0);
    }
  }

  /** {@code true} when the pepper of {@code version} is available to verify a stored hash. */
  public boolean hasPepper(final int version) {
    return pepperSource.pepper(version).isPresent();
  }

  /** {@code true} when the stored hash uses older parameters or an older pepper. */
  public boolean needsRehash(final String encoded, final int pepperVersion) {
    return pepperVersion != pepperSource.currentVersion()
        || decode(encoded).map(d -> !d.parameters().equals(parameters)).orElse(true);
  }

  @Override
  public String toString() {
    return "TransactionPinHasher[" + parameters + "]";
  }

  private record Decoded(Parameters parameters, byte[] salt, byte[] tag) {}

  private static Optional<Decoded> decode(final String encoded) {
    if (encoded == null || !encoded.startsWith(PREFIX)) {
      return Optional.empty();
    }
    final String[] parts = encoded.substring(PREFIX.length()).split("\\$");
    if (parts.length != 3) {
      return Optional.empty();
    }
    try {
      int m = -1;
      int t = -1;
      int p = -1;
      for (final String kv : parts[0].split(",")) {
        final String[] pair = kv.split("=", 2);
        if (pair.length != 2) {
          return Optional.empty();
        }
        final int value = Integer.parseInt(pair[1]);
        switch (pair[0]) {
          case "m" -> m = value;
          case "t" -> t = value;
          case "p" -> p = value;
          default -> {
            return Optional.empty();
          }
        }
      }
      final byte[] salt = B64D.decode(parts[1]);
      final byte[] tag = B64D.decode(parts[2]);
      if (salt.length < 8 || tag.length < 16) {
        return Optional.empty();
      }
      return Optional.of(new Decoded(new Parameters(m, t, p), salt, tag));
    } catch (IllegalArgumentException e) {
      return Optional.empty();
    }
  }
}
