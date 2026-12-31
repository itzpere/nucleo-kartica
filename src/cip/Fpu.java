package cip;

import static java.lang.Float.floatToRawIntBits;
import static java.lang.Float.intBitsToFloat;

/**
 * FPv4-SP: registri i racunica. Vrednosti su bitovi (int), da se NaN i -0 ne izgube.
 * Nije podrzano: flush-to-zero, default-NaN, zaokruzivanje osim na najblizi, i zbirne zastavice gresaka (IXC, UFC...).
 */
final class Fpu {
    static final int MLA = 0, MLS = 1, NMLS = 2, NMLA = 3, MUL = 4, NMUL = 5, ADD = 6, SUB = 7, DIV = 8, FNMS = 10, FNMA = 11, FMA = 12, FMS = 13;
    static final int MOV = 0, ABS = 1, NEG = 2, SQRT = 3, CMP = 4, CMP0 = 5, FROM_U = 6, FROM_S = 7, TO_U = 8, TO_S = 9, TO_UZ = 10, TO_SZ = 11,
        HALF = 12 /* +0 iz donje, +1 iz gornje, +2 u donju, +3 u gornju polovinu */, FIXED = 16 /* +1 bez znaka, +2 u fiksni zarez, +4 32 bita */;
    private static final int SIGN = 1 << 31, NAN = 0x7FC00000;

    final int[] s = new int[32];
    int fpscr;

    private static boolean nan(int x) { return (x & 0x7FFFFFFF) > 0x7F800000; }
    private static boolean signaling(int x) { return nan(x) && (x & 0x400000) == 0; }

    /** Koji NaN prolazi dalje: prvo signalni, pa obican, redom po operandima. */
    private static int pick(int a, int b) { return (signaling(a) ? a : signaling(b) ? b : nan(a) ? a : b) | 0x400000; }
    private static int result(float x) { return x != x ? NAN : floatToRawIntBits(x); }

    private static int add(int a, int b) { return nan(a) || nan(b) ? pick(a, b) : result(intBitsToFloat(a) + intBitsToFloat(b)); }
    private static int sub(int a, int b) { return nan(a) || nan(b) ? pick(a, b) : result(intBitsToFloat(a) - intBitsToFloat(b)); }
    private static int mul(int a, int b) { return nan(a) || nan(b) ? pick(a, b) : result(intBitsToFloat(a) * intBitsToFloat(b)); }
    private static int div(int a, int b) { return nan(a) || nan(b) ? pick(a, b) : result(intBitsToFloat(a) / intBitsToFloat(b)); }

    /** a + n * m sa jednim zaokruzivanjem. Java 8 nema fma, pa se zbir u double prvo zaokruzi "na neparno". */
    private static int fma(int a, int n, int m) {
        if (nan(a) || nan(n) || nan(m)) {
            boolean invalid = (n << 1 == 0 && m << 1 == 0xFF000000) || (m << 1 == 0 && n << 1 == 0xFF000000);
            if (invalid && !signaling(a)) return NAN;
            return signaling(a) || !signaling(n) && !signaling(m) && nan(a) ? a | 0x400000 : pick(n, m);
        }
        double p = (double) intBitsToFloat(n) * intBitsToFloat(m), x = intBitsToFloat(a), sum = p + x;
        if (Double.isNaN(sum)) return NAN;
        if (!Double.isInfinite(sum)) {
            double t = sum - p, err = (p - (sum - t)) + (x - t);
            long bits = Double.doubleToRawLongBits(sum);
            if (err != 0 && (bits & 1) == 0) sum = Double.longBitsToDouble(err > 0 == sum > 0 ? bits + 1 : bits - 1);
        }
        return floatToRawIntBits((float) sum);
    }

    void three(int kind, int d, int n, int m) {
        int a = s[n], b = s[m], x;
        switch (kind) {
            case MLA: x = add(s[d], mul(a, b)); break;
            case MLS: x = add(s[d], mul(a, b) ^ SIGN); break;
            case NMLS: x = add(s[d] ^ SIGN, mul(a, b)); break;
            case NMLA: x = add(s[d] ^ SIGN, mul(a, b) ^ SIGN); break;
            case MUL: x = mul(a, b); break;
            case NMUL: x = mul(a, b) ^ SIGN; break;
            case ADD: x = add(a, b); break;
            case SUB: x = sub(a, b); break;
            case DIV: x = div(a, b); break;
            case FMA: x = fma(s[d], a, b); break;
            case FMS: x = fma(s[d], a ^ SIGN, b); break;
            case FNMS: x = fma(s[d] ^ SIGN, a, b); break;
            default: x = fma(s[d] ^ SIGN, a ^ SIGN, b);
        }
        s[d] = x;
    }

