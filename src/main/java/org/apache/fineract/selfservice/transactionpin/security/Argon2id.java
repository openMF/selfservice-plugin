/**
 * Copyright since 2026 Mifos Initiative
 *
 * <p>This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy
 * of the MPL was not distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.apache.fineract.selfservice.transactionpin.security;

import java.util.Arrays;

/**
 * Argon2id, version 0x13, as specified by RFC 9106 (section 3). Self-contained so the plugin does
 * not need a new dependency in the Fineract class path; it is checked against the RFC 9106 test
 * vector (section 5.3) and against the reference implementation in the unit tests.
 *
 * <p>Lanes are filled one after the other in a single thread: the result is the same as with
 * parallel lanes, and a PIN hash uses one lane.
 */
public final class Argon2id {

  private static final int VERSION = 0x13;
  private static final int TYPE_ID = 2;
  private static final int SYNC_POINTS = 4;
  private static final int BLOCK_LONGS = 128;
  private static final int BLOCK_BYTES = 1024;

  private Argon2id() {}

  /**
   * Computes the raw tag.
   *
   * @param password the message P
   * @param salt the nonce S (at least 8 bytes)
   * @param secret the optional key K (the pepper), may be {@code null}
   * @param associatedData the optional associated data X, may be {@code null}
   * @param iterations passes t (at least 1)
   * @param memoryKib memory size m in KiB (at least 8 * parallelism)
   * @param parallelism lanes p (1..16777215)
   * @param tagLength output length T in bytes (at least 4)
   */
  public static byte[] hash(
      final byte[] password,
      final byte[] salt,
      final byte[] secret,
      final byte[] associatedData,
      final int iterations,
      final int memoryKib,
      final int parallelism,
      final int tagLength) {
    if (salt == null || salt.length < 8) {
      throw new IllegalArgumentException("Argon2 salt must be at least 8 bytes");
    }
    if (iterations < 1 || parallelism < 1 || tagLength < 4 || memoryKib < 8 * parallelism) {
      throw new IllegalArgumentException("Invalid Argon2 parameters");
    }
    final byte[] key = secret == null ? new byte[0] : secret;
    final byte[] data = associatedData == null ? new byte[0] : associatedData;

    final byte[] h0 =
        Blake2b.digest(
            64,
            le32(parallelism),
            le32(tagLength),
            le32(memoryKib),
            le32(iterations),
            le32(VERSION),
            le32(TYPE_ID),
            le32(password.length),
            password,
            le32(salt.length),
            salt,
            le32(key.length),
            key,
            le32(data.length),
            data);

    final int segmentLength = memoryKib / (SYNC_POINTS * parallelism);
    final int laneLength = segmentLength * SYNC_POINTS;
    final int blockCount = laneLength * parallelism;
    final long[][] memory = new long[blockCount][BLOCK_LONGS];
    try {
      for (int lane = 0; lane < parallelism; lane++) {
        for (int j = 0; j < 2; j++) {
          final byte[] seed = hashPrime(BLOCK_BYTES, h0, le32(j), le32(lane));
          bytesToBlock(seed, memory[lane * laneLength + j]);
          Arrays.fill(seed, (byte) 0);
        }
      }

      final Context ctx =
          new Context(memory, parallelism, laneLength, segmentLength, blockCount, iterations);
      for (int pass = 0; pass < iterations; pass++) {
        for (int slice = 0; slice < SYNC_POINTS; slice++) {
          for (int lane = 0; lane < parallelism; lane++) {
            fillSegment(ctx, pass, lane, slice);
          }
        }
      }

      final long[] last = memory[laneLength - 1].clone();
      for (int lane = 1; lane < parallelism; lane++) {
        final long[] block = memory[lane * laneLength + laneLength - 1];
        for (int i = 0; i < BLOCK_LONGS; i++) {
          last[i] ^= block[i];
        }
      }
      final byte[] finalBytes = blockToBytes(last);
      final byte[] tag = hashPrime(tagLength, finalBytes);
      Arrays.fill(finalBytes, (byte) 0);
      Arrays.fill(last, 0L);
      return tag;
    } finally {
      Arrays.fill(h0, (byte) 0);
      for (final long[] block : memory) {
        Arrays.fill(block, 0L);
      }
    }
  }

