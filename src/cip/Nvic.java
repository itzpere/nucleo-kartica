package cip;

/** Prekidi, SysTick i sistemski registri (0xE000E000). */
final class Nvic {
    static final int COUNT = 16 + 96, THREAD = 256;
    final boolean[] pending = new boolean[COUNT], active = new boolean[COUNT], line = new boolean[COUNT], enabled = new boolean[COUNT];
    final int[] priority = new int[COUNT];
    int vtor = 0x08000000;
    boolean check, resetRequested;
    private int aircr, scr, ccr = 0x200, shcsr, cpacr, demcr;
    private int ctrl, load, valAtStop;
    private long wrap = Long.MAX_VALUE;     // takt u kome SysTick stize do nule

    Nvic() { for (int i = 0; i < 16; i++) enabled[i] = true; priority[2] = -2; priority[3] = -1; }

    boolean fpuEnabled() { return (cpacr >> 20 & 15) == 15; }

    void pend(int n) { pending[n] = true; check = true; }

    /** Zahtev periferije. Dok je podignut, prekid se posle izlaska ponavlja (zato se zastavica mora obrisati). */
    void line(int n, boolean on) { if (on && !line[n]) pend(n); line[n] = on; }
    void done(int n) { active[n] = false; if (line[n]) pending[n] = true; check = true; }

    private int group(int p) { int g = (aircr >> 8 & 7) + 1; return p < 0 ? p : g > 7 ? 0 : p >> g << g; }

    /** Najvazniji prekid koji sme da prekine trenutni posao, ili 0. */
    int pick(int primask, int faultmask, int basepri) {
        int best = 0, prio = THREAD;
        for (int i = 2; i < COUNT; i++) if (pending[i] && enabled[i] && priority[i] < prio) { best = i; prio = priority[i]; }
        if (best == 0) return 0;
        int now = current();
        if (basepri != 0) now = Math.min(now, group(basepri));
        if (primask != 0) now = Math.min(now, 0);
        if (faultmask != 0) now = Math.min(now, -1);
        return group(prio) < now ? best : 0;
    }

    int current() {
        int now = THREAD;
        for (int i = 2; i < COUNT; i++) if (active[i]) now = Math.min(now, group(priority[i]));
        return now;
    }

    // SysTick
    private int scale() { return (ctrl & 4) != 0 ? 1 : 8; }
    long nextEvent() { return wrap; }

    void advance(long now) {
        while (now >= wrap) {
            ctrl |= 1 << 16;
            if ((ctrl & 2) != 0) pend(15);
            wrap = load == 0 ? Long.MAX_VALUE : wrap + (load + 1L) * scale();
        }
    }

    /** Kao read, ali ne brise zastavicu SysTick-a. */
    int peek(int a, long now) { return (a & 0xFFF) == 0x010 ? ctrl : read(a, now); }

    int read(int a, long now) {
        int o = a & 0xFFF;
        if (o >= 0x100 && o < 0x400) {
            boolean[] f = (o & 0x300) == 0x100 ? enabled : (o & 0x300) == 0x200 ? pending : active;
            int v = 0, n = 16 + (o & 0x7F) * 8;
            for (int i = 0; i < 32 && n + i < COUNT; i++) if (f[n + i]) v |= 1 << i;
            return v;
        }
        if (o >= 0x400 && o < 0x400 + COUNT - 16) return prios(16 + o - 0x400);
        switch (o) {
            case 0x010: { int v = ctrl; ctrl &= ~(1 << 16); return v; }
            case 0x014: return load;
            case 0x018: return wrap == Long.MAX_VALUE ? valAtStop : (int) ((wrap - now) / scale());
            case 0xD00: return 0x410FC241;
            case 0xD04: return (pending[15] ? 1 << 26 : 0) | (pending[14] ? 1 << 28 : 0);
            case 0xD08: return vtor;
            case 0xD0C: return 0xFA050000 | aircr;
            case 0xD10: return scr;
            case 0xD14: return ccr;
            case 0xD18: case 0xD1C: case 0xD20: return prios(o - 0xD14);
            case 0xD24: return shcsr;
            case 0xD88: return cpacr;
            case 0xDFC: return demcr;
            case 0xF34: return 0xC0000000;     // FPCCR: automatsko cuvanje FPU registara
            default: return 0;
        }
    }

    void write(int a, int v, long now) {
        int o = a & 0xFFF;
        check = true;
        if (o >= 0x100 && o < 0x300) {
            boolean[] f = o < 0x200 ? enabled : pending;
            int n = 16 + (o & 0x7F) * 8;
            for (int i = 0; i < 32 && n + i < COUNT; i++) if ((v >> i & 1) != 0) f[n + i] = (o & 0x80) == 0 || o >= 0x200 && line[n + i] && !active[n + i];
            return;
        }
        if (o >= 0x400 && o < 0x400 + COUNT - 16) { prios(16 + o - 0x400, v); return; }
        switch (o) {
            case 0x010: {
                int val = read(0xE000E018, now);
                boolean was = (ctrl & 1) != 0;
                ctrl = ctrl & 1 << 16 | v & 7;
                if ((v & 1) == 0) { valAtStop = val; wrap = Long.MAX_VALUE; }
                else if (!was) wrap = load == 0 ? Long.MAX_VALUE : now + (val == 0 ? load + 1L : val) * scale();
                break;
            }
            case 0x014: load = v & 0xFFFFFF; break;
            case 0x018: ctrl &= ~(1 << 16); valAtStop = 0; if ((ctrl & 1) != 0 && load != 0) wrap = now + (load + 1L) * scale(); break;
            case 0xD04: if (v << 3 < 0) pend(14); if (v << 4 < 0) pending[14] = false; if (v << 5 < 0) pend(15); if (v << 6 < 0) pending[15] = false; break;
            case 0xD08: vtor = v & ~0x7F; break;
            case 0xD0C: if (v >>> 16 == 0x5FA) { aircr = v & 0x700; if ((v & 4) != 0) resetRequested = true; } break;
            case 0xD10: scr = v; break;
            case 0xD14: ccr = v; break;
            case 0xD18: case 0xD1C: case 0xD20: prios(o - 0xD14, v); break;
            case 0xD24: shcsr = v; break;
            case 0xD88: cpacr = v; break;
            case 0xDFC: demcr = v; break;
            case 0xF00: if ((v & 511) + 16 < COUNT) pend((v & 511) + 16); break;
            default:
        }
    }

    private int prios(int n) { int v = 0; for (int i = 0; i < 4 && n + i < COUNT; i++) if (n + i > 3) v |= priority[n + i] << 8 * i; return v; }
    private void prios(int n, int v) { for (int i = 0; i < 4 && n + i < COUNT; i++) if (n + i > 3) priority[n + i] = v >> 8 * i & 0xF0; }
}
