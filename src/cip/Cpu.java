package cip;

import static cip.Decoder.*;

/** Cortex-M4 sa FPU. Ne zna nista o CubeIDE-u, prozoru ni pravom vremenu: samo izvrsava taktove. */
public final class Cpu {
    static final int FLASH = 0x08000000, RAM = 0x20000000;

    public final int[] r = new int[16];
    public long cycles, instructions;
    /** Raste kad god se nesto van registara i RAM-a promeni, ili kad program procita nesto sto zavisi od vremena. */
    long activity;
    Nvic nvic = new Nvic();
    final Fpu fpu = new Fpu();
    private final Bus bus;
    private final Decoder decoder = new Decoder();

    // Zastavice: N = n < 0, Z = z == 0. Tako vecina instrukcija samo upise rezultat.
    private int n, z = 1, c, v, q, ge;
    private int ipsr, primask, faultmask, basepri, control, otherSp;
    private long deadline;
    private boolean waiting, exclusive;
    private String fault;
    private int faultPc;

    private final int[] flash, ram;
    private final int flashHalves;
    private final int[] op, im, alt;    // dekodirane instrukcije: prvo flash, pa RAM; alt = instrukcija iza COND
    private boolean ramCode;

    public Cpu(Bus bus, int flashBytes, int ramBytes) {
        this.bus = bus;
        flash = new int[flashBytes >> 2]; ram = new int[ramBytes >> 2];
        flashHalves = flashBytes >> 1;
        op = new int[flashHalves + (ramBytes >> 1)]; im = new int[op.length]; alt = new int[op.length];
    }

    public void load(int address, byte[] data) {
        for (int i = 0; i < data.length; i++) poke(address + i, data[i]);
        java.util.Arrays.fill(op, 0); ramCode = false;
        for (Integer i : breaks.keySet()) { breaks.put(i, 0); op[i] = BREAK; }
    }

    /** Upis iz debagera. Flash se ponovo dekodira samo ako je stvarno promenjen. */
    void poke(int address, byte[] data) {
        boolean code = false;
        for (int i = 0; i < data.length; i++) if (peek8(address + i) != (data[i] & 255)) { poke(address + i, data[i]); code |= address - RAM < 0; }
        if (code || ramCode) load(address, new byte[0]);
    }

    private void poke(int a, int b) {
        int[] m = a - RAM >= 0 && a - RAM < ram.length * 4 ? ram : flash;
        int o = m == ram ? a - RAM : a & 0x7FFFFFF, s = (o & 3) * 8;
        m[o >> 2] = m[o >> 2] & ~(255 << s) | (b & 255) << s;
    }

    public void reset() {
        java.util.Arrays.fill(r, 0);
        java.util.Arrays.fill(fpu.s, 0); fpu.fpscr = 0;
        n = 0; z = 1; c = v = q = ge = ipsr = primask = faultmask = basepri = control = otherSp = 0; waiting = false; fault = null; depth = 0; stop = null; stepping = false; oops.clear();
        backoff = misses = 0; exclusive = false;
        r[13] = read32(nvic.vtor) & ~3; r[14] = -1; r[15] = read32(nvic.vtor + 4) & ~1;
    }

    /** Reset ne brise RAM: tako radi i pravi cip, samo iskljucenje ga brise. */
    void clear() { nvic = new Nvic(); }
    boolean resetRequested() { return nvic.resetRequested; }

    public String fault() { return fault; }
    /** Adresa instrukcije na kojoj je program pao. */
    public int faultPc() { return faultPc; }
    private void fail(String why) { if (fault == null) { fault = why; faultPc = r[15]; deadline = 0; } }

    // Debager. Breakpoint je BREAK umesto dekodirane instrukcije, pa program izmedju njih radi punom brzinom.
    /** Zasto je stao: null ako radi, inace "" (breakpoint ili korak) ili adresa promenljive koja se promenila. */
    public String stop;
    /** Neobicne stvari koje je program uradio (tekst, adresa u programu). */
    public final java.util.Map<String, Integer> oops = new java.util.LinkedHashMap<>();
    private final java.util.Map<Integer, Integer> breaks = new java.util.HashMap<>();   // indeks -> prava instrukcija (0 = jos nije dekodirana)
    private final java.util.Map<Integer, String> probes = new java.util.HashMap<>();    // indeks -> tekst za oops, jednom
    private final java.util.Set<Integer> stops = new java.util.HashSet<>();             // indeksi pravih breakpointa
    private final java.util.Map<Integer, Integer> watches = new java.util.LinkedHashMap<>();    // bajt u RAM-u -> stara vrednost
    private boolean stepping, first;
    private int from, to, base, depth;
    private long since;                 // takt u kome je program usao u prekid

    public void breakpoint(int address, boolean on) {
        int i = index(address);
        if (i < 0) return;
        if (on) stops.add(i); else stops.remove(i);
        patch(i);
    }
    /** Zapisi tekst u oops kad program prvi put dodje ovde, bez zaustavljanja. */
    public void probe(int address, String text) { int i = index(address); if (i >= 0) { probes.put(i, text); patch(i); } }
    private void patch(int i) {
        boolean want = stops.contains(i) || probes.containsKey(i);
        if (want && !breaks.containsKey(i)) { breaks.put(i, op[i]); op[i] = BREAK; }
        if (!want && breaks.containsKey(i)) op[i] = breaks.remove(i);
    }
    /** Stani kad program promeni nesto u ovom delu RAM-a. */
    public boolean watch(int address, int size, boolean on) {
        if (address - RAM < 0 || address - RAM + size > ram.length * 4) return false;
        for (int a = address; a < address + size; a++) if (on) watches.put(a, read8(a)); else watches.remove(a);
        return true;
    }
    public void clearDebug() {
        stepping = false; stop = null; watches.clear();
        for (int i : new java.util.ArrayList<>(stops)) { stops.remove(i); patch(i); }
    }
    /** Nastavi. Sa step radi bar jednu instrukciju, i dalje dok je u [from, to). Prekidi se usput izvrse do kraja, kao da ih nema. */
    public void resume(boolean step, int from, int to) { stop = null; stepping = step; first = true; this.from = from; this.to = to; base = depth; for (Integer a : watches.keySet()) watches.put(a, read8(a)); }

