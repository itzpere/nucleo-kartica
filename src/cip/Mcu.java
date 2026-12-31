package cip;

import java.util.*;

/**
 * STM32F401RE: jedina klasa koju ostatak programa treba da koristi.
 * Spolja se vide samo flash, pinovi, serijska veza i vreme. Nije za vise niti odjednom.
 */
public final class Mcu implements Bus {
    public static final int A = 0, B = 1, C = 2, FLASH_BYTES = 512 << 10, RAM_BYTES = 96 << 10;
    private static final long PAGE = 0x400;

    /** Bajt koji je program poslao na USB (USART2, PA2) i brzina kojom ga je poslao. */
    public interface Serial { void received(int value, int baud); }

    public final Cpu cpu = new Cpu(this, FLASH_BYTES, RAM_BYTES);
    public Serial serial = (v, baud) -> { };

    Rcc rcc; Exti exti;
    private Gpio[] ports;
    private Timer[] timers;
    private Usart[] usarts;
    private Device[] active;                // imaju dogadjaje u vremenu
    private final Map<Integer, Slot> map = new HashMap<>();
    private final Map<Integer, Integer> plain = new HashMap<>();
    private final int[] lines = new int[96];
    private final Set<String> notes = new LinkedHashSet<>();
    private long next, hclk = Rcc.HSI, clockBase, cycleBase0;
    private double nanoBase;

    private static final class Slot {
        final Device device; final String name; final int bus, bit;
        Slot(Device d, String name, int bus, int bit) { device = d; this.name = name; this.bus = bus; this.bit = bit; }
    }

    public Mcu() { build(); }

    private void build() {
        Gpio[] old = ports;
        map.clear(); plain.clear(); Arrays.fill(lines, 0);
        rcc = new Rcc(this); exti = new Exti(this);
        timers = new Timer[12]; ports = new Gpio[8]; usarts = new Usart[7];
        List<Device> list = new ArrayList<>();
        int[][] t = {{1, 0x40010000, 0x44, 0}, {2, 0x40000000, 0x40, 0}, {3, 0x40000400, 0x40, 1}, {4, 0x40000800, 0x40, 2}, {5, 0x40000C00, 0x40, 3},
            {9, 0x40014000, 0x44, 16}, {10, 0x40014400, 0x44, 17}, {11, 0x40014800, 0x44, 18}};
        for (int[] x : t) { list.add(timers[x[0]] = new Timer(this, x[0])); timers[x[0]].clock(cpu.cycles); put(x[1], timers[x[0]], "TIM" + x[0], x[2], x[3]); }
        int[][] u = {{1, 0x40011000, 0x44, 4}, {2, 0x40004400, 0x40, 17}, {6, 0x40011400, 0x44, 5}};
        for (int[] x : u) { list.add(usarts[x[0]] = new Usart(this, x[0])); put(x[1], usarts[x[0]], "USART" + x[0], x[2], x[3]); }
        for (int p : new int[] {0, 1, 2, 3, 4, 7}) {
            ports[p] = new Gpio(this, p);
            put(0x40020000 + p * 0x400, ports[p], "GPIO" + (char) ('A' + p), 0x30, p);
            if (old != null) ports[p].copyInputs(old[p]);
        }
        put(0x40023800, rcc, "RCC", -1, 0);
        put(0x40013800, exti.syscfg, "SYSCFG", 0x44, 14);
        put(0x40013C00, exti, "EXTI", -1, 0);
        active = list.toArray(new Device[0]);
        for (Gpio g : ports) if (g != null) g.update(cpu.cycles);
        plain.put(0x40007000, 0x8000); plain.put(0x40007004, 0x4000);       // PWR: napon spreman
        plain.put(0x40023C10, 0x80000000); plain.put(0x40023C14, 0x0FFFAAED);
        plain.put(0xE0042000, 0x10006433);                                  // DBGMCU: F401xD/E
        for (int i = 0; i < 3; i++) plain.put(0x1FFF7A10 + 4 * i, 0x51A0 + i);
        plain.put(0x1FFF7A20, 512 << 16);
        clockChanged(cpu.cycles);
        next = 0;
    }

    private void put(int address, Device d, String name, int bus, int bit) { map.put(address, new Slot(d, name, bus, bit)); }

