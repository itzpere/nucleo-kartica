package cip;

import java.util.ArrayDeque;

/** USART bez DMA. Bajt traje koliko i na pravoj zici, a pogresna brzina daje iskrivljena slova. */
public final class Usart extends Device {
    final int number, irq, apb;
    private int sr = 0xC0, dr, brr, cr1, cr2, cr3, gtpr;
    private int shifting = -1, waiting = -1;        // bajt na zici i bajt u DR
    private long txDone = Long.MAX_VALUE, rxAt = Long.MAX_VALUE, idleAt = Long.MAX_VALUE;
    private final ArrayDeque<Integer> incoming = new ArrayDeque<>();
    private int hostBaud = 115200;
    int lost;

    Usart(Mcu mcu, int number) { super(mcu); this.number = number; irq = number == 6 ? 71 : 36 + number; apb = number == 2 ? 1 : 2; }

    @Override void reset(long now) {
        sr = 0xC0; dr = brr = cr1 = cr2 = cr3 = gtpr = 0; shifting = waiting = -1; txDone = idleAt = Long.MAX_VALUE; statusRead = false;
        line();
    }

    private long bit() { long b = (cr1 & 0x8000) != 0 ? (brr >> 4) * 8 + (brr & 7) : brr; return Math.max(8, b) * mcu.rcc.apb(apb); }
    private long frame() { return bit() * ((cr1 & 0x1000) != 0 ? 11 : 10); }
    int baud() { return (int) Math.round((double) mcu.rcc.hclk() / bit()); }

    /** Sta prijemnik procita kad slusa drugom brzinom od one kojom je poslato. Bit 8 = greska okvira. */
    public static int heard(int value, double sentBaud, double heardBaud) {
        int frame = (value & 255) << 1 | 0x200, x = 0;
        for (int k = 1; k < 10; k++) { int i = (int) ((k + 0.5) * sentBaud / heardBaud); if (i > 9 || (frame >> i & 1) != 0) x |= 1 << k; }
        return x >> 1 & 255 | ((x & 0x200) == 0 ? 256 : 0);
    }

    void send(byte[] data, int baud, long now) {
        hostBaud = baud;
        if (incoming.isEmpty() && data.length > 0) rxAt = now + hostFrame();
        for (byte b : data) incoming.add(b & 255);
    }
    private long hostFrame() { return Math.max(1, mcu.rcc.hclk() * 10 / hostBaud); }

    long next() { return Math.min(txDone, Math.min(rxAt, idleAt)); }

    void advance(long now) {
        while (now >= txDone) {
            mcu.transmitted(this, shifting);
            shifting = waiting; waiting = -1;
            if (shifting >= 0) { txDone += frame(); sr |= 0x80; } else { txDone = Long.MAX_VALUE; sr |= 0x40; }
        }
        while (now >= rxAt) {
            int b = incoming.remove();
            if ((cr1 & 0x2004) != 0x2004 || brr == 0 || !mcu.receives(this)) lost++;
            else {
                int x = heard(b, hostBaud, baud());
                if ((sr & 0x20) != 0) sr |= 8; else { dr = x & 255; sr |= 0x20 | (x > 255 ? 2 : 0); }     // ORE: prethodni bajt nije procitan
                idleAt = rxAt + frame();
            }
            rxAt = incoming.isEmpty() ? Long.MAX_VALUE : rxAt + hostFrame();
        }
        if (now >= idleAt) { idleAt = Long.MAX_VALUE; sr |= 16; }
        line();
    }

    private void line() {
        int on = (cr1 & 0x80) != 0 ? sr & 0x80 : 0;
        if ((cr1 & 0x40) != 0) on |= sr & 0x40;
        if ((cr1 & 0x20) != 0) on |= sr & 0x28;
        if ((cr1 & 0x10) != 0) on |= sr & 0x10;
        if ((cr3 & 1) != 0 && (cr3 & 0x40) != 0) on |= sr & 0xE;
        mcu.line(irq, 0, on != 0 && (cr1 & 0x2000) != 0);
    }

    int peek(int o, long now) {
        switch (o) { case 0: return sr; case 4: return dr; case 8: return brr; case 12: return cr1; case 16: return cr2; case 20: return cr3; case 24: return gtpr; default: return 0; }
    }

    private boolean statusRead;

    int read(int o, long now) {
        if (o == 0) statusRead = true;
        if (o == 4) {
            int clear = 0x20 | (statusRead ? 0x1F : 0);
            statusRead = false;
            if ((sr & clear) != 0) { sr &= ~clear; mcu.cpu.activity++; line(); }
        }
        return peek(o, now);
    }

    void write(int o, int v, long now) {
        if (o != 0 && o != 4 && peek(o, now) == v) return;
        mcu.cpu.activity++;
        switch (o) {
            case 0: sr &= v | ~0x360; break;
            case 4:
                if ((cr1 & 0x2008) != 0x2008) break;
                if (statusRead) sr &= ~0x40;
                statusRead = false;
                if (shifting < 0) { shifting = v & 255; txDone = now + frame(); sr &= ~0x40; } else { waiting = v & 255; sr &= ~0x80; }
                break;
            case 8: brr = v & 0xFFFF; break;
            case 12: cr1 = v & 0xFFFF; break;
            case 16: cr2 = v; break;
            case 20: cr3 = v; if ((v & 0xC0) != 0) mcu.unsupported("USART" + number + ": DMA"); break;
            case 24: gtpr = v; break;
            default:
        }
        line();
    }
}