    public int handler() { return ipsr; }
    public long inHandler() { return ipsr == 0 ? 0 : cycles - since; }
    public int xpsr() { return apsr() | ipsr | 1 << 24; }
    public void xpsr(int x) { apsr(x, 3); }
    public int fp(int i) { return i < 32 ? fpu.s[i] : fpu.fpscr; }
    public void fp(int i, int x) { if (i < 32) fpu.s[i] = x; else fpu.fpscr = x; }
    /** RAM ili flash bez posledica po program; null ako adresa nije tu. */
    public Integer peek8(int a) {
        int x = a - RAM;
        if (x >= 0 && x < ram.length * 4) return ram[x >> 2] >>> (x & 3) * 8 & 255;
        x = a - FLASH; if (a >= 0 && a < flash.length * 4) x = a;
        return x >= 0 && x < flash.length * 4 ? flash[x >> 2] >>> (x & 3) * 8 & 255 : null;
    }

    /** Jedna instrukcija; breakpoint na njoj se preskace samo na pocetku koraka. */
    private void one(boolean ignore) {
        int i = index(r[15]);
        deadline = cycles + 1;
        if (!ignore || i < 0 || !breaks.containsKey(i)) { inner(); return; }
        op[i] = breaks.get(i); inner(); breaks.put(i, op[i]); op[i] = BREAK;
    }

    private void debugStep() {
        one(first); first = false;
        if (stop != null) return;
        for (java.util.Map.Entry<Integer, Integer> w : watches.entrySet()) if (read8(w.getKey()) != w.getValue()) { stop = Integer.toHexString(w.getKey()); stepping = false; return; }
        if (stepping && depth <= base && (r[15] < from || r[15] >= to)) { stop = ""; stepping = false; }
    }

    /** Program je na BREAK-u: pravi breakpoint ili samo beleska. */
    private void broken() {
        int i = index(r[15]);
        String text = probes.remove(i);
        if (text != null) { oops.put(text, r[14]); patch(i); }
        if (stops.contains(i)) { stop = ""; stepping = false; }
    }
    public int apsr() { return (n & 1 << 31) | (z == 0 ? 1 << 30 : 0) | c << 29 | v << 28 | q << 27 | ge << 16; }

    private void apsr(int x, int mask) {
        if ((mask & 2) != 0) { n = x; z = ~x & 1 << 30; c = x >> 29 & 1; v = x >> 28 & 1; q = x >> 27 & 1; }
        if ((mask & 1) != 0) ge = x >> 16 & 15;
    }

    /** Izvrsava do zadatog takta. */
    public void run(long until) {
        while (cycles < until && fault == null && stop == null && !nvic.resetRequested) {
            nvic.advance(cycles); bus.advance(cycles);
            if (nvic.check) {
                nvic.check = false;
                int i = nvic.pick(primask, faultmask, basepri);
                if (i != 0) { waiting = false; enter(i, r[15]); nvic.check = true; continue; }
            }
            deadline = Math.min(until, Math.min(nvic.nextEvent(), bus.nextEvent()));
            if (waiting) { cycles = Math.max(cycles, deadline); continue; }
            if (stepping || !watches.isEmpty()) { debugStep(); continue; }
            if (skipIdle && ipsr == 0 && deadline - cycles > PROBE && --backoff < 0) {
                if (idle()) misses = 0; else backoff = 1 << Math.min(6, ++misses);
                continue;
            }
            inner();
        }
    }

    // Preskakanje praznog cekanja. Ako se petlja vrati na isto mesto sa potpuno istim stanjem, radice isto sve do
    // sledeceg dogadjaja, pa se ceo broj krugova moze preskociti. Rezultat je isti kao bez preskakanja, u takt.
    public boolean skipIdle = true;
    public long skipped;
    private static final int PROBE = 4000;
    private int backoff, misses;
    private int[] ramCopy;
    private final int[] stateA = new int[64], stateB = new int[64];

    private int[] state(int[] s) {
        System.arraycopy(r, 0, s, 0, 16); System.arraycopy(fpu.s, 0, s, 16, 32);
        s[48] = n; s[49] = z; s[50] = c; s[51] = v; s[52] = q; s[53] = ge; s[54] = primask; s[55] = faultmask; s[56] = basepri; s[57] = control;
        s[58] = otherSp; s[59] = fpu.fpscr; s[60] = exclusive ? 1 : 0; s[61] = ipsr;
        return s;
    }