    // Za ostatak programa

    /** Upisuje .elf ili .bin deo u flash ili RAM. */
    public void load(int address, byte[] data) { cpu.load(address, data); }

    /** Crno dugme RESET, ili pocetak posle ukljucenja. */
    public void reset() { reset(0x04000000); }

    private void reset(int cause) { cpu.clear(); build(); rcc.resetCause(cause); cpu.reset(); }

    /** Radi zadato vreme (u nanosekundama od ukljucenja, vidi nanos()). */
    public void run(double untilNanos) {
        while (cpu.fault() == null && cpu.stop == null) {
            double left = untilNanos - nanos();
            if (left <= 0) return;
            long before = hclk;
            cpu.run(cpu.cycles + Math.max(1, (long) Math.ceil(Math.min(left, before == Rcc.HSI ? 1e5 : 1e8) * hclk / 1e9)));
            if (cpu.resetRequested()) reset(0x14000000);
        }
    }

    public double nanos() { return nanoBase + (cpu.cycles - clockBase) * 1e9 / hclk; }
    public long clock() { return hclk; }

    /** Spolja postavlja pin: 1 = 3,3 V, 0 = masa, -1 = nista nije spojeno. */
    public void drive(int port, int pin, int value) { ports[port].drive(pin, value, cpu.cycles); next = 0; }
    public boolean level(int port, int pin) { return ports[port].level(pin, cpu.cycles); }
    /** Taktovi koje je pin proveo na 1; udeo u proteklim taktovima je jacina LED diode. */
    public long highTime(int port, int pin) { return ports[port].highTime(pin, cpu.cycles); }
    /** {ucestanost, udeo na 1} ako pinom upravlja tajmer koji radi, inace null. */
    public double[] pwm(int port, int pin) { return ports[port].pwm(pin, cpu.cycles); }
    /** Registar bez ikakvih posledica po program; 0 ako periferija nema takt. */
    public int peek(int address) {
        Slot s = map.get(address & ~(int) (PAGE - 1));
        return s == null ? plain.getOrDefault(address, 0) : rcc.enabled(s.bus, s.bit) ? s.device.peek(address & (int) PAGE - 1, cpu.cycles) : 0;
    }
    /** Za debager: bajtovi iz memorije ili periferija bez posledica, ili null ako tu nema nicega. */
    public byte[] bytes(int address, int size) {
        byte[] b = new byte[size];
        for (int i = 0; i < size; i++) {
            int a = address + i; Integer x = cpu.peek8(a);
            if (x == null && (a >>> 28 == 4 || a >>> 12 == 0xE0042 || a >>> 16 == 0x1FFF)) x = peek(a & ~3) >>> (a & 3) * 8;
            if (x == null && a >>> 12 == 0xE000E) x = cpu.nvic.peek(a & ~3, cpu.cycles) >>> (a & 3) * 8;
            if (x == null) return null;
            b[i] = (byte) (int) x;
        }
        return b;
    }
    /** Za debager: upis u RAM, flash ili registar. */
    public boolean put(int address, byte[] data) {
        if (data.length == 0) return true;
        if (cpu.peek8(address) != null && cpu.peek8(address + data.length - 1) != null) { cpu.poke(address, data); return true; }
        if (address >>> 28 != 4 && address >>> 12 != 0xE000E || data.length > 4 || (address & 3) + data.length > 4) return false;
        int v = 0; for (int i = 0; i < data.length; i++) v |= (data[i] & 255) << 8 * i;
        if (address >>> 28 == 4) write(address, data.length, v, cpu.cycles); else if (data.length == 4) cpu.nvic.write(address, v, cpu.cycles); else return false;
        return true;
    }
    public int serialBaud() { return usarts[2].baud(); }
    public void send(byte[] data, int baud) { usarts[2].send(data, baud, cpu.cycles); next = 0; }
    public int serialLost() { return usarts[2].lost; }
    /** Sta program koristi, a na ovom cipu nije ukljuceno ili simulator ne podrzava. */
    public Collection<String> notes() { return Collections.unmodifiableSet(notes); }

    // Za periferije

