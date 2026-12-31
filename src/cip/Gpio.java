package cip;

/** Jedan port: 16 pinova. Nivo 1 znaci da je na pinu 3,3 V. */
final class Gpio extends Device {
    final int port;
    private int moder, otyper, ospeedr, pupdr, odr, lckr, afrl, afrh;
    private int driven, drive;              // sta spolja pritiska pin: driven = da li, drive = nivo
    private int level;                      // poslednji poznat nivo svih pinova (PWM izlazi su ovde 0)
    private final Timer[] timer = new Timer[16];    // tajmer na pinu, ako je pin u AF rezimu
    private final int[] channel = new int[16];
    private final long[] high = new long[16], since = new long[16];

    Gpio(Mcu mcu, int port) {
        super(mcu); this.port = port;
        defaults();
    }

    private void defaults() {               // PA13-15, PB3 i PB4 su posle reseta za debager
        otyper = odr = lckr = afrl = afrh = 0;
        moder = port == 0 ? 0xA8000000 : port == 1 ? 0x280 : 0; ospeedr = port == 0 ? 0x0C000000 : port == 1 ? 0xC0 : 0; pupdr = port == 0 ? 0x64000000 : port == 1 ? 0x100 : 0;
    }
    @Override void reset(long now) { defaults(); route(now); }

    int mode(int pin) { return moder >> 2 * pin & 3; }
    int pull(int pin) { return pupdr >> 2 * pin & 3; }
    int alternate(int pin) { return (pin < 8 ? afrl : afrh) >> 4 * (pin & 7) & 15; }

    private boolean input(int pin) {
        return (driven >> pin & 1) != 0 ? (drive >> pin & 1) != 0 : pull(pin) == 1;     // pin u vazduhu cita se kao 0
    }

    private boolean pwm(int pin) { return timer[pin] != null && timer[pin].drives(channel[pin]); }

    private boolean compute(int pin) {
        switch (mode(pin)) {
            case 0: return input(pin);
            case 1: return (odr >> pin & 1) != 0 && ((otyper >> pin & 1) == 0 || input(pin));
            case 2: return !pwm(pin) && input(pin);
            default: return false;
        }
    }

    boolean level(int pin, long now) { return pwm(pin) ? timer[pin].level(channel[pin], now) : (level >> pin & 1) != 0; }

    /** Ukupno taktova koliko je pin bio na 1. Razlika dva ocitavanja daje jacinu LED diode. */
    long highTime(int pin, long now) {
        long t = high[pin] + ((level >> pin & 1) != 0 ? now - since[pin] : 0);
        return timer[pin] == null ? t : t + timer[pin].highTime(channel[pin], now);
    }

    double[] pwm(int pin, long now) { return timer[pin] == null ? null : timer[pin].pwm(channel[pin], now); }

    void drive(int pin, int value, long now) {      // value: 0, 1 ili -1 (pusten)
        driven = value < 0 ? driven & ~(1 << pin) : driven | 1 << pin;
        drive = value > 0 ? drive | 1 << pin : drive & ~(1 << pin);
        update(now);
    }

    void copyInputs(Gpio old) { driven = old.driven; drive = old.drive; }

    void update(long now) {
        for (int i = 0; i < 16; i++) if (timer[i] != null) timer[i].watch(channel[i], pwm(i) && mcu.exti.listens(port, i) ? this : null, i, now);
        int x = 0;
        for (int i = 0; i < 16; i++) if (compute(i)) x |= 1 << i;
        int diff = x ^ level;
        if (diff == 0) return;
        for (int i = 0; i < 16; i++) if ((diff >> i & 1) != 0 && (level >> i & 1) != 0) high[i] += now - since[i];
        level = x;
        mcu.cpu.activity++;
        for (int i = 0; i < 16; i++) if ((diff >> i & 1) != 0) {
            boolean up = (x >> i & 1) != 0;
            since[i] = now;
            mcu.exti.edge(port, i, up);
            if (timer[i] != null) timer[i].input(channel[i], up, now);
        }
    }

    private void route(long now) {
        for (int i = 0; i < 16; i++) {
            int t = mode(i) == 2 ? Pins.timer(port, i, alternate(i)) : 0;
            Timer to = t == 0 ? null : mcu.timer(t >> 8);
            int ch = t & 255;
            if (to == timer[i] && (to == null || ch == channel[i])) continue;
            if (timer[i] != null) high[i] += timer[i].highTime(channel[i], now);
            timer[i] = to; channel[i] = ch;
            if (to != null) { high[i] -= to.highTime(ch, now); to.connect(ch, (level >> i & 1) != 0); }
        }
        update(now);
    }

    int read(int o, long now) {
        switch (o) {
            case 0x00: return moder;
            case 0x04: return otyper;
            case 0x08: return ospeedr;
            case 0x0C: return pupdr;
            case 0x10: {
                int x = level;
                for (int i = 0; i < 16; i++) if (pwm(i)) { mcu.cpu.activity++; if (timer[i].level(channel[i], now)) x |= 1 << i; }
                return x;
            }
            case 0x14: return odr;
            case 0x1C: return lckr;
            case 0x20: return afrl;
            case 0x24: return afrh;
            default: return 0;
        }
    }

    void write(int o, int v, long now) {
        switch (o) {
            case 0x14: out(v & 0xFFFF, now); return;
            case 0x18: out((odr & ~(v >>> 16) | v) & 0xFFFF, now); return;
            case 0x10: return;
        }
        if (read(o, now) == v) return;
        mcu.cpu.activity++;
        switch (o) {
            case 0x00: moder = v; route(now); break;
            case 0x04: otyper = v & 0xFFFF; update(now); break;
            case 0x08: ospeedr = v; break;
            case 0x0C: pupdr = v; update(now); break;
            case 0x1C: lckr = v; break;
            case 0x20: afrl = v; route(now); break;
            case 0x24: afrh = v; route(now); break;
            default:
        }
    }

    private void out(int v, long now) {
        if (v == odr) return;
        odr = v; mcu.cpu.activity++;
        update(now);
    }
}
