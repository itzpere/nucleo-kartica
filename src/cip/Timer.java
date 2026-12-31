package cip;

/**
 * Tajmer TIM1-5 i TIM9-11. Ne otkucava korak po korak: sync() odjednom dovede brojac do sadasnjeg trenutka.
 * Nije podrzano (javlja se kroz mcu.unsupported): veza tajmer-tajmer, ETR, DMA, break ulaz. Filter ulaza se ne racuna.
 */
final class Timer extends Device {
    private static final long NEVER = Long.MAX_VALUE;
    final int number;
    private final int channels, mask, apb;
    private int div = 1;                            // taktova procesora po taktu tajmera
    private int cr1, cr2, smcr, dier, sr, ccmr1, ccmr2, ccer, psc, arr, rcr, bdtr, dcr;
    private int cnt, pscNow, arrNow, repeat, presc; // pscNow, arrNow: vrednosti koje stvarno vaze (do sledeceg update-a)
    private boolean down;
    private long held;                              // zapocet otkucaj; ostaje i dok tajmer stoji
    private final int[] ccr = new int[4], ccrNow = new int[4], captures = new int[4];
    private final boolean[] ref = new boolean[4], in = new boolean[4];
    private final long[] high = new long[8];        // taktovi na 1: glavni izlazi, pa komplementarni
    private final Gpio[] watcher = new Gpio[12];     // EXTI slusa pin ovog izlaza, pa se racuna svaka njegova ivica
    private final int[] watchPin = new int[12];
    private final boolean[] seen = new boolean[12];
    private int watched;
    private long last;                              // takt do koga je sve izracunato

    Timer(Mcu mcu, int number) {
        super(mcu); this.number = number;
        channels = number <= 5 ? 4 : number == 9 ? 2 : 1;
        mask = number == 2 || number == 5 ? -1 : 0xFFFF;
        apb = number == 1 || number >= 9 ? 2 : 1;
        arr = arrNow = mask;
    }

    @Override void reset(long now) {
        sync(now);
        cr1 = cr2 = smcr = dier = sr = ccmr1 = ccmr2 = ccer = psc = rcr = bdtr = dcr = cnt = pscNow = repeat = presc = 0; arr = arrNow = mask; down = false; held = 0;
        java.util.Arrays.fill(ccr, 0); java.util.Arrays.fill(ccrNow, 0); java.util.Arrays.fill(captures, 0); java.util.Arrays.fill(ref, false);
        lines();
    }

    void clock(long now) { sync(now); int p = mcu.rcc.apb(apb); div = p <= 2 ? 1 : p / 2; }

    // Ko broji
    private int slave() { return smcr & 7; }
    private boolean encoder() { return slave() >= 1 && slave() <= 3; }
    private boolean runs() {
        int s = slave();
        return (cr1 & 1) != 0 && (s == 0 || s == 4 || s == 6 || s == 5 && triggerLevel()) && arrNow != 0;
    }
    private boolean center() { return (cr1 & 0x60) != 0; }
    private boolean countsDown() { return center() || encoder() ? down : (cr1 & 16) != 0; }

    // Izlazi
    private int ocMode(int c) { return (c < 2 ? ccmr1 : ccmr2) >> 8 * (c & 1) >> 4 & 7; }
    private int select(int c) { return (c < 2 ? ccmr1 : ccmr2) >> 8 * (c & 1) & 3; }
    private boolean preload(int c) { return ((c < 2 ? ccmr1 : ccmr2) >> 8 * (c & 1) & 8) != 0; }

    /** Da li kanal upravlja pinom. c je 0-3, a 8-10 su komplementarni. */
    boolean drives(int c) { return (c & 3) >= channels || enabled(c); }
    private boolean enabled(int c) {
        return (ccer >> 4 * (c & 3) >> (c & 8) / 4 & 1) != 0 && select(c & 3) == 0 && (number != 1 || (bdtr & 0x8000) != 0);
    }
    /** Izlaz je obrnut u odnosu na OCxREF. */
    private boolean inverted(int c) {
        int e = ccer >> 4 * (c & 3) & 15;
        return c < 8 ? (e & 2) != 0 : (e & 8) != 0 ^ (e & 1) != 0;
    }
    private boolean reference(int c) {
        switch (ocMode(c)) {
            case 4: return false;
            case 5: return true;
            case 6: return pwmActive(c);
            case 7: return !pwmActive(c);
            default: return ref[c];
        }
    }
    private boolean pwmActive(int c) { return countsDown() ? u(cnt) <= u(ccrNow[c]) : u(cnt) < u(ccrNow[c]); }
    boolean level(int c, long now) { sync(now); return enabled(c) && reference(c & 3) != inverted(c); }
    long highTime(int c, long now) { sync(now); return high[c < 8 ? c : c - 4]; }

