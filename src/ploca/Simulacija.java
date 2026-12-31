package ploca;

import cip.*;
import java.io.*;
import java.util.*;

/** Pokrece shield u pravom vremenu, u svojoj niti. Sve metode smeju da se zovu iz bilo koje niti. */
public final class Simulacija {
    /** Sta prozor treba da prikaze. */
    public static final class Stanje {
        public File program;
        public String problem;                              // zasto program ne radi, ili null
        public double seconds, speed = 1;
        public long clock;
        public final double[] light = new double[4];        // 0-1, prosek od proslog citanja
        public final String[] led = new String[4];
        public boolean button, a, b, encoderOn;
        public int count, top, baud;
        public String text = "";                            // novo sa UART-a
        public boolean debugging, halted;
        public String place;                               // gde je program stao, ili null
        public String file; public int line;               // isto to, za otvaranje u editoru
        public List<String> warnings = new ArrayList<>();
        private final long[] lit = new long[4];
        private long cycles;
        private Shield of;
    }

    /** Signali za grafik: koliki deo svake milisekunde je pin bio na 1. */
    public static final int SIGNALS = 6, KEEP = 10_000;
    private static final int[][] SIGNAL = {{Mcu.A, 9}, {Mcu.A, 8}, {Mcu.B, 10}, {Mcu.A, 6}, {Mcu.B, 4}, {Mcu.B, 5}};
    private final float[][] signal = new float[SIGNALS][KEEP];
    private final long[] highBefore = new long[SIGNALS];
    private long samples, cyclesBefore;

    private Shield shield;
    private Izvor source;
    private Gdb gdb, reader;
    private double started;     // kad je pritisnut reset; vreme cipa tece i preko njega
    private boolean debugging, halted;
    private File program;
    private long stamp;
    private String problem;
    private int bounce = 1, terminal = 115200;
    private double startSim, speed = 1;
    private long startReal;
    private final StringBuilder text = new StringBuilder();
    private boolean closed;
    private boolean newer;      // preveden je ponovo, a Debug i dalje drzi staru verziju
    private String said;        // poruka iz dela koji zna za CubeIDE

    public Simulacija() {
        Thread t = new Thread(this::loop, "Nucleo simulator");
        t.setDaemon(true);
        t.start();
    }

    public synchronized void load(File file) {
        program = file; stamp = file.lastModified(); problem = said = null; newer = false; text.setLength(0);
        try {
            Shield s = new Shield();
            s.bounce = bounce;
            Elf.load(s.mcu, file);
            s.mcu.serial = (v, baud) -> { if (text.length() < 100_000) text.append(show(Usart.heard(v, baud, terminal))); };
            s.mcu.reset(); started = s.mcu.nanos();
            shield = s; source = new Izvor(file); probes(); samples = 0; cyclesBefore = 0; Arrays.fill(highBefore, 0); halted = debugging;
        } catch (IOException e) { shield = null; problem = e.getMessage() == null || e instanceof java.nio.file.NoSuchFileException ? "Nema fajla " + file.getName() + ". Prevedi projekat (čekić)." : e.getMessage(); }
        sync();
        notifyAll();
    }

    public synchronized void say(String s) { said = s; }

    private static String show(int c) { c &= 255; return c == 10 ? "\n" : c == 13 ? "" : c < 32 || c > 126 ? "·" : String.valueOf((char) c); }

    /** Ponovo ucita program ako ga je IDE u medjuvremenu preveo. Vraca true ako jeste. */
    public synchronized boolean reloadIfBuilt() {
        if (program == null) return false;
        long t = program.lastModified();
        if (debugging) { newer = t != 0 && t != stamp; return false; }
        if (t == 0 || t == stamp || System.currentTimeMillis() - t < 700) return false;      // jos se pise
        load(program);
        return true;
    }

    public synchronized void close() { closed = true; if (gdb != null) gdb.close(); if (reader != null) reader.close(); notifyAll(); }
    /** Crno dugme. Dok debager drzi program zaustavljen ne radi nista, jer bi debager pokazivao staro stanje. */
    public synchronized void reset() { if (shield != null && !(debugging && halted)) restart(); }
    synchronized void restart() { if (shield == null) return; shield.mcu.reset(); started = shield.mcu.nanos(); probes(); sync(); notifyAll(); }