    private boolean idle() {
        long end = deadline, limit = cycles + PROBE;
        int home = r[15], i = home - FLASH >> 1;
        if (home - FLASH < 0 || i >= flashHalves) { inner(); return false; }
        if (ramCopy == null) ramCopy = new int[ram.length];
        // Isto mesto moze da se prodje vise puta u jednom krugu (npr. dva poziva iste funkcije), a prvi krug posle prekida
        // jos nosi stare vrednosti. Zato se poredi sa slikom koja se osvezava na 1, 2, 4, 8... prolaza.
        long start = 0, count = 0, before = activity;
        for (int pass = 0, next = 0; ; pass++) {
            if (pass > 0 && java.util.Arrays.equals(state(stateB), stateA) && java.util.Arrays.equals(ram, ramCopy)) {
                long lap = cycles - start, laps = Math.max(0, (end - cycles) / lap);
                cycles += laps * lap; instructions += laps * (instructions - count); skipped += laps * lap;
                return true;
            }
            if (pass == next) {
                next = 2 * pass + 1; start = cycles; count = instructions;
                state(stateA); System.arraycopy(ram, 0, ramCopy, 0, ram.length);
            }
            deadline = cycles + 1; inner();
            int saved = op[i];
            op[i] = STOP;
            while (r[15] != home && cycles < limit && activity == before && fault == null && stop == null && !waiting) { deadline = limit; inner(); }
            op[i] = saved;
            if (r[15] != home || cycles >= limit || activity != before || fault != null || stop != null || waiting) return false;
        }
    }

    private int index(int pc) {
        int o = pc - FLASH;
        if (o >= 0 && o < flashHalves * 2) return o >> 1;
        o = pc - RAM;
        if (o >= 0 && o < ram.length * 4) { ramCode = true; return flashHalves + (o >> 1); }
        if (pc >= 0 && pc < flashHalves * 2) return pc >> 1;
        return -1;
    }

    private int half(int pc) { return read32(pc & ~3) >>> (pc & 2) * 8 & 0xFFFF; }

    /** Dekodira instrukciju; IT odmah dekodira i ceo svoj blok, jer se uslovi vec tada znaju. */
    private int decode(int pc, int i) {
        int h = half(pc);
        if ((h & 0xFF00) == 0xBF00 && (h & 15) != 0) {
            int mask = h & 15, cond = h >> 4 & 15, count = 4 - Integer.numberOfTrailingZeros(mask), a = pc + 2;
            for (int k = 0; k < count; k++) {
                int j = index(a), h1 = half(a);
                if (j < 0) break;
                alt[j] = decoder.decode(a, h1, Decoder.wide(h1) ? half(a + 2) : 0, true);
                im[j] = decoder.imm;
                op[j] = COND | (k == 0 ? cond : cond & 14 | mask >> 4 - k & 1) << 24 | alt[j] & 1 << 31;
                if (breaks.containsKey(j)) { breaks.put(j, op[j]); op[j] = BREAK; }
                a += Decoder.wide(h1) ? 4 : 2;
            }
            im[i] = 0;
            return op[i] = NOP;
        }
        int o = decoder.decode(pc, h, Decoder.wide(h) ? half(pc + 2) : 0, false);
        im[i] = decoder.imm;
        return op[i] = o;
    }

    private boolean cond(int k) {
        boolean b;
        switch (k >> 1) {
            case 0: b = z == 0; break;
            case 1: b = c != 0; break;
            case 2: b = n < 0; break;
            case 3: b = v != 0; break;
            case 4: b = c != 0 && z != 0; break;
            case 5: b = n < 0 == (v != 0); break;
            case 6: b = z != 0 && n < 0 == (v != 0); break;
            default: return true;
        }
        return b ^ (k & 1) != 0;
    }