    /** {ucestanost u Hz, udeo vremena na 1}, ili null ako tajmer stoji ili izlaz nije ukljucen. */
    double[] pwm(int c, long now) {
        sync(now);
        if (!runs() || !enabled(c) || ocMode(c & 3) < 6) return null;
        double steps = center() ? 2.0 * u(arrNow) : u(arrNow) + 1, on = Math.min(1, u(ccrNow[c & 3]) / (center() ? steps / 2 : steps));
        if (!center() && countsDown()) on = Math.min(1, (u(ccrNow[c & 3]) + 1) / steps);
        if (ocMode(c & 3) == 7) on = 1 - on;
        return new double[] {(double) mcu.clock() / div / (u(pscNow) + 1) / steps, inverted(c) ? 1 - on : on};
    }

    private static long u(int x) { return x & 0xFFFFFFFFL; }

    /** Dodaje trajanje za izlaze: on = koliko od total taktova je OCxREF bio 1. */
    private void account(int c, long on, long total) {
        if (enabled(c)) high[c] += inverted(c) ? total - on : on;
        if (c < 3 && enabled(c + 8)) high[c + 4] += inverted(c + 8) ? total - on : on;
    }

    /** Dovodi brojac do sadasnjeg takta. */
    void sync(long now) {
        if (now <= last) return;
        while (runs()) {
            long per = div * (u(pscNow) + 1), n = (now - last) / per;
            if (n == 0) { held = now - last; return; }
            last += count(n, per) * per; held = 0;
        }
        if ((cr1 & 1) != 0 && slave() == 0 && arrNow == 0) held = (now - last) % (div * (u(pscNow) + 1));    // ARR = 0 zaustavi brojac, ali ne i preskaler
        long idle = now - held - last;
        for (int c = 0; c < channels; c++) account(c, reference(c) ? idle : 0, idle);
        last += idle;
    }

    /** Vrednosti lo..hi (ukljucivo) koje PWM drzi aktivnim. */
    private static long active(long lo, long hi, long ccr, boolean down) { return Math.max(0, Math.min(hi, down ? ccr : ccr - 1) - lo + 1); }