    void two(int kind, int d, int m, int fraction) {
        int b = s[m];
        float f = intBitsToFloat(b);
        if (kind >= FIXED) { s[d] = fixed(kind - FIXED, b, fraction); return; }
        switch (kind) {
            case MOV: s[d] = b; break;
            case ABS: s[d] = b & ~SIGN; break;
            case NEG: s[d] = b ^ SIGN; break;
            case SQRT: s[d] = nan(b) ? b | 0x400000 : result((float) Math.sqrt(f)); break;
            case CMP: compare(intBitsToFloat(s[d]), f); break;
            case CMP0: compare(intBitsToFloat(s[d]), 0); break;
            case FROM_U: s[d] = floatToRawIntBits((float) (b & 0xFFFFFFFFL)); break;
            case FROM_S: s[d] = floatToRawIntBits((float) b); break;
            case TO_U: s[d] = unsigned(round(f)); break;
            case TO_S: s[d] = (int) round(f); break;
            case TO_UZ: s[d] = unsigned(f); break;
            case TO_SZ: s[d] = (int) f; break;
            case HALF: s[d] = fromHalf(b & 0xFFFF); break;
            case HALF + 1: s[d] = fromHalf(b >>> 16); break;
            case HALF + 2: s[d] = s[d] & 0xFFFF0000 | toHalf(b); break;
            default: s[d] = s[d] & 0xFFFF | toHalf(b) << 16;
        }
    }

    private void compare(float a, float b) { fpscr = fpscr & 0x0FFFFFFF | (a == b ? 6 : a < b ? 8 : a > b ? 2 : 3) << 28; }

    private double round(float f) {
        switch (fpscr >> 22 & 3) { case 0: return Math.rint(f); case 1: return Math.ceil(f); case 2: return Math.floor(f); default: return f; }
    }

    private static int unsigned(double x) { return (int) (long) Math.max(0, Math.min(4294967295.0, x != x ? 0 : x)); }

    private static int fixed(int kind, int b, int fraction) {
        boolean unsigned = (kind & 1) != 0, wide = (kind & 4) != 0;
        double scale = (double) (1L << fraction);
        if ((kind & 2) == 0) {
            double x = wide ? unsigned ? b & 0xFFFFFFFFL : b : unsigned ? b & 0xFFFF : (short) b;
            return floatToRawIntBits((float) (x / scale));
        }
        double x = intBitsToFloat(b) * scale;
        if (wide) return unsigned ? unsigned(x) : (int) x;
        return unsigned ? (int) Math.max(0, Math.min(65535, x != x ? 0 : x)) : (int) Math.max(-32768, Math.min(32767, x != x ? 0 : x));
    }

    private static int fromHalf(int h) {
        int sign = (h & 0x8000) << 16, e = h >> 10 & 31, m = h & 1023;
        if (e == 31) return sign | 0x7F800000 | m << 13 | (m != 0 ? 0x400000 : 0);
        if (e == 0) return sign | floatToRawIntBits(m / 16777216f);
        return sign | e + 112 << 23 | m << 13;
    }

    private static int toHalf(int b) {
        int sign = b >>> 16 & 0x8000, x = b & 0x7FFFFFFF;
        if (x > 0x7F800000) return sign | 0x7E00 | x >> 13 & 1023;
        if (x >= 0x477FF000) return sign | 0x7C00;      // 65520 i vise zaokruzuje se na beskonacno
        if (x < 0x38800000) return sign | (int) Math.rint(intBitsToFloat(x) * 16777216.0);
        int y = x - (112 << 23), low = y & 0x1FFF;
        y >>= 13;
        return sign | (low > 0x1000 || low == 0x1000 && (y & 1) != 0 ? y + 1 : y);
    }
}