    /**
     * Glavna petlja. Mora da ostane ispod 8000 bajtova bajtkoda: vece metode Java ne prevodi u masinski kod,
     * pa bi sve postalo desetak puta sporije. Zato su retke instrukcije u rare().
     */
    private void inner() {
        final int[] r = this.r, op = this.op, im = this.im, ram = this.ram;
        final int flashBytes = flashHalves * 2, ramBytes = ram.length * 4;
        int pc = r[15];
        long cyc = cycles, count = 0;
        while (cyc < deadline) {
            int i = pc - FLASH;
            if (i >= 0 && i < flashBytes) i >>= 1;
            else if ((i = index(pc)) < 0) { r[15] = pc; fail("Program je skočio na adresu 0x" + Integer.toHexString(pc) + ", gde nema programa"); break; }
            int o = op[i];
            if (o == 0) o = decode(pc, i);
            int next = pc + 2 + (o >>> 31 << 1);
            count++; cyc++;
            if ((o & 127) == COND) {
                if (!cond(o >> 24 & 15)) { pc = next; continue; }
                o = alt[i];
            }
            int d = o >> 8 & 15, a, b, x;
            switch (o & 127) {
                case NOP: break;
                case MOV_I: r[d] = im[i]; break;
                case MOVS_I: r[d] = n = z = im[i]; break;
                case MOV_R: r[d] = r[o >> 16 & 15]; break;
                case LSL_I: r[d] = r[o >> 16 & 15] << im[i]; break;
                case ADD_I: r[d] = r[o >> 12 & 15] + im[i]; break;
                case ADD_R: r[d] = r[o >> 12 & 15] + r[o >> 16 & 15]; break;
                case ADDS_I: a = r[o >> 12 & 15]; b = im[i]; r[d] = add(a, b); break;
                case ADDS_R: a = r[o >> 12 & 15]; b = r[o >> 16 & 15]; r[d] = add(a, b); break;
                case SUBS_I: a = r[o >> 12 & 15]; b = im[i]; r[d] = sub(a, b); break;
                case SUBS_R: a = r[o >> 12 & 15]; b = r[o >> 16 & 15]; r[d] = sub(a, b); break;
                case CMP_I: sub(r[o >> 12 & 15], im[i]); break;
                case CMP_R: sub(r[o >> 12 & 15], r[o >> 16 & 15]); break;
                case LSLS_I: a = r[o >> 16 & 15]; b = im[i]; c = a >>> 32 - b & 1; r[d] = n = z = a << b; break;
                case LSRS_I: a = r[o >> 16 & 15]; b = im[i]; c = a >>> b - 1 & 1; r[d] = n = z = b == 32 ? 0 : a >>> b; break;
                case AND_I: r[d] = r[o >> 12 & 15] & im[i]; break;
                case ORR_I: r[d] = r[o >> 12 & 15] | im[i]; break;
                case ANDS_R: r[d] = n = z = r[o >> 12 & 15] & r[o >> 16 & 15]; break;
                case ORRS_R: r[d] = n = z = r[o >> 12 & 15] | r[o >> 16 & 15]; break;
                case UXTB: r[d] = r[o >> 16 & 15] & 255; break;
                case B: next = im[i]; cyc += 2; break;
                case BCC: if (cond(o >> 24 & 15)) { next = im[i]; cyc += 2; } break;
                case CBZ: if (r[o >> 12 & 15] == 0) { next = im[i]; cyc += 2; } break;
                case CBNZ: if (r[o >> 12 & 15] != 0) { next = im[i]; cyc += 2; } break;
                case BL: r[14] = next | 1; next = im[i]; cyc += 2; break;
                case BLX: a = r[o >> 16 & 15]; r[14] = next | 1; r[15] = pc; next = branch(a); cyc += 2; break;
                case BX: r[15] = pc; cycles = cyc; next = branch(r[o >> 16 & 15]); cyc = cycles + 2; break;
                case LDR_LIT: a = im[i]; cycles = ++cyc; r[d] = read32(a); break;
                case LDR_I: case LDR_R:
                    a = r[o >> 12 & 15] + ((o & 127) == LDR_I ? im[i] : r[o >> 16 & 15]);
                    cyc++; x = a - RAM;
                    if (x >= 0 && x < ramBytes && (x & 3) == 0) r[d] = ram[x >> 2]; else { r[15] = pc; cycles = cyc; r[d] = read32(a); }
                    break;
                case STR_I:
                    a = r[o >> 12 & 15] + im[i]; cyc++; x = a - RAM;
                    if (x >= 0 && x < ramBytes && (x & 3) == 0 && !ramCode) ram[x >> 2] = r[d]; else { r[15] = pc; cycles = cyc; write32(a, r[d]); }
                    break;
                case LDRB_I: r[15] = pc; cycles = ++cyc; r[d] = read8(r[o >> 12 & 15] + im[i]); break;
                case STRB_I: r[15] = pc; cycles = ++cyc; write8(r[o >> 12 & 15] + im[i], r[d]); break;
                case PUSH:
                    r[15] = pc; b = im[i]; a = r[13] - 4 * Integer.bitCount(b); r[13] = a;
                    for (; b != 0; b &= b - 1, a += 4) { cycles = ++cyc; write32(a, r[Integer.numberOfTrailingZeros(b)]); }
                    break;
                case POP:
                    r[15] = pc; b = im[i]; a = r[13]; r[13] = a + 4 * Integer.bitCount(b);
                    for (x = b & 0x7FFF; x != 0; x &= x - 1, a += 4) { cycles = ++cyc; r[Integer.numberOfTrailingZeros(x)] = read32(a); }
                    if (b << 16 < 0) { r[15] = pc; cycles = cyc; next = branch(read32(a)); cyc = cycles + 3; }
                    break;
                default:
                    r[15] = pc + 4; nextPc = next; cycles = cyc;
                    inRare = true; rare(o, im[i]); inRare = false;
                    next = nextPc; cyc = cycles;
                    if (fault != null) { faultPc = pc; next = pc; }
            }
            pc = next;
        }
        r[15] = fault != null ? faultPc : pc; cycles = cyc; instructions += count;
    }

    private int add(int a, int b) { int x = a + b; n = z = x; c = (a & b | (a | b) & ~x) >>> 31; v = ((a ^ x) & (b ^ x)) >>> 31; return x; }
    private int sub(int a, int b) { int x = a - b; n = z = x; c = a + 0x80000000 >= b + 0x80000000 ? 1 : 0; v = ((a ^ b) & (a ^ x)) >>> 31; return x; }

    private int nextPc;
    private boolean inRare;         // tada je r[15] = adresa instrukcije + 4

    private int zero() {
        if ((nvic.read(0xE000ED14, cycles) & 16) != 0) fail("Program deli nulom"); else oops.putIfAbsent("Program deli nulom, pa je rezultat 0", r[15] - 4);
        return 0;
    }

    private void set(int d, int x) { if (d == 15) { nextPc = branch(x); cycles += 2; } else r[d] = x; }

