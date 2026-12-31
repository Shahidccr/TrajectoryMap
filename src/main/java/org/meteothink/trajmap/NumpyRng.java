/*
 * TrajectoryMap - a MeteoInfoMap plugin for HYSPLIT trajectory and dispersion analysis
 * Copyright (C) 2026 Shahidul Islam <shahidccr@gmail.com>
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU Lesser General Public License as published by the Free Software Foundation, either version 3
 * of the License, or (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful, but WITHOUT ANY WARRANTY; without
 * even the implied warranty of MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the GNU
 * Lesser General Public License for more details.
 *
 * You should have received a copy of the GNU Lesser General Public License along with this program.
 * If not, see <https://www.gnu.org/licenses/>.
 */
package org.meteothink.trajmap;

import java.math.BigInteger;

/**
 * NumPy's default_rng(seed) (SeedSequence + PCG64) and Generator.integers(0, n) for int64,
 * so that bootstrap replicates are the same as in the original NumPy analysis.
 */
public final class NumpyRng {
    private static final BigInteger MASK128 = BigInteger.ONE.shiftLeft(128).subtract(BigInteger.ONE);
    private static final BigInteger MULT = new BigInteger("2549297995355413924").shiftLeft(64).add(new BigInteger("4865540595714422341"));
    // 128-bit state as two longs (hi, lo) for speed
    private long sHi, sLo, iHi, iLo;
    private static final long M_HI = 2549297995355413924L, M_LO = 4865540595714422341L;
    private boolean hasU32;
    private int u32;

    public NumpyRng(long seed) {
        int[] state = seedSequenceState(seed, 8);        // 4 uint64 words
        long[] v = new long[4];
        for (int k = 0; k < 4; k++) v[k] = (state[2 * k] & 0xFFFFFFFFL) | ((long) state[2 * k + 1] << 32);
        // pcg_setseq_128_srandom_r(initstate = v0:v1, initseq = v2:v3)
        BigInteger init = u128(v[0], v[1]), seq = u128(v[2], v[3]);
        BigInteger inc = seq.shiftLeft(1).or(BigInteger.ONE).and(MASK128);
        iHi = inc.shiftRight(64).longValue(); iLo = inc.longValue();
        sHi = 0; sLo = 0;
        step();
        BigInteger s = u128(sHi, sLo).add(init).and(MASK128);
        sHi = s.shiftRight(64).longValue(); sLo = s.longValue();
        step();
    }

    private static BigInteger u128(long hi, long lo) {
        return new BigInteger(Long.toUnsignedString(hi)).shiftLeft(64).or(new BigInteger(Long.toUnsignedString(lo)));
    }

    private void step() {
        // state = state * MULT + inc  (mod 2^128)
        long lo = sLo * M_LO;
        long hi = mulHiU(sLo, M_LO);
        hi += sHi * M_LO + sLo * M_HI;
        long nlo = lo + iLo;
        long carry = Long.compareUnsigned(nlo, lo) < 0 ? 1 : 0;
        sHi = hi + iHi + carry;
        sLo = nlo;
    }

    static long mulHiU(long a, long b) {
        long a0 = a & 0xFFFFFFFFL, a1 = a >>> 32, b0 = b & 0xFFFFFFFFL, b1 = b >>> 32;
        long p00 = a0 * b0, p01 = a0 * b1, p10 = a1 * b0, p11 = a1 * b1;
        long mid = (p00 >>> 32) + (p01 & 0xFFFFFFFFL) + (p10 & 0xFFFFFFFFL);
        return p11 + (p01 >>> 32) + (p10 >>> 32) + (mid >>> 32);
    }

    public long next64() {
        step();
        long v = sHi ^ sLo;
        int rot = (int) (sHi >>> 58);
        return Long.rotateRight(v, rot);
    }

    public int next32() {
        if (hasU32) { hasU32 = false; return u32; }
        long n = next64();
        hasU32 = true;
        u32 = (int) (n >>> 32);
        return (int) n;
    }

    /** Generator.integers(0, n) for n up to 2^32. */
    public int integers(int n) {
        long rng = n - 1;
        if (rng == 0) return 0;
        long excl = rng + 1;
        long m = (next32() & 0xFFFFFFFFL) * excl;
        long left = m & 0xFFFFFFFFL;
        if (left < excl) {
            long threshold = (0xFFFFFFFFL - rng) % excl;
            while (left < threshold) {
                m = (next32() & 0xFFFFFFFFL) * excl;
                left = m & 0xFFFFFFFFL;
            }
        }
        return (int) (m >>> 32);
    }

    // ---- SeedSequence(entropy=seed).generate_state(nWords, uint32)
    private static final int INIT_A = 0x43b0d7e5, MULT_A = 0x931e8875, INIT_B = 0x8b51f9dd, MULT_B = 0x58f38ded,
            MIX_L = 0xca01f9dd, MIX_R = 0x4973f715;

    static int[] seedSequenceState(long seed, int nWords) {
        // entropy as uint32 words (little-endian), at least one word
        java.util.List<Integer> ent = new java.util.ArrayList<>();
        long s = seed;
        do { ent.add((int) (s & 0xFFFFFFFFL)); s >>>= 32; } while (s != 0);
        int pool = 4;
        int[] mixer = new int[pool];
        int[] hc = {INIT_A};
        for (int i = 0; i < pool; i++) mixer[i] = hashmix(i < ent.size() ? ent.get(i) : 0, hc);
        for (int a = 0; a < pool; a++)
            for (int b = 0; b < pool; b++)
                if (a != b) mixer[b] = mix(mixer[b], hashmix(mixer[a], hc));
        for (int a = pool; a < ent.size(); a++)
            for (int b = 0; b < pool; b++) mixer[b] = mix(mixer[b], hashmix(ent.get(a), hc));
        int[] out = new int[nWords];
        int h = INIT_B;
        for (int i = 0; i < nWords; i++) {
            int d = mixer[i % pool];
            d ^= h;
            h *= MULT_B;
            d *= h;
            d ^= d >>> 16;
            out[i] = d;
        }
        return out;
    }

    private static int hashmix(int v, int[] hc) {
        v ^= hc[0];
        hc[0] *= MULT_A;
        v *= hc[0];
        v ^= v >>> 16;
        return v;
    }

    private static int mix(int x, int y) {
        int r = MIX_L * x - MIX_R * y;
        r ^= r >>> 16;
        return r;
    }
}