  private record Context(
      long[][] memory, int lanes, int laneLength, int segmentLength, int blockCount, int passes) {}

  private static void fillSegment(
      final Context ctx, final int pass, final int lane, final int slice) {
    final boolean dataIndependent = pass == 0 && slice < SYNC_POINTS / 2;
    final long[] zero = new long[BLOCK_LONGS];
    final long[] input = new long[BLOCK_LONGS];
    final long[] address = new long[BLOCK_LONGS];
    final long[] scratch = new long[BLOCK_LONGS];
    if (dataIndependent) {
      input[0] = pass;
      input[1] = lane;
      input[2] = slice;
      input[3] = ctx.blockCount();
      input[4] = ctx.passes();
      input[5] = TYPE_ID;
    }
    int startingIndex = 0;
    if (pass == 0 && slice == 0) {
      startingIndex = 2;
      if (dataIndependent) {
        nextAddresses(address, input, zero, scratch);
      }
    }
    final int laneLength = ctx.laneLength();
    int currentOffset = lane * laneLength + slice * ctx.segmentLength() + startingIndex;
    int previousOffset =
        currentOffset % laneLength == 0 ? currentOffset + laneLength - 1 : currentOffset - 1;

    for (int i = startingIndex; i < ctx.segmentLength(); i++, currentOffset++, previousOffset++) {
      if (currentOffset % laneLength == 1) {
        previousOffset = currentOffset - 1;
      }
      final long pseudoRandom;
      if (dataIndependent) {
        if (i % BLOCK_LONGS == 0) {
          nextAddresses(address, input, zero, scratch);
        }
        pseudoRandom = address[i % BLOCK_LONGS];
      } else {
        pseudoRandom = ctx.memory()[previousOffset][0];
      }
      int refLane = (int) ((pseudoRandom >>> 32) % ctx.lanes());
      if (pass == 0 && slice == 0) {
        refLane = lane;
      }
      final int refIndex =
          indexAlpha(ctx, pass, slice, i, pseudoRandom & 0xFFFFFFFFL, refLane == lane);
      final long[] reference = ctx.memory()[refLane * laneLength + refIndex];
      fillBlock(
          ctx.memory()[previousOffset], reference, ctx.memory()[currentOffset], pass != 0, scratch);
    }
  }

  private static int indexAlpha(
      final Context ctx,
      final int pass,
      final int slice,
      final int index,
      final long pseudoRandom,
      final boolean sameLane) {
    final int segmentLength = ctx.segmentLength();
    final long referenceAreaSize;
    if (pass == 0) {
      if (slice == 0) {
        referenceAreaSize = index - 1L;
      } else if (sameLane) {
        referenceAreaSize = (long) slice * segmentLength + index - 1;
      } else {
        referenceAreaSize = (long) slice * segmentLength + (index == 0 ? -1 : 0);
      }
    } else {
      if (sameLane) {
        referenceAreaSize = ctx.laneLength() - segmentLength + index - 1L;
      } else {
        referenceAreaSize = ctx.laneLength() - segmentLength + (index == 0 ? -1L : 0L);
      }
    }
    long relative = (pseudoRandom * pseudoRandom) >>> 32;
    relative = referenceAreaSize - 1 - ((referenceAreaSize * relative) >>> 32);
    long start = 0;
    if (pass != 0) {
      start = slice == SYNC_POINTS - 1 ? 0 : (long) (slice + 1) * segmentLength;
    }
    return (int) ((start + relative) % ctx.laneLength());
  }

  private static void nextAddresses(
      final long[] address, final long[] input, final long[] zero, final long[] scratch) {
    input[6]++;
    fillBlock(zero, input, address, false, scratch);
    fillBlock(zero, address.clone(), address, false, scratch);
  }