    private void rare(int o, int k) {
        int d = o >> 8 & 15, rn = o >> 12 & 15, rm = o >> 16 & 15, ra = o >> 20 & 15, m = o >> 24 & 127, a = r[rn], b = r[rm];
        long l;
        switch (o & 127) {
            case DP_I: alu(d, rn == 15 ? a & ~3 : a, k, ra == 0 ? c : ra - 1, m); break;
            case DP_R: shift(b, k >> 8, k & 255); alu(d, a, shifted, shiftCarry, m); break;
            case SHIFT_R:
                shift(a, ra, b & 255); r[d] = shifted;
                if ((m & S) != 0) { n = z = shifted; c = shiftCarry; }
                break;
            case LS_I: loadStore(d, rn, rn == 15 ? k : ra == 2 ? a : a + k, m, a + k, ra != 0); break;
            case LS_R: loadStore(d, rn, a + (b << k), m, 0, false); break;
            case DUAL: {
                int p = m >> 1 & 2, w = m >> 1 & 1, addr = rn == 15 ? k : p != 0 ? a + k : a;
                cycles += 2;
                if ((m & 1) != 0) { int lo = read32(addr); r[ra] = read32(addr + 4); r[d] = lo; } else { write32(addr, r[d]); write32(addr + 4, r[ra]); }
                if (w != 0) r[rn] = a + k;
                break;
            }
            case LDM: case STM: multiple(o & 127, rn, a, k, m); break;
            case TB: cycles += 3; nextPc = r[15] + 2 * (m == 0 ? read8(a + b) : read16(a + b * 2)); break;
            case MUL: b *= a; r[d] = b; if ((m & S) != 0) n = z = b; break;
            case MLA: r[d] = a * b + r[ra]; cycles++; break;
            case MLS: r[d] = r[ra] - a * b; cycles++; break;
            case LONGMUL:
                l = (m & 1) == 0 && m < 4 ? (long) a * b : (a & 0xFFFFFFFFL) * (b & 0xFFFFFFFFL);
                if (m == 2 || m == 3) l += (long) r[ra] << 32 | r[d] & 0xFFFFFFFFL;
                if (m == 4) l += (r[ra] & 0xFFFFFFFFL) + (r[d] & 0xFFFFFFFFL);
                r[d] = (int) l; r[ra] = (int) (l >>> 32); break;
            case SDIV: cycles += 5; r[d] = b == 0 ? zero() : a / b; break;
            case UDIV: cycles += 5; r[d] = b == 0 ? zero() : Integer.divideUnsigned(a, b); break;
            case UNARY: r[d] = unary(m, b); break;
            case EXTEND: {
                int x = Integer.rotateRight(b, k), y;
                switch (m) {
                    case 0: y = (short) x; break;
                    case 1: y = x & 0xFFFF; break;
                    case 2: y = (byte) x & 0xFFFF | (byte) (x >> 16) << 16; break;
                    case 3: y = x & 0xFF00FF; break;
                    case 4: y = (byte) x; break;
                    default: y = x & 255;
                }
                r[d] = rn == 15 ? y : m == 2 || m == 3 ? a + y & 0xFFFF | (a >>> 16) + (y >>> 16) << 16 : a + y;
                break;
            }
            case BFX: { int left = 32 - (k & 255) - (k >> 8); r[d] = m != 0 ? a << left >> 32 - (k & 255) : a << left >>> 32 - (k & 255); break; }
            case BFI: { int mask = (k & 255) == 32 ? -1 : (1 << (k & 255)) - 1; r[d] = r[d] & ~(mask << (k >> 8)) | ((rn == 15 ? 0 : a) & mask) << (k >> 8); break; }
            case MOVT: r[d] = r[d] & 0xFFFF | k << 16; break;
            case SAT: saturate(d, a, k, ra, m); break;
            case PARALLEL: parallel(d, a, b, ra, m); break;
            case SEL: { int mask = (ge & 1) * 255 | (ge >> 1 & 1) * 0xFF00 | (ge >> 2 & 1) * 0xFF0000 | (ge >> 3) * 0xFF000000; r[d] = a & mask | b & ~mask; break; }
            case PKH: r[d] = m == 0 ? a & 0xFFFF | b << k & 0xFFFF0000 : a & 0xFFFF0000 | b >> (k == 0 ? 31 : k) & 0xFFFF; break;
            case MULHW: {
                int x = ((m & 2) != 0 ? a >> 16 : (short) a) * ((m & 1) != 0 ? b >> 16 : (short) b);
                if (ra != 15) { int y = x + r[ra]; if (((x ^ y) & (r[ra] ^ y)) < 0) q = 1; x = y; }
                r[d] = x; break;
            }
            case LDREX: exclusive = true; cycles++; r[d] = m == 2 ? read32(a + k) : m == 1 ? read16(a) : read8(a); break;
            case STREX: {
                int t = d, s = ra;
                if (m != 2) s = o >> 20 & 15;
                if (exclusive) { if (m == 2) write32(a + k, r[t]); else if (m == 1) write16(a, r[t]); else write8(a, r[t]); }
                r[s] = exclusive ? 0 : 1; exclusive = false; break;
            }
            case CLREX: exclusive = false; break;
            case MRS: r[d] = special(k); break;
            case MSR: special(k, a, m); break;
            case CPS: if ((k & 2) != 0) primask = m; if ((k & 1) != 0) faultmask = m; nvic.check = true; deadline = 0; break;
            case BREAK: cycles--; instructions--; nextPc = r[15] - 4; deadline = 0; r[15] = nextPc; broken(); break;
            case STOP: cycles--; instructions--; nextPc = r[15] - 4; deadline = 0; break;
            case WFI: waiting = true; nvic.check = true; deadline = 0; break;
            case SVC: nvic.pend(11); deadline = 0; break;
            case BKPT: fail("Program je stao na BKPT"); break;
            default: if ((o & 127) >= FP && (o & 127) != UNDEF) fp(o, k, a); else fail("Nepoznata instrukcija");
        }
    }