    /** Odbroji najvise n koraka, ali stane posle prvog prelivanja (ili posle celog broja perioda). Vraca koliko je odbrojao. */
    private long count(long n, long per) {
        boolean d = countsDown();
        long at = u(cnt), top = u(arrNow), toEdge;
        boolean wrap = !d && at > top;      // CNT iznad ARR: broji do kraja opsega, bez update-a
        if (center()) toEdge = d ? at : wrap ? u(mask) + 1 - at : top - at; else toEdge = d ? at + 1 : (wrap ? u(mask) : top) + 1 - at;
        if (toEdge <= 0) toEdge = 1;
        long m = Math.min(n, toEdge);
        boolean edge = m == toEdge;
        long lo = d ? Math.max(0, at - m + 1) : at, hi = d ? at : at + m - 1;       // vrednosti koje brojac drzi tokom ovih m koraka
        long reachLo = d ? at - m : at + 1, reachHi = d ? at - 1 : at + m;          // vrednosti u koje stize, bez prelivanja
        if (edge && !center()) { if (d) reachLo = 0; else reachHi = at + m - 1; }
        for (int c = 0; c < channels; c++) {
            if (select(c) != 0) continue;
            long x = u(ccrNow[c]), on;
            boolean hit = x >= reachLo && x <= reachHi;
            int mode = ocMode(c);
            if (mode >= 6) { on = active(lo, hi, x, d); if (mode == 7) on = m - on; }
            else {
                boolean before = reference(c);
                if (hit && mode > 0 && mode < 4) ref[c] = mode == 1 || mode == 3 && !ref[c];
                long first = hit ? Math.min(m, Math.abs(x - at)) : m;
                on = (before ? first : 0) + (reference(c) ? m - first : 0);
            }
            if (per > 0) account(c, on * per, m * per);
            if (hit) { if (center() && x == top) sr |= 2 << c; else match(c, d && !(center() && x == 0)); }     // izmereno na ploci: na vrhu uvek, a dno se racuna kao nagore
        }
        if (!edge) { cnt = (int) (d ? at - m : at + m); return m; }
        if (center()) { cnt = (int) (d ? 0 : wrap ? 0 : top); if (!wrap) { int was = equal(); if (!d) above(top, d); down = !d; update(); if (!d) cnt = arrNow; compare(was); } return m; }
        cnt = d ? arr(d) : 0;
        int before = equal();
        if (!d) above(top, d);
        if (!wrap) update();
        if (d) above(u(arrNow), d);
        compare(~before);                   // CCR koji je update tek sad ucitao jos ne vazi za zastavicu
        if (encoder() || per == 0) return m;
        // Cele periode odjednom, kad se u njima nista ne menja
        long period = u(arrNow) + 1, whole = (n - m) / period;
        if (whole > 1 && runs() && rcr == 0 && repeat == 0 && u(pscNow) + 1 == per / div && (cr1 & 8) == 0 && steady()) {
            boolean dn = countsDown();
            for (int c = 0; c < channels; c++) if (select(c) == 0) {
                long on = ocMode(c) >= 6 ? active(0, period - 1, u(ccrNow[c]), dn) : reference(c) ? period : 0;
                if (ocMode(c) == 7) on = period - on;
                account(c, on * whole * per, period * whole * per);
                if (!dn || u(ccrNow[c]) < period) match(c, dn);
            }
            sr |= (cr1 & 2) == 0 ? 1 : 0;
            m += whole * period;
        }
        return m;
    }

    /** CCR iznad ARR: zastavica se dize pri prelivu. */
    private void above(long top, boolean d) { for (int c = 0; c < channels; c++) if (select(c) == 0 && u(ccrNow[c]) > top) sr |= 2 << c; }

    /** Kanali kod kojih je CNT == CCR. */
    private int equal() { int x = 0; for (int c = 0; c < channels; c++) if (ccrNow[c] == cnt) x |= 1 << c; return x; }

    /** Zastavica se dize kad CNT postane jednak CCR-u, pa i kad je to zbog upisa ili reseta brojaca. */
    private void compare(int was) {
        int x = equal() & ~was;
        for (int c = 0; c < channels; c++) if ((x >> c & 1) != 0 && select(c) == 0) {
            int k = ocMode(c); if (k > 0 && k < 4) ref[c] = k == 1 || k == 3 && !ref[c];
            match(c, countsDown());
        }
    }

    private int arr(boolean d) { return (cr1 & 2) == 0 && repeat == 0 ? arr : arrNow; }

    private boolean steady() {
        if (psc != pscNow || arr != arrNow) return false;
        for (int c = 0; c < channels; c++) { int k = ocMode(c); if (select(c) == 0 && (ccr[c] != ccrNow[c] || k > 0 && k < 4)) return false; }
        return true;
    }

    private void match(int c, boolean d) {
        int cms = cr1 >> 5 & 3;
        if (cms == 1 && !d || cms == 2 && d) return;
        sr |= 2 << c;
    }

    /** Update dogadjaj: preliv brojaca. */
    private void update() {
        if (repeat > 0) { repeat--; return; }
        repeat = number == 1 ? rcr & 255 : 0;
        if ((cr1 & 2) != 0) return;
        latch();
        sr |= 1;
        if ((cr1 & 8) != 0) cr1 &= ~1;
    }

    private void latch() { pscNow = psc; arrNow = arr; System.arraycopy(ccr, 0, ccrNow, 0, 4); }

    // Prekidi
    private void lines() {
        int on = sr & dier, id = number;
        if (number == 1) { mcu.line(25, id, (on & 1) != 0); mcu.line(27, id, (on & 0x1E) != 0); mcu.line(26, id, (on & 0x60) != 0); mcu.line(24, id, (on & 0x80) != 0); }
        else mcu.line(number <= 4 ? 26 + number : number == 5 ? 50 : 15 + number, id, on != 0);
    }