  /** G(X, Y), written to {@code next} (XORed into it when {@code withXor}, version 0x13). */
  private static void fillBlock(
      final long[] previous,
      final long[] reference,
      final long[] next,
      final boolean withXor,
      final long[] r) {
    final long[] t = new long[BLOCK_LONGS];
    for (int i = 0; i < BLOCK_LONGS; i++) {
      r[i] = previous[i] ^ reference[i];
      t[i] = withXor ? r[i] ^ next[i] : r[i];
    }
    for (int row = 0; row < 8; row++) {
      final int b = row * 16;
      permute(
          r, b, b + 1, b + 2, b + 3, b + 4, b + 5, b + 6, b + 7, b + 8, b + 9, b + 10, b + 11,
          b + 12, b + 13, b + 14, b + 15);
    }
    for (int col = 0; col < 8; col++) {
      final int b = col * 2;
      permute(
          r, b, b + 1, b + 16, b + 17, b + 32, b + 33, b + 48, b + 49, b + 64, b + 65, b + 80,
          b + 81, b + 96, b + 97, b + 112, b + 113);
    }
    for (int i = 0; i < BLOCK_LONGS; i++) {
      next[i] = t[i] ^ r[i];
    }
  }

  private static void permute(
      final long[] x,
      final int v0,
      final int v1,
      final int v2,
      final int v3,
      final int v4,
      final int v5,
      final int v6,
      final int v7,
      final int v8,
      final int v9,
      final int v10,
      final int v11,
      final int v12,
      final int v13,
      final int v14,
      final int v15) {
    gb(x, v0, v4, v8, v12);
    gb(x, v1, v5, v9, v13);
    gb(x, v2, v6, v10, v14);
    gb(x, v3, v7, v11, v15);
    gb(x, v0, v5, v10, v15);
    gb(x, v1, v6, v11, v12);
    gb(x, v2, v7, v8, v13);
    gb(x, v3, v4, v9, v14);
  }

  private static void gb(final long[] x, final int a, final int b, final int c, final int d) {
    x[a] = blaMka(x[a], x[b]);
    x[d] = Long.rotateRight(x[d] ^ x[a], 32);
    x[c] = blaMka(x[c], x[d]);
    x[b] = Long.rotateRight(x[b] ^ x[c], 24);
    x[a] = blaMka(x[a], x[b]);
    x[d] = Long.rotateRight(x[d] ^ x[a], 16);
    x[c] = blaMka(x[c], x[d]);
    x[b] = Long.rotateRight(x[b] ^ x[c], 63);
  }

  private static long blaMka(final long a, final long b) {
    return a + b + 2 * (a & 0xFFFFFFFFL) * (b & 0xFFFFFFFFL);
  }

  /** H' of RFC 9106 section 3.3: variable-length hash built from BLAKE2b. */
  private static byte[] hashPrime(final int outLength, final byte[]... parts) {
    final byte[][] withLength = new byte[parts.length + 1][];
    withLength[0] = le32(outLength);
    System.arraycopy(parts, 0, withLength, 1, parts.length);
    if (outLength <= 64) {
      return Blake2b.digest(outLength, withLength);
    }
    final byte[] out = new byte[outLength];
    final int r = (outLength + 31) / 32 - 2;
    byte[] v = Blake2b.digest(64, withLength);
    System.arraycopy(v, 0, out, 0, 32);
    for (int i = 1; i < r; i++) {
      v = Blake2b.digest(64, v);
      System.arraycopy(v, 0, out, i * 32, 32);
    }
    final int lastLength = outLength - 32 * r;
    final byte[] tail = Blake2b.digest(lastLength, v);
    System.arraycopy(tail, 0, out, r * 32, lastLength);
    return out;
  }

  private static void bytesToBlock(final byte[] bytes, final long[] block) {
    for (int i = 0; i < BLOCK_LONGS; i++) {
      block[i] = readLongLe(bytes, i * 8);
    }
  }

  private static byte[] blockToBytes(final long[] block) {
    final byte[] out = new byte[BLOCK_BYTES];
    for (int i = 0; i < BLOCK_LONGS; i++) {
      final long value = block[i];
      for (int b = 0; b < 8; b++) {
        out[i * 8 + b] = (byte) (value >>> (8 * b));
      }
    }
    return out;
  }

  static long readLongLe(final byte[] bytes, final int offset) {
    long value = 0;
    for (int b = 7; b >= 0; b--) {
      value = (value << 8) | (bytes[offset + b] & 0xFFL);
    }
    return value;
  }

  private static byte[] le32(final int value) {
    return new byte[] {
      (byte) value, (byte) (value >>> 8), (byte) (value >>> 16), (byte) (value >>> 24)
    };
  }
}