    private void fp(int o, int k, int a) {
        if (!nvic.fpuEnabled()) { fail("FPU nije uključen, a program koristi float instrukcije"); return; }
        if ((control & 4) == 0) { control |= 4; fpu.fpscr &= ~(31 << 22); }     // od sada prekid cuva i FPU registre
        int[] s = fpu.s;
        int d = o >> 8 & 15, rn = o >> 12 & 15, m = o >> 24 & 127, ra = o >> 20 & 15;
        switch (o & 127) {
            case FP3: fpu.three(d, k & 31, k >> 8 & 31, k >> 16 & 31); if (d == Fpu.DIV) cycles += 13; else if (d < Fpu.MUL || d > Fpu.DIV) cycles += 2; break;
            case FP2: fpu.two(m, k & 31, k >> 16 & 31, k >>> 24); if (m == Fpu.SQRT) cycles += 13; break;
            case FMOV_I: s[m] = k; break;
            case FLDR: case FSTR:
                if (rn == 15) a = 0;
                for (int i = 0; i <= ra; i++) { cycles++; if ((o & 127) == FLDR) s[m + i] = read32(a + k + 4 * i); else write32(a + k + 4 * i, s[m + i]); }
                break;
            case FLDM: case FSTM: {
                int at = (ra & 2) != 0 ? a - 4 * k : a, end = (ra & 2) != 0 ? at : a + 4 * k;
                for (int i = 0; i < k; i++, at += 4) { cycles++; if ((o & 127) == FLDM) s[m + i] = read32(at); else write32(at, s[m + i]); }
                if ((ra & 1) != 0) r[rn] = end;
                break;
            }
            case FMOV_SR: s[m] = r[d]; break;
            case FMOV_RS: r[d] = s[m]; break;
            case FMOV_SS: s[m] = r[d]; s[m + 1] = a; break;
            case FMOV_RR: r[d] = s[m]; r[rn] = s[m + 1]; break;
            case VMSR: fpu.fpscr = r[d] & 0xF7C0009F; break;
            default: if (d == 15) apsr(fpu.fpscr & 0xF0000000 | q << 27, 2); else r[d] = fpu.fpscr;
        }
    }

    private void loadStore(int t, int rn, int a, int m, int back, boolean wb) {
        cycles++;
        int size = m >> 1 & 3;
        if ((m & 1) == 0) { if (size == 2) write32(a, r[t]); else if (size == 1) write16(a, r[t]); else write8(a, r[t]); if (wb) r[rn] = back; return; }
        int x = size == 2 ? read32(a) : size == 1 ? read16(a) : read8(a);
        if ((m & 8) != 0) x = size == 1 ? (short) x : (byte) x;
        if (wb) r[rn] = back;
        set(t, x);
    }

    private void multiple(int o, int rn, int a, int list, int m) {
        int size = 4 * Integer.bitCount(list), at = (m & 2) != 0 ? a - size : a, end = (m & 2) != 0 ? a - size : a + size;
        cycles += size / 4;
        if (o == STM) {
            for (int b = list; b != 0; b &= b - 1, at += 4) write32(at, r[Integer.numberOfTrailingZeros(b)]);
            if ((m & 1) != 0) r[rn] = end;
            return;
        }
        if ((m & 1) != 0) r[rn] = end;
        for (int b = list & 0x7FFF; b != 0; b &= b - 1, at += 4) r[Integer.numberOfTrailingZeros(b)] = read32(at);
        if (list << 16 < 0) set(15, read32(at));
    }

    private int shifted, shiftCarry;

    private void shift(int x, int type, int k) {
        shiftCarry = c; shifted = x;
        if (type == 4) { shifted = x >>> 1 | c << 31; shiftCarry = x & 1; return; }
        if (k == 0) return;
        switch (type) {
            case 0: shifted = k < 32 ? x << k : 0; shiftCarry = k <= 32 ? x >>> 32 - k & 1 : 0; break;
            case 1: shifted = k < 32 ? x >>> k : 0; shiftCarry = k <= 32 ? x >>> k - 1 & 1 : 0; break;
            case 2: shifted = x >> Math.min(k, 31); shiftCarry = x >> Math.min(k - 1, 31) & 1; break;
            default: shifted = Integer.rotateRight(x, k); shiftCarry = shifted >>> 31;
        }
    }

    private void alu(int d, int a, int b, int carry, int m) {
        int x, k = m & 15;
        boolean s = (m & S) != 0, logic = false;
        switch (k) {
            case AND: x = a & b; logic = true; break;
            case BIC: x = a & ~b; logic = true; break;
            case ORR: x = a | b; logic = true; break;
            case ORN: x = a | ~b; logic = true; break;
            case EOR: x = a ^ b; logic = true; break;
            case MOV: x = b; logic = true; break;
            case MVN: x = ~b; logic = true; break;
            default: {
                int p = k == RSB ? ~a : a, y = k == RSB ? b : k == SUB || k == SBC ? ~b : b, in = k == ADD ? 0 : k == ADC || k == SBC ? c : 1;
                long l = (p & 0xFFFFFFFFL) + (y & 0xFFFFFFFFL) + in;
                x = (int) l;
                if (s) { c = (int) (l >>> 32); v = ((p ^ x) & (y ^ x)) >>> 31; }
            }
        }
        if (s) { n = z = x; if (logic) c = carry; }
        if ((m & NOWRITE) == 0) set(d, x);
    }

    private static int unary(int k, int b) {
        switch (k) {
            case 0: return Integer.reverseBytes(b);
            case 1: return Integer.rotateRight(Integer.reverseBytes(b), 16);
            case 3: return (short) (Integer.reverseBytes(b) >>> 16);
            case 4: return Integer.numberOfLeadingZeros(b);
            default: return Integer.reverse(b);
        }
    }