    long next() {
        int want = dier & 0x1F & ~sr;
        for (int c = 0; watched > 0 && c < watcher.length; c++) if (watcher[c] != null) want |= 1 | 2 << (c & 3);
        if (!runs() || want == 0) return NEVER;
        boolean d = countsDown();
        long at = u(cnt), top = u(arrNow), t = d ? at + (center() ? 0 : 1) : (at > top ? u(mask) : top) - at + (center() ? 0 : 1);
        if (t <= 0) t = 1;
        for (int c = 0; c < channels; c++) if ((want & 2 << c) != 0 && select(c) == 0) {
            long x = d ? at - u(ccrNow[c]) : u(ccrNow[c]) - at;
            if (d && watched > 0) x++;          // nadole izlaz padne tek ispod CCR-a
            if (x > 0 && x < t) t = x;
        }
        return last + t * div * (u(pscNow) + 1);
    }

    void advance(long now) { sync(now); lines(); edges(now); }

    void watch(int c, Gpio g, int pin, long now) {
        if (c >= watcher.length || watcher[c] == g) return;
        watcher[c] = g; watchPin[c] = pin; watched = 0;
        for (Gpio w : watcher) if (w != null) watched++;
        if (g != null) seen[c] = level(c, now);
        mcu.changed();
    }
    private void edges(long now) {
        if (watched > 0) for (int c = 0; c < watcher.length; c++) if (watcher[c] != null) { boolean x = level(c, now); if (x != seen[c]) { seen[c] = x; mcu.exti.edge(watcher[c].port, watchPin[c], x); } }
    }

    // Ulazi
    void connect(int c, boolean up) { if (c < 4) in[c] = up; }

    private boolean triggerLevel() { int ts = smcr >> 4 & 7; return ts == 5 ? in[0] != ((ccer & 2) != 0) : ts == 6 ? in[1] != ((ccer & 0x20) != 0) : true; }

    void input(int c, boolean up, long now) {
        if (c >= 4 || in[c] == up) return;
        sync(now);
        int s = slave(), ts = smcr >> 4 & 7;
        in[c] = up;
        for (int k = c & 2; k < (c & 2) + 2 && k < channels; k++) {     // hvatanje: kanal gleda svoj ili susedni ulaz
            if (select(k) != (k == c ? 1 : 2) || (ccer >> 4 * k & 1) == 0 || !edge(k, up)) continue;
            int every = 1 << ((k < 2 ? ccmr1 : ccmr2) >> 8 * (k & 1) >> 2 & 3);
            if (captures[k]++ % every != 0) continue;           // hvata prvu ivicu, pa svaku every-tu
            ccr[k] = ccrNow[k] = cnt;
            if ((sr & 2 << k) != 0) sr |= 0x200 << k;
            sr |= 2 << k;
        }
        if (c < 2 && encoder()) {
            boolean other = in[1 - c] != ((ccer >> 4 * (1 - c) & 2) != 0), rise = up != ((ccer >> 4 * c & 2) != 0);
            down = c == 0 ? rise == other : rise != other;
            if ((cr1 & 1) != 0 && (s == 3 || s == 1 + c)) step();
        } else if (c < 2 && s >= 4) {
            boolean hit = ts == 4 ? c == 0 : ts == 5 + c && edge(c, up);
            if (s == 5 && ts != 4) hit = ts == 5 + c;
            if (hit) {
                if (s != 5 || (cr1 & 1) != 0) sr |= 0x40;
                if (s == 7 && (cr1 & 1) != 0) step();
                if (s == 4) { int was = equal(); restart(now); compare(was); }
                if (s == 6) cr1 |= 1;
            }
        }
        mcu.cpu.activity++;
        lines();
    }

    private boolean edge(int c, boolean up) { int p = ccer >> 4 * c & 10; return p == 10 || up == (p == 0); }

    /** Jedan spoljni otkucaj (enkoder ili spoljni takt). */
    private void step() {
        if (presc < pscNow) { presc++; return; }
        presc = 0;
        if (arrNow != 0) count(1, 0);
    }

