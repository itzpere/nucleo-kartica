package cip;

/** Takt. Izvori su spremni cim se ukljuce. */
final class Rcc extends Device {
    static final int HSI = 16_000_000, HSE = 8_000_000;    // HSE stize sa ST-LINK-a
    private final int[] reg = new int[36];

    Rcc(Mcu mcu) {
        super(mcu);
        reg[0] = 0x83; reg[1] = 0x24003010; reg[0x30 >> 2] = 0x100000; reg[0x50 >> 2] = 0x7E6791FF; reg[0x54 >> 2] = 0xF1;
        reg[0x60 >> 2] = 0x36FEC9FF; reg[0x64 >> 2] = 0x75F33; reg[0x74 >> 2] = 0x0E000000; reg[0x84 >> 2] = 0x20003000;
    }

    void resetCause(int bits) { reg[0x74 >> 2] = bits; }

    int read(int o, long now) {
        int v = o >> 2 < reg.length ? reg[o >> 2] : 0;
        switch (o) {
            case 0x00: return v & ~(1 << 1 | 1 << 17 | 1 << 25 | 1 << 27) | v << 1 & (1 << 1 | 1 << 17 | 1 << 25 | 1 << 27);
            case 0x08: return v & ~12 | v << 2 & 12;
            case 0x70: case 0x74: return v & ~2 | v << 1 & 2;
            default: return v;
        }
    }

    void write(int o, int v, long now) {
        if (o >> 2 >= reg.length) return;
        if (o == 0x74 && v << 7 < 0) v &= 0x00FFFFFF; else if (o == 0x74) v = v & 0xFFFFFF | reg[o >> 2] & 0xFF000000;
        if (reg[o >> 2] == v) return;
        int old = reg[o >> 2]; reg[o >> 2] = v;
        mcu.cpu.activity++;
        if (o == 0x10 || o == 0x20 || o == 0x24) mcu.resetDevices(o + 0x20, ~old & v, now);      // AHB1RSTR, APB1RSTR, APB2RSTR
        if (o <= 8) mcu.clockChanged(now);
    }

    boolean enabled(int bus, int bit) { return bus < 0 || (reg[bus >> 2] >> bit & 1) != 0; }

    /** Takt PLL-a, ili 0 ako njegov izvor nije ukljucen. */
    private long pll() {
        int p = reg[1], m = p & 63, n = p >> 6 & 511;
        boolean hse = (p & 1 << 22) != 0;
        if (m == 0 || (reg[0] & 1 << 24) == 0 || (reg[0] & (hse ? 1 << 16 : 1)) == 0) return 0;
        return (long) (hse ? HSE : HSI) * n / m / (2 * (p >> 16 & 3) + 2);
    }

    long hclk() {
        int sw = reg[2] & 3, h = reg[2] >> 4 & 15;
        long f = sw == 0 ? HSI : sw == 1 ? HSE : pll();
        int shift = h < 8 ? 0 : h < 12 ? h - 7 : h - 6;
        return Math.max(1000, f >> shift);
    }

    /** Koliko puta je APB1 (ili APB2) sporiji od procesora. */
    int apb(int number) { int p = reg[2] >> (number == 1 ? 10 : 13) & 7; return p < 4 ? 1 : 2 << p - 4; }
}
