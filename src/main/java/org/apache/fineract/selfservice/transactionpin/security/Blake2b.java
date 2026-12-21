/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.transactionpin.security;

import java.util.Arrays;

/**
 * Unkeyed BLAKE2b (RFC 7693) with a variable digest length of 1 to 64 bytes. It is used only as the
 * inner hash of {@link Argon2id}; it is not a general purpose API.
 */
final class Blake2b {

  private static final long[] IV = {
    0x6a09e667f3bcc908L, 0xbb67ae8584caa73bL, 0x3c6ef372fe94f82bL, 0xa54ff53a5f1d36f1L,
    0x510e527fade682d1L, 0x9b05688c2b3e6c1fL, 0x1f83d9abfb41bd6bL, 0x5be0cd19137e2179L
  };

  private static final byte[][] SIGMA = {
    {0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15},
    {14, 10, 4, 8, 9, 15, 13, 6, 1, 12, 0, 2, 11, 7, 5, 3},
    {11, 8, 12, 0, 5, 2, 15, 13, 10, 14, 3, 6, 7, 1, 9, 4},
    {7, 9, 3, 1, 13, 12, 11, 14, 2, 6, 5, 10, 4, 0, 15, 8},
    {9, 0, 5, 7, 2, 4, 10, 15, 14, 1, 11, 12, 6, 8, 3, 13},
    {2, 12, 6, 10, 0, 11, 8, 3, 4, 13, 7, 5, 15, 14, 1, 9},
    {12, 5, 1, 15, 14, 13, 4, 10, 0, 7, 6, 3, 9, 2, 8, 11},
    {13, 11, 7, 14, 12, 1, 3, 9, 5, 0, 15, 4, 8, 6, 2, 10},
    {6, 15, 14, 9, 11, 3, 0, 8, 12, 2, 13, 7, 1, 4, 10, 5},
    {10, 2, 8, 4, 7, 6, 1, 5, 15, 11, 9, 14, 3, 12, 13, 0}
  };

  private final long[] h = new long[8];
  private final byte[] buffer = new byte[128];
  private final long[] m = new long[16];
  private final long[] v = new long[16];
  private final int digestLength;
  private int bufferLength;
  private long counter;

  Blake2b(final int digestLength) {
    if (digestLength < 1 || digestLength > 64) {
      throw new IllegalArgumentException("BLAKE2b digest length must be 1..64");
    }
    this.digestLength = digestLength;
    System.arraycopy(IV, 0, h, 0, 8);
    h[0] ^= 0x01010000L ^ digestLength;
  }

  /** One-shot digest of the concatenation of {@code parts}. */
  static byte[] digest(final int digestLength, final byte[]... parts) {
    final Blake2b blake = new Blake2b(digestLength);
    for (final byte[] part : parts) {
      blake.update(part, 0, part.length);
    }
    return blake.doFinal();
  }

  void update(final byte[] input, final int offset, final int length) {
    int pos = offset;
    int remaining = length;
    while (remaining > 0) {
      if (bufferLength == 128) {
        counter += 128;
        compress(buffer, 0, false);
        bufferLength = 0;
      }
      final int take = Math.min(128 - bufferLength, remaining);
      System.arraycopy(input, pos, buffer, bufferLength, take);
      bufferLength += take;
      pos += take;
      remaining -= take;
    }
  }

  byte[] doFinal() {
    counter += bufferLength;
    Arrays.fill(buffer, bufferLength, 128, (byte) 0);
    compress(buffer, 0, true);
    final byte[] out = new byte[digestLength];
    for (int i = 0; i < digestLength; i++) {
      out[i] = (byte) (h[i >>> 3] >>> (8 * (i & 7)));
    }
    Arrays.fill(buffer, (byte) 0);
    Arrays.fill(m, 0L);
    Arrays.fill(v, 0L);
    return out;
  }

  private void compress(final byte[] block, final int offset, final boolean last) {
    for (int i = 0; i < 16; i++) {
      m[i] = Argon2id.readLongLe(block, offset + i * 8);
    }
    System.arraycopy(h, 0, v, 0, 8);
    System.arraycopy(IV, 0, v, 8, 8);
    v[12] ^= counter;
    // The high word of the 128-bit counter stays 0: inputs here are far below 2^64 bytes.
    if (last) {
      v[14] = ~v[14];
    }
    for (int round = 0; round < 12; round++) {
      final byte[] s = SIGMA[round % 10];
      g(0, 4, 8, 12, m[s[0]], m[s[1]]);
      g(1, 5, 9, 13, m[s[2]], m[s[3]]);
      g(2, 6, 10, 14, m[s[4]], m[s[5]]);
      g(3, 7, 11, 15, m[s[6]], m[s[7]]);
      g(0, 5, 10, 15, m[s[8]], m[s[9]]);
      g(1, 6, 11, 12, m[s[10]], m[s[11]]);
      g(2, 7, 8, 13, m[s[12]], m[s[13]]);
      g(3, 4, 9, 14, m[s[14]], m[s[15]]);
    }
    for (int i = 0; i < 8; i++) {
      h[i] ^= v[i] ^ v[i + 8];
    }
  }

  private void g(final int a, final int b, final int c, final int d, final long x, final long y) {
    v[a] = v[a] + v[b] + x;
    v[d] = Long.rotateRight(v[d] ^ v[a], 32);
    v[c] = v[c] + v[d];
    v[b] = Long.rotateRight(v[b] ^ v[c], 24);
    v[a] = v[a] + v[b] + y;
    v[d] = Long.rotateRight(v[d] ^ v[a], 16);
    v[c] = v[c] + v[d];
    v[b] = Long.rotateRight(v[b] ^ v[c], 63);
  }
}