    /** Mesta na koja ispravan program ne stize. */
    private void probes() {
        int a = source.function("Error_Handler"), b = source.function("Default_Handler");
        if (a != 0) shield.mcu.cpu.probe(a, ERROR);
        if (b != 0) shield.mcu.cpu.probe(b, NO_HANDLER);
    }
    private static final String ERROR = "error", NO_HANDLER = "default";
    private static final String[] IRQ = new String[96];
    static {
        String[] first = {"WWDG", "PVD", "TAMP_STAMP", "RTC_WKUP", "FLASH", "RCC", "EXTI0", "EXTI1", "EXTI2", "EXTI3", "EXTI4", "DMA1_Stream0", "DMA1_Stream1", "DMA1_Stream2", "DMA1_Stream3", "DMA1_Stream4", "DMA1_Stream5", "DMA1_Stream6", "ADC"};
        System.arraycopy(first, 0, IRQ, 0, first.length);
        String[] rest = {"EXTI9_5", "TIM1_BRK_TIM9", "TIM1_UP_TIM10", "TIM1_TRG_COM_TIM11", "TIM1_CC", "TIM2", "TIM3", "TIM4", "I2C1_EV", "I2C1_ER", "I2C2_EV", "I2C2_ER", "SPI1", "SPI2", "USART1", "USART2", null, "EXTI15_10", "RTC_Alarm"};
        System.arraycopy(rest, 0, IRQ, 23, rest.length); IRQ[50] = "TIM5"; IRQ[51] = "SPI3"; IRQ[71] = "USART6";
    }

    // Debager

    /** Port za GDB. Prvi poziv otvara vezu. */
    public synchronized int debugPort() throws IOException { if (gdb == null) gdb = new Gdb(this, false); return gdb.port(); }
    /** Ulaz koji samo cita dok program radi. */
    public synchronized int readerPort() throws IOException { if (reader == null) reader = new Gdb(this, true); return reader.port(); }
    synchronized int mainAddress() { int a = source == null ? 0 : source.function("main"); return a == 0 ? 0x08000000 : a & ~1; }
    synchronized void attach() { debugging = true; halted = true; if (shield != null) restart(); }
    synchronized void detach() { debugging = halted = false; if (shield != null) shield.mcu.cpu.clearDebug(); sync(); notifyAll(); }
    synchronized void breakpoint(int address, boolean on) { if (shield != null) shield.mcu.cpu.breakpoint(address, on); }
    synchronized boolean watch(int address, int size, boolean on) { return shield != null && shield.mcu.cpu.watch(address, size, on); }
    synchronized byte[] memory(int address, int size) { return shield == null ? null : shield.mcu.bytes(address, size); }
    synchronized boolean memory(int address, byte[] data) { return shield != null && shield.mcu.put(address, data); }
    /** 0-15, 16 xPSR, 17-48 s0-s31, 49 FPSCR. */
    synchronized int register(int i) { if (shield == null) return 0; Cpu c = shield.mcu.cpu; return i < 16 ? c.r[i] : i == 16 ? c.xpsr() : c.fp(i - 17); }
    synchronized void register(int i, int x) { if (shield == null) return; Cpu c = shield.mcu.cpu; if (i < 16) c.r[i] = i == 15 ? x & ~1 : x; else if (i == 16) c.xpsr(x); else c.fp(i - 17, x); }
    synchronized void go(boolean step, int from, int to) {
        if (shield == null) { gdb.stopped(11, ""); return; }
        shield.mcu.cpu.resume(step, from, to); halted = false;
        if (step) { advance(shield.mcu.nanos() + 1e6); check(); }        // korak je gotov odmah, bez cekanja na nit
        if (!halted) { sync(); notifyAll(); }
    }
    synchronized void interrupt() { if (!halted) { halted = true; gdb.stopped(2, ""); } }
    private void check() {
        if (!debugging || halted || shield == null) return;
        Cpu c = shield.mcu.cpu;
        if (c.fault() != null) { halted = true; gdb.stopped(11, ""); }
        else if (c.stop != null) { halted = true; gdb.stopped(5, c.stop); }
    }