    Timer timer(int n) { return timers[n]; }
    void changed() { next = 0; }
    /** Tajmer je poceo ili prestao da upravlja nekim pinom. */
    void pins(long now) { for (Gpio g : ports) if (g != null) g.update(now); }
    void unsupported(String what) { notes.add("Simulator ne podržava: " + what); }

    void line(int irq, int source, boolean on) {
        int x = on ? lines[irq] | 1 << source : lines[irq] & ~(1 << source);
        if (x == lines[irq]) return;
        cpu.nvic.line(16 + irq, x != 0);
        lines[irq] = x;
    }

    /** Reset samo jedne periferije, kao u HAL_TIM_Base_DeInit. Bitovi su isti kao za ukljucivanje takta. */
    void resetDevices(int bus, int bits, long now) {
        for (Slot s : map.values()) if (s.bus == bus && (bits >> s.bit & 1) != 0) s.device.reset(now);
        next = 0;
    }

    void clockChanged(long now) {
        nanoBase = nanos(); clockBase = now;
        hclk = rcc.hclk();
        for (Timer t : timers) if (t != null) t.clock(now);
    }

    void transmitted(Usart u, int value) { if (u.number == 2 && ports[0].mode(2) == 2 && ports[0].alternate(2) == 7) serial.received(value, u.baud()); }
    boolean receives(Usart u) { return u.number == 2 && ports[0].mode(3) == 2 && ports[0].alternate(3) == 7; }

    // Za procesor

    private Slot slot(int a) {
        Slot s = map.get((int) (a & ~(PAGE - 1)));
        if (s == null || rcc.enabled(s.bus, s.bit)) return s;
        notes.add(s.name + " nema uključen takt u RCC-u, pa ne radi");
        return s;
    }

    public int read(int a, int size, long now) {
        int w = a & ~3, v;
        Slot s = slot(a);
        if (s != null) v = rcc.enabled(s.bus, s.bit) ? s.device.read(a & (int) PAGE - 1 & ~3, now) : 0;
        else if (w == 0xE0001004) { cpu.activity++; v = (int) (now - cycleBase0); }     // DWT->CYCCNT
        else v = plain.getOrDefault(w, 0);
        return size == 4 ? v : v >>> (a & 3) * 8 & (1 << size * 8) - 1;
    }

    public void write(int a, int size, int v, long now) {
        int w = a & ~3, o = a & (int) PAGE - 1 & ~3;
        Slot s = slot(a);
        if (s != null && !rcc.enabled(s.bus, s.bit)) return;
        if (size != 4) {
            int shift = (a & 3) * 8, m = (1 << size * 8) - 1 << shift;
            v = (s != null ? s.device.peek(o, now) : plain.getOrDefault(w, 0)) & ~m | v << shift & m;
        }
        if (s != null) { s.device.write(o, v, now); next = 0; return; }
        if (w == 0xE0001004) { cycleBase0 = now - v; cpu.activity++; return; }
        if (w >= 0x40000000 && w < 0x60000000) other(w, v);
        Integer old = plain.put(w, v);
        if (old == null ? v != 0 : old != v) cpu.activity++;
    }

    private void other(int w, int v) {
        int page = w & ~0x3FF;
        String name = page == 0x40012000 ? "ADC" : page == 0x40003000 ? "IWDG" : page == 0x40002C00 ? "WWDG" : page == 0x40013000 || page == 0x40003800 || page == 0x40003C00 || page == 0x40013400 ? "SPI"
            : page >= 0x40005400 && page <= 0x40005C00 ? "I2C" : page == 0x40026000 || page == 0x40026400 ? "DMA" : page == 0x40002800 ? "RTC"
            : page == 0x40023C00 && (w & 0xFF) == 0x10 && (v & 0x80000000) == 0 ? "upis u flash iz programa" : null;
        if (name != null && v != 0) unsupported(name);
    }

    /** Racuna se samo kad je neka periferija dirana, jer se pita posle svakog upisa. */
    public long nextEvent() {
        if (next == 0) { next = Long.MAX_VALUE; for (Device d : active) next = Math.min(next, d.next()); }
        return next;
    }

    public void advance(long now) {
        if (now < nextEvent()) return;
        for (Device d : active) if (now >= d.next()) d.advance(now);
        next = 0;
    }
}