    // Registri
    int peek(int o, long now) {
        sync(now);
        switch (o) {
            case 0x00: return encoder() || center() ? cr1 & ~16 | (down ? 16 : 0) : cr1;
            case 0x04: return cr2;
            case 0x08: return smcr;
            case 0x0C: return dier;
            case 0x10: return sr;
            case 0x18: return ccmr1;
            case 0x1C: return ccmr2;
            case 0x20: return ccer;
            case 0x24: return cnt;
            case 0x28: return psc;
            case 0x2C: return arr;
            case 0x30: return rcr;
            case 0x34: case 0x38: case 0x3C: case 0x40: return ccr[o - 0x34 >> 2];
            case 0x44: return bdtr;
            case 0x48: return dcr;
            default: return 0;
        }
    }

    int read(int o, long now) {
        int v = peek(o, now), c = o - 0x34 >> 2;
        if (runs() && (o == 0x24 || o == 0x10)) mcu.cpu.activity++;
        if (o >= 0x34 && o <= 0x40 && select(c) != 0 && (sr & 2 << c) != 0) { sr &= ~(2 << c); mcu.cpu.activity++; lines(); }
        return v;
    }

    void write(int o, int v, long now) {
        int old = peek(o, now);
        if (o == 0x10) { if ((sr & ~v) != 0) { sr &= v; mcu.cpu.activity++; } lines(); return; }
        if (o != 0x14 && old == v) return;
        mcu.cpu.activity++;
        int was = equal();
        switch (o) {
            case 0x00: if ((v & ~cr1 & 1) != 0 && slave() == 5 && triggerLevel()) sr |= 0x40;
                cr1 = v & 0x3FF; if (!center() && !encoder()) down = false; if ((v & 0x80) == 0) arrNow = arr; break;
            case 0x04: cr2 = v; break;
            case 0x08:
                smcr = v;
                if ((v & 7) >= 4 && (v >> 4 & 7) < 4) mcu.unsupported("TIM" + number + ": okidanje iz drugog tajmera");
                if ((v & 0x4000) != 0 || (v & 7) >= 4 && (v >> 4 & 7) == 7) mcu.unsupported("TIM" + number + ": spoljni takt na ETR pinu");
                break;
            case 0x0C: dier = v; if ((v & 0x7F00) != 0) mcu.unsupported("TIM" + number + ": DMA"); break;
            case 0x14:
                if ((v & 1) != 0) restart(now);
                for (int c = 0; c < channels; c++) if ((v & 2 << c) != 0) { if (select(c) != 0) ccr[c] = cnt; sr |= 2 << c; }
                if ((v & 0x40) != 0) sr |= 0x40;
                break;
            case 0x18: case 0x1C:
                for (int c = 0; c < channels; c++) ref[c] = reference(c);      // nov rezim nastavlja od zatecenog nivoa
                if (o == 0x18) ccmr1 = v; else ccmr2 = v;
                fresh(); mcu.pins(now); break;
            case 0x20: ccer = v; for (int c = 0; c < channels; c++) if ((v >> 4 * c & 1) == 0) captures[c] = 0; mcu.pins(now); break;
            case 0x24: cnt = v & mask; break;
            case 0x28: psc = v & 0xFFFF; break;
            case 0x2C: arr = v & mask; if ((cr1 & 0x80) == 0) arrNow = arr; break;
            case 0x30: rcr = v & 255; break;
            case 0x34: case 0x38: case 0x3C: case 0x40: { int c = o - 0x34 >> 2; if (select(c) == 0) { ccr[c] = v & mask; fresh(); } break; }
            case 0x44: bdtr = v & 0xFFFF; mcu.pins(now); break;
            case 0x48: dcr = v; break;
            default:
        }
        compare(was);
        lines();
        edges(now);
    }

    /** UG, ili reset sa ulaza: brojac i preskaler krecu od pocetka. */
    private void restart(long now) {
        cnt = !countsDown() || center() ? 0 : (cr1 & 2) == 0 ? arr : arrNow; down = false; presc = 0; held = 0; repeat = number == 1 ? rcr & 255 : 0; last = now;
        if ((cr1 & 2) == 0) { latch(); if ((cr1 & 4) == 0) sr |= 1; if ((cr1 & 8) != 0) cr1 &= ~1; }
    }

    private void fresh() { for (int c = 0; c < 4; c++) if (!preload(c)) ccrNow[c] = ccr[c]; }
}