    private void saturate(int d, int a, int k, int shiftType, int unsigned) {
        int n = k >> 8, w = k & 255;
        if (shiftType != 0 && n == 0) { fail("Simulator ne podržava SSAT16 i USAT16"); return; }
        long x = shiftType != 0 ? a >> n : a << n, lo = unsigned != 0 ? 0 : -(1L << w), hi = unsigned != 0 ? (1L << w) - 1 : (1L << w) - 1;
        if (x < lo) { x = lo; q = 1; } else if (x > hi) { x = hi; q = 1; }
        r[d] = (int) x;
    }

    /** SADD8, UADD16, QSUB8 i ostale koje rade nad delovima registra. op: 0 ADD8, 1 ADD16, 2 ASX, 4 SUB8, 5 SUB16, 6 SAX. */
    private void parallel(int d, int a, int b, int kind, int op) {
        boolean unsigned = (kind & 4) != 0;
        int mode = kind & 3, out = 0, g = 0, step = op == 0 || op == 4 ? 8 : 16, mask = step == 8 ? 255 : 0xFFFF;
        if (op == 3 || op == 7) { fail("Nepoznata instrukcija"); return; }
        for (int i = 0; i < 32; i += step) {
            int from = op == 2 || op == 6 ? 16 - i : i, x = a >>> i & mask, y = b >>> from & mask;
            if (!unsigned) { x = x << 32 - step >> 32 - step; y = y << 32 - step >> 32 - step; }
            boolean minus = op >= 4 && op != 6 || op == 2 && i == 0 || op == 6 && i == 16;
            int s = minus ? x - y : x + y;
            if (mode == 0 && (unsigned && !minus ? s > mask : s >= 0)) g |= (step == 8 ? 1 : 3) << i / 8;
            if (mode == 1) s = unsigned ? Math.max(0, Math.min(mask, s)) : Math.max(-(mask + 1 >> 1), Math.min(mask >> 1, s));
            if (mode == 2) s >>= 1;
            out |= (s & mask) << i;
        }
        if (mode == 0) ge = g;
        r[d] = out;
    }

    private int special(int k) {
        switch (k) {
            case 0: return apsr();
            case 1: case 2: case 3: return apsr() | ipsr;
            case 5: return ipsr;
            case 8: return psp() ? otherSp : r[13];
            case 9: return psp() ? r[13] : otherSp;
            case 16: return primask;
            case 17: case 18: return basepri;
            case 19: return faultmask;
            case 20: return control;
            default: return 0;
        }
    }

    private void special(int k, int x, int mask) {
        switch (k) {
            case 0: case 1: case 2: case 3: apsr(x, mask); break;
            case 8: if (psp()) otherSp = x & ~3; else r[13] = x & ~3; break;
            case 9: if (psp()) r[13] = x & ~3; else otherSp = x & ~3; break;
            case 16: primask = x & 1; break;
            case 17: basepri = x & 0xF0; break;
            case 18: if ((x & 0xF0) != 0 && (basepri == 0 || (x & 0xF0) < basepri)) basepri = x & 0xF0; break;
            case 19: faultmask = x & 1; break;
            case 20: { boolean was = psp(); control = x & 7; if (was != psp()) swapSp(); break; }
            default:
        }
        nvic.check = true; deadline = 0;
    }

    private boolean psp() { return (control & 2) != 0 && ipsr == 0; }
    private void swapSp() { int t = r[13]; r[13] = otherSp; otherSp = t; }

    private int branch(int x) {
        if (x >>> 28 == 15 && ipsr != 0) return leave(x);
        if ((x & 1) == 0) fail(x == 0 ? "Program poziva funkciju preko pokazivača koji je 0" : "Program skače na pogrešnu adresu 0x" + Integer.toHexString(x) + " (često posle upisa van niza)");
        return x & ~1;
    }

    private void enter(int number, int from) {
        boolean usedPsp = psp(), thread = ipsr == 0;
        boolean fp = (control & 4) != 0;
        int sp = r[13], frame = sp - (fp ? 104 : 32) & ~7, xpsr = apsr() | ipsr | 1 << 24 | (sp & 4) << 7;
        for (int i = 0; i < 4; i++) write32(frame + 4 * i, r[i]);
        write32(frame + 16, r[12]); write32(frame + 20, r[14]); write32(frame + 24, from); write32(frame + 28, xpsr);
        if (fp) { for (int i = 0; i < 16; i++) write32(frame + 32 + 4 * i, fpu.s[i]); write32(frame + 96, fpu.fpscr); control &= ~4; }
        r[13] = frame;
        if (usedPsp) swapSp();
        ipsr = number; if (depth++ == 0) since = cycles;
        r[14] = thread ? usedPsp ? 0xFFFFFFFD : 0xFFFFFFF9 : 0xFFFFFFF1;
        if (fp) r[14] &= ~16;
        nvic.pending[number] = false; nvic.active[number] = true; exclusive = false;
        r[15] = read32(nvic.vtor + 4 * number) & ~1;
        cycles += 12;
    }

    private int leave(int code) {
        nvic.done(ipsr); depth--;
        if (ipsr != 2) faultmask = 0;
        boolean toPsp = (code & 15) == 13;
        int frame = toPsp ? otherSp : r[13];
        for (int i = 0; i < 4; i++) r[i] = read32(frame + 4 * i);
        r[12] = read32(frame + 16); r[14] = read32(frame + 20);
        int pc = read32(frame + 24) & ~1, xpsr = read32(frame + 28), sp = frame + ((code & 16) == 0 ? 104 : 32) | xpsr >> 7 & 4;
        if ((code & 16) == 0) { for (int i = 0; i < 16; i++) fpu.s[i] = read32(frame + 32 + 4 * i); fpu.fpscr = read32(frame + 96); control |= 4; } else control &= ~4;
        if (toPsp) { otherSp = r[13]; r[13] = sp; control |= 2; } else { r[13] = sp; if ((code & 8) != 0) control &= ~2; }
        ipsr = xpsr & 511;
        apsr(xpsr, 3);
        cycles += 10; nvic.check = true; deadline = 0; exclusive = false;
        return pc;
    }

