package cip;

/** Prekidi sa pinova: EXTI i izbor porta u SYSCFG-u. */
final class Exti extends Device {
    private int imr, emr, rtsr, ftsr, pr, swier;
    final int[] cr = new int[4];
    final Device syscfg;

    Exti(Mcu mcu) {
        super(mcu);
        syscfg = new Device(mcu) {
            @Override void reset(long now) { java.util.Arrays.fill(cr, 0); }
            int read(int o, long now) { return o >= 8 && o < 24 ? cr[o - 8 >> 2] : 0; }
            void write(int o, int v, long now) { if (o >= 8 && o < 24 && cr[o - 8 >> 2] != v) { cr[o - 8 >> 2] = v & 0xFFFF; mcu.cpu.activity++; mcu.pins(now); } }
        };
    }

    /** Da li ovaj pin sada moze da izazove prekid. */
    boolean listens(int port, int pin) { return (cr[pin >> 2] >> 4 * (pin & 3) & 15) == port && ((rtsr | ftsr) & imr) >> pin << 31 != 0; }

    void edge(int port, int pin, boolean up) {
        if ((cr[pin >> 2] >> 4 * (pin & 3) & 15) == port && (((up ? rtsr : ftsr) & imr) >> pin & 1) != 0) set(pr | 1 << pin);
    }

    private void set(int x) {
        pr = x;
        int on = pr & imr;
        for (int i = 0; i < 5; i++) mcu.line(6 + i, 0, (on >> i & 1) != 0);
        mcu.line(23, 0, (on & 0x3E0) != 0);
        mcu.line(40, 0, (on & 0xFC00) != 0);
        mcu.cpu.activity++;
    }

    int read(int o, long now) {
        switch (o) { case 0: return imr; case 4: return emr; case 8: return rtsr; case 12: return ftsr; case 16: return swier; case 20: return pr; default: return 0; }
    }

    void write(int o, int v, long now) {
        if (o == 20) { swier &= ~v; if ((pr & v) != 0) set(pr & ~v); return; }
        if (o != 16 && read(o, now) == v) return;
        switch (o) { case 0: imr = v; break; case 4: emr = v; break; case 8: rtsr = v; break; case 12: ftsr = v; break; case 16: pr |= v & ~swier & imr; swier = v; break; default: }
        set(pr);
        mcu.pins(now);
    }
}