    /** Radi do zadatog vremena i usput belezi signale, svake milisekunde. */
    private void advance(double until) {
        Mcu m = shield.mcu;
        while (true) {
            double next = (samples + 1) * 1e6;
            shield.run(Math.min(until, next));
            if (m.nanos() < next) return;
            long dt = m.cpu.cycles - cyclesBefore; cyclesBefore = m.cpu.cycles;
            int at = (int) (samples++ % KEEP);
            for (int i = 0; i < SIGNALS; i++) { long h = m.highTime(SIGNAL[i][0], SIGNAL[i][1]); signal[i][at] = dt <= 0 ? 0 : Math.max(0, Math.min(1, (float) (h - highBefore[i]) / dt)); highBefore[i] = h; }
            if (m.nanos() >= until || m.cpu.stop != null || m.cpu.fault() != null) return;
        }
    }
    /** Poslednjih n milisekundi, najnovija na kraju; vraca koliko ih stvarno ima. */
    public synchronized int signals(float[][] to, int n) {
        int have = (int) Math.min(Math.min(n, KEEP), samples);
        for (int i = 0; i < SIGNALS; i++) for (int k = 0; k < have; k++) to[i][n - have + k] = signal[i][(int) ((samples - have + k) % KEEP)];
        return have;
    }

    /** {ucestanost u Hz, udeo na 1} ako signalom upravlja PWM, inace null. */
    public synchronized double[] pwm(int i) { return shield == null || i > 2 ? null : shield.mcu.pwm(SIGNAL[i][0], SIGNAL[i][1]); }

    /** Imena i trenutne vrednosti globalnih i static promenljivih. */
    public synchronized List<String[]> variables() {
        List<String[]> l = new ArrayList<>();
        if (shield != null) for (Izvor.Promenljiva v : source.variables) { byte[] b = shield.mcu.bytes(v.address, v.bytes()); if (b != null) l.add(new String[] {v.name, v.show(b), v.file}); }
        return l;
    }
    public synchronized void press(boolean on) { if (shield != null) shield.press(on); }
    public synchronized void blue(boolean on) { if (shield != null) shield.blue(on); }
    public synchronized void turn(int n) { if (shield != null) shield.turn(n); }
    public synchronized void bounce(int mode) { bounce = mode; if (shield != null) shield.bounce = mode; }
    public synchronized void terminal(int baud) { terminal = baud; }
    public synchronized void send(String s) { if (shield != null) shield.mcu.send(s.getBytes(java.nio.charset.StandardCharsets.UTF_8), terminal); }
    public synchronized List<Shield.Check> why(int what) {
        List<Shield.Check> l = shield == null ? new ArrayList<>() : shield.why(what);
        if (shield != null && what == Shield.UART) l.add(new Shield.Check(sameBaud(), "Brzina programa (" + shield.mcu.serialBaud() + ") i terminala (" + terminal + ") je ista"));
        return l;
    }

    private boolean sameBaud() { return Math.abs((double) shield.mcu.serialBaud() / terminal - 1) < 0.04; }
    private void sync() { startReal = System.nanoTime(); startSim = shield == null ? 0 : shield.mcu.nanos(); }