    // Memorija
    public int read32(int a) {
        int x = a - RAM;
        if ((a & 3) == 0) {
            if (x >= 0 && x < ram.length * 4) return ram[x >> 2];
            x = a - FLASH;
            if (x >= 0 && x < flash.length * 4) return flash[x >> 2];
            if (a >= 0 && a < flash.length * 4) return flash[a >> 2];
            return device(a, 4);
        }
        return read16(a) | read16(a + 2) << 16;
    }

    int read16(int a) { return (a & 1) != 0 ? read8(a) | read8(a + 1) << 8 : memory(a) ? read32(a & ~3) >>> (a & 2) * 8 & 0xFFFF : device(a, 2); }
    int read8(int a) { return memory(a) ? read32(a & ~3) >>> (a & 3) * 8 & 255 : device(a, 1); }

    private boolean memory(int a) { return a >= 0 && a < 0x40000000 && !(a >= 0x22000000); }

    private int device(int a, int size) {
        if (invalid(a)) { fail(bad("čita", a)); return 0; }
        if (a >>> 28 == 2 || a >>> 28 == 4) if ((a & 0x0E000000) == 0x02000000) return read32(alias(a)) >>> (a >> 2 & 31) & 1;
        if (a >>> 12 == 0xE000E && (a & 0xFFF) <= 0x18) activity++;      // SysTick zavisi od vremena
        if (a >>> 12 == 0xE000E) return nvic.read(a & ~3, cycles) >>> (a & 3) * 8 & (size == 4 ? -1 : (1 << size * 8) - 1);
        return bus.read(a, size, cycles);
    }

    /** Adrese na kojima na pravom cipu nema nicega: tamo procesor padne u HardFault. */
    private boolean invalid(int a) {
        return a >= 0 && a < 0x40000000 ? !(a < flash.length * 4 || a - FLASH >= 0 && a - FLASH < flash.length * 4 || a - RAM >= 0 && a - RAM < ram.length * 4 || a >>> 16 == 0x1FFF || a >>> 25 == 0x11)
            : a >>> 28 >= 6 && a >>> 28 < 14;
    }
    private String bad(String verb, int a) {
        if (r[13] - RAM < 512) return "Stek je pun (funkcija stalno poziva samu sebe, ili je lokalni niz prevelik)";
        return "Program " + verb + " adresu 0x" + Integer.toHexString(a) + ", gde nema memorije (" + (a - RAM >= ram.length * 4 && a - RAM < ram.length * 4 + 0x10000 ? "indeks van niza" : "pokazivač nije podešen, ili indeks van niza") + ")";
    }

    private static int alias(int a) { return a & 0xF0000000 | (a & 0x01FFFFFF) >> 5 & ~3; }     // bit-band

    void write32(int a, int x) {
        int o = a - RAM;
        if ((a & 3) != 0) { write16(a, x); write16(a + 2, x >> 16); return; }
        if (o >= 0 && o < ram.length * 4) {
            ram[o >> 2] = x;
            if (ramCode) { int i = flashHalves + (o >> 1); op[i] = op[i + 1] = 0; if (i > flashHalves) op[i - 1] = 0; }
            return;
        }
        device(a, 4, x);
    }

    void write16(int a, int x) {
        if ((a & 1) != 0) { write8(a, x); write8(a + 1, x >> 8); return; }
        if (memory(a)) { int s = (a & 2) * 8; write32(a & ~3, read32(a & ~3) & ~(0xFFFF << s) | (x & 0xFFFF) << s); } else device(a, 2, x);
    }

    void write8(int a, int x) {
        if (memory(a)) { int s = (a & 3) * 8; write32(a & ~3, read32(a & ~3) & ~(255 << s) | (x & 255) << s); } else device(a, 1, x);
    }

    private void device(int a, int size, int x) {
        deadline = 0;       // upis moze da promeni sledeci dogadjaj ili prekid
        if (invalid(a) || a >>> 16 == 0x1FFF) { fail(bad("upisuje", a)); return; }
        if (memory(a)) { oops.putIfAbsent(a >= 0 && a < flash.length * 4 ? "Program upisuje preko pokazivača koji nije podešen (adresa 0x" + Integer.toHexString(a) + ")" : "Program upisuje u flash (const), pa se ništa ne menja", inRare ? r[15] - 4 : r[15]); return; }
        if (a >>> 28 == 2 || a >>> 28 == 4) if ((a & 0x0E000000) == 0x02000000) {
            int t = alias(a), bit = a >> 2 & 31; write32(t, read32(t) & ~(1 << bit) | (x & 1) << bit); return;
        }
        if (a >>> 12 == 0xE000E) {
            int s = (a & 3) * 8;
            if (size != 4) x = (a & 0xFFF) >= 0x400 ? nvic.read(a & ~3, cycles) & ~((1 << size * 8) - 1 << s) | (x & (1 << size * 8) - 1) << s : (x & (1 << size * 8) - 1) << s;
            activity++;
            nvic.write(a & ~3, x, cycles);
            return;
        }
        bus.write(a, size, x, cycles);
    }

    public void interrupt(int irq) { nvic.pend(16 + irq); }
}