    /** Novo stanje; proslo sluzi da se izracuna prosecna svetlost izmedju dva crtanja. */
    public synchronized Stanje read(Stanje old) {
        Stanje s = new Stanje();
        s.program = program; s.problem = problem; s.speed = speed;
        s.text = text.toString(); text.setLength(0);
        if (shield == null) return s;
        Mcu m = shield.mcu;
        s.of = shield; s.cycles = m.cpu.cycles; s.seconds = (m.nanos() - started) / 1e9; s.clock = m.clock();
        s.debugging = debugging; s.halted = debugging && halted;
        if (m.cpu.fault() != null) s.problem = "Program se srušio. " + m.cpu.fault() + ".";
        if (m.cpu.fault() != null || s.halted) {
            int pc = m.cpu.fault() != null ? m.cpu.faultPc() : m.cpu.r[15];
            if (source.line(pc) == null && m.cpu.fault() != null) pc = m.cpu.r[14] - 2 & ~1;       // skok u prazno: pokazi ko je pozvao
            Object[] l = source.line(pc);
            s.place = source.where(pc);
            if (l != null) { s.file = (String) l[0]; s.line = (Integer) l[1]; }
        }
        for (Map.Entry<String, Integer> e : m.cpu.oops.entrySet()) {
            if (e.getKey() == NO_HANDLER) { String n = m.cpu.handler() >= 16 ? IRQ[m.cpu.handler() - 16] : null; s.warnings.add("Program stoji: stigao je prekid" + (n == null ? "" : " " + n) + ", a nema svoju funkciju" + (n == null ? "" : " " + n + "_IRQHandler") + ". Uključi ga u CubeMX-u (NVIC) i ponovo generiši kod."); }
            else if (e.getKey() == ERROR) s.warnings.add("Pozvan je Error_Handler: neko podešavanje nije uspelo (" + source.where(e.getValue() - 2 & ~1) + ").");
            else s.warnings.add(e.getKey() + ": " + source.where(e.getValue()) + ".");
        }
        if (m.cpu.inHandler() > m.clock() && !m.cpu.oops.containsKey(NO_HANDLER) && !s.halted) s.warnings.add("Program se zaglavio u prekidu (" + source.where(m.cpu.r[15]) + "). U prekidu ne sme da se čeka, npr. HAL_Delay.");
        boolean same = old != null && old.of == shield;
        for (int i = 0; i < 4; i++) {
            s.lit[i] = shield.lit(i); s.led[i] = shield.describe(i);
            long dt = s.cycles - (same ? old.cycles : 0);
            s.light[i] = dt > 0 ? (double) (s.lit[i] - (same ? old.lit[i] : 0)) / dt : same ? old.light[i] : 0;
        }
        s.button = m.level(Mcu.A, 6); s.a = m.level(Mcu.B, 4); s.b = m.level(Mcu.B, 5);
        int t = 0x40000400, mode = m.peek(t + 8) & 7;
        s.count = m.peek(t + 0x24); s.top = m.peek(t + 0x2C); s.encoderOn = mode >= 1 && mode <= 3 && (m.peek(t) & 1) != 0;
        boolean uart = (m.peek(0x4000440C) & 0x2000) != 0;
        s.baud = uart ? m.serialBaud() : 0;
        s.warnings.addAll(m.notes());
        if (s.seconds > 0.3 && s.clock != 84_000_000) s.warnings.add("Takt je " + s.clock / 1000000 + " MHz umesto 84, pa su sva vremena drugačija.");
        if (uart && !sameBaud()) s.warnings.add("Brzina UART-a u programu i u terminalu nije ista.");
        if (said != null) s.warnings.add(said);
        if (debugging && newer) s.warnings.add("Program je u međuvremenu ponovo preveden, a ovde radi stara verzija. Klikni ponovo Debug u kartici.");
        if (m.serialLost() > 0) s.warnings.add("Program nije primio " + m.serialLost() + " znakova (prijem nije uključen).");
        if (speed < 0.9) s.warnings.add("Računar ne stiže: simulacija ide na " + Math.round(speed * 100) + " % prave brzine.");
        return s;
    }

    /** Greska u samom simulatoru zaustavi samo taj program: sledece pokretanje opet radi. */
    private void loop() {
        while (true) try { work(); return; }
        catch (InterruptedException e) { return; }
        catch (RuntimeException | StackOverflowError e) {
            StackTraceElement[] t = e.getStackTrace();
            synchronized (this) { shield = null; problem = "Greška u simulatoru, ne u tvom programu: " + e + (t.length > 0 ? " (" + t[0] + ")" : "") + ". Pokreni program ponovo."; }
        }
    }
    private void work() throws InterruptedException {
            long mark = System.nanoTime(); double markSim = 0; Shield markOf = null;
            while (true) {
                synchronized (this) {
                    while (!closed && (shield == null || halted || shield.mcu.cpu.fault() != null)) { wait(); sync(); markOf = null; }      // pauza se ne racuna u brzinu
                    if (closed) return;
                    double now = shield.mcu.nanos(), goal = startSim + (System.nanoTime() - startReal);
                    if (goal - now > 1e8) { sync(); goal = now + 2e7; }      // racunar je spavao ili ne stize: ne jurimo propusteno
                    advance(Math.min(goal, now + 2e7)); check();
                    long real = System.nanoTime();
                    if (markOf != shield) { markOf = shield; mark = real; markSim = shield.mcu.nanos(); speed = 1; }
                    else if (real - mark > 1_000_000_000L) { speed = (shield.mcu.nanos() - markSim) / (real - mark); mark = real; markSim = shield.mcu.nanos(); }
                }
                Thread.sleep(4);
            }
    }
}
