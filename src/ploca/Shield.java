package ploca;

import cip.*;
import java.util.*;

/** Ispitni shield na Nucleo ploci: sta je na kom pinu i kako se ponasaju kontakti. */
public final class Shield {
    public static final int RED = 0, YELLOW = 1, GREEN = 2, LD2 = 3, BUTTON = 4, ENCODER = 5, UART = 6;
    private static final int[][] LED = {{Mcu.A, 9}, {Mcu.A, 8}, {Mcu.B, 10}, {Mcu.A, 5}};
    private static final int QUARTER = 1_500_000;       // ns izmedju dve promene kad se dugme okrece

    public final Mcu mcu = new Mcu();
    /** 0 = bez poskakivanja, 1 = poskakuje, 2 = los kontakt. */
    public int bounce = 1;

    private static final class Change {
        final double at; final int port, pin, value;
        Change(double at, int port, int pin, int value) { this.at = at; this.port = port; this.pin = pin; this.value = value; }
    }
    private final ArrayDeque<Change> button = new ArrayDeque<>(), encoder = new ArrayDeque<>();
    private final Random random = new Random();
    private double buttonFree, encoderFree;
    private int phase;

    public Shield() { mcu.drive(Mcu.C, 13, 1); }        // B1 ima otpornik ka 3,3 V na samoj ploci

    /** SW1: pritisnut spaja PA6 na 3,3 V, pusten ostavlja pin u vazduhu. */
    public void press(boolean on) { buttonFree = contact(button, Math.max(mcu.nanos(), buttonFree), Mcu.A, 6, on, bounce == 2 ? 14e6 : 3e6); }
    /** Plavi taster B1: pritisnut spaja PC13 na masu. */
    public void blue(boolean on) { mcu.drive(Mcu.C, 13, on ? 0 : 1); }

    /** Okrece enkoder za n zuba, udesno je plus. Jedan zub je pun ciklus: 4 promene. */
    public void turn(int n) {
        for (int i = 0; i < 4 * Math.min(40, Math.abs(n)) && encoder.size() < 4000; i++) {
            phase = phase + (n > 0 ? 1 : 3) & 3;
            boolean a = phase == 1 || phase == 2, b = phase >= 2, changedA = (phase & 1) == (n > 0 ? 1 : 0);
            encoderFree = Math.max(mcu.nanos(), encoderFree);
            contact(encoder, encoderFree, Mcu.B, changedA ? 4 : 5, changedA ? a : b, bounce == 2 ? 1.2e6 : 0.4e6);
            encoderFree += QUARTER;
        }
    }

    private double contact(ArrayDeque<Change> to, double at, int port, int pin, boolean on, double spread) {
        int flips = bounce == 0 ? 0 : 1 + random.nextInt(bounce == 1 ? 3 : 7);
        for (int i = 0; i < flips; i++) {
            to.add(new Change(at, port, pin, on ? 1 : -1)); at += spread / flips * (0.1 + 0.4 * random.nextDouble());
            to.add(new Change(at, port, pin, on ? -1 : 1)); at += spread / flips * (0.1 + 0.4 * random.nextDouble());
        }
        to.add(new Change(at, port, pin, on ? 1 : -1));
        return at + 1;
    }

    public void run(double until) {
        while (true) {
            Change b = button.peek(), e = encoder.peek(), c = b == null || e != null && e.at < b.at ? e : b;
            if (c == null || c.at > until) break;
            mcu.run(c.at);
            if (mcu.cpu.stop != null || mcu.cpu.fault() != null) return;
            (c == b ? button : encoder).remove();
            mcu.drive(c.port, c.pin, c.value);
        }
        mcu.run(until);
    }

    public long lit(int led) { return mcu.highTime(LED[led][0], LED[led][1]); }

    private int gpio(int led, int o) { return mcu.peek(0x40020000 + 0x400 * LED[led][0] + o); }

    /** Kratko stanje diode za spisak. */
    public String describe(int led) {
        int pin = LED[led][1], mode = gpio(led, 0) >> 2 * pin & 3;
        if (!clocked(LED[led][0])) return "nije podešen";
        if (mode == 0) return "ulaz"; else if (mode == 3) return "analogni"; else if (mode == 1) return (gpio(led, 0x14) >> pin & 1) != 0 ? "izlaz 1" : "izlaz 0";
        double[] p = mcu.pwm(LED[led][0], pin);
        return p == null ? "PWM ne radi" : number(p[1] * 100) + " %, " + (p[0] >= 1000 ? number(p[0] / 1000) + " kHz" : number(p[0]) + " Hz");
    }
    private static String number(double x) { String s = String.format(Locale.ROOT, "%.2f", x).replaceAll("\\.?0+$", ""); return s.replace('.', ','); }

    private boolean clocked(int port) { return (mcu.peek(0x40023830) >> port & 1) != 0; }

    /** Jedna provera podesavanja: da li je u redu i sta se proverava. */
    public static final class Check {
        public final boolean ok; public final String text;
        Check(boolean ok, String text) { this.ok = ok; this.text = text; }
    }

    /** "Zasto ne radi?": podesavanja redom, od takta do ispune. Prvo koje nije u redu je razlog. */
    public List<Check> why(int what) {
        List<Check> l = new ArrayList<>();
        int a = 0x40020000, b = 0x40020400, apb1 = mcu.peek(0x40023840), apb2 = mcu.peek(0x40023844);
        if (what <= LD2) {
            int port = LED[what][0], pin = LED[what][1], mode = gpio(what, 0) >> 2 * pin & 3, af = gpio(what, pin < 8 ? 0x20 : 0x24) >> 4 * (pin & 7) & 15;
            String name = "P" + (char) ('A' + port) + pin;
            l.add(new Check(clocked(port), "Takt za GPIO" + (char) ('A' + port) + " je uključen"));
            l.add(new Check(mode == 1 || mode == 2, name + " je podešen kao izlaz ili PWM" + (mode == 0 ? " (sada je ulaz)" : mode == 3 ? " (sada je analogni)" : "")));
            if (mode != 2) { l.add(new Check(mode == 1 && (gpio(what, 0x14) >> pin & 1) != 0, "Program trenutno drži izlaz na 1")); return l; }
            int n = what == RED || what == YELLOW ? 1 : 2, ch = what == RED ? 1 : what == GREEN ? 2 : 0, t = n == 1 ? 0x40010000 : 0x40000000;
            l.add(new Check(af == 1, name + " je na AF1 (TIM" + n + ")"));
            l.add(new Check(((n == 1 ? apb2 : apb1) & 1) != 0, "Takt za TIM" + n + " je uključen"));
            l.add(new Check((mcu.peek(t) & 1) != 0, "TIM" + n + " broji (HAL_TIM_PWM_Start)"));
            l.add(new Check((mcu.peek(t + 0x20) >> 4 * ch & 1) != 0, "Kanal " + (ch + 1) + " je uključen (HAL_TIM_PWM_Start)"));
            if (n == 1) l.add(new Check((mcu.peek(t + 0x44) & 0x8000) != 0, "Izlazi TIM1 su dozvoljeni (MOE)"));
            l.add(new Check((mcu.peek(t + (ch < 2 ? 0x18 : 0x1C)) >> 8 * (ch & 1) >> 4 & 7) >= 6, "Kanal je u PWM režimu"));
            l.add(new Check(mcu.peek(t + 0x2C) != 0, "Period (ARR) nije 0"));
            l.add(new Check(mcu.peek(t + 0x34 + 4 * ch) != 0, "Ispuna (CCR" + (ch + 1) + ") nije 0"));
        } else if (what == BUTTON) {
            l.add(new Check(clocked(0), "Takt za GPIOA je uključen"));
            l.add(new Check(clocked(0) && (mcu.peek(a) >> 12 & 3) == 0, "PA6 je ulaz"));
            l.add(new Check((mcu.peek(a + 12) >> 12 & 3) == 2, "PA6 ima pull-down"));
        } else if (what == ENCODER) {
            int t = 0x40000400, m = mcu.peek(b);
            l.add(new Check(clocked(1), "Takt za GPIOB je uključen"));
            for (int p = 4; p <= 5; p++) l.add(new Check((m >> 2 * p & 3) == 2 && (mcu.peek(b + 0x20) >> 4 * p & 15) == 2, "PB" + p + " je na AF2 (TIM3)"));
            l.add(new Check((mcu.peek(b + 12) >> 8 & 15) == 10, "PB4 i PB5 imaju pull-down"));
            l.add(new Check((apb1 & 2) != 0, "Takt za TIM3 je uključen"));
            l.add(new Check((mcu.peek(t + 8) & 7) >= 1 && (mcu.peek(t + 8) & 7) <= 3, "TIM3 je u enkoderskom režimu"));
            l.add(new Check((mcu.peek(t) & 1) != 0, "TIM3 broji (HAL_TIM_Encoder_Start)"));
            l.add(new Check(mcu.peek(t + 0x2C) != 0, "Period (ARR) nije 0"));
        } else {
            int u = 0x40004400, c = mcu.peek(u + 12);
            for (int p = 2; p <= 3; p++) l.add(new Check((mcu.peek(a) >> 2 * p & 3) == 2 && (mcu.peek(a + 0x20) >> 4 * p & 15) == 7, "PA" + p + (p == 2 ? " je na AF7 (slanje)" : " je na AF7 (prijem)")));
            l.add(new Check((apb1 >> 17 & 1) != 0, "Takt za USART2 je uključen"));
            l.add(new Check((c & 0x2000) != 0, "USART2 je uključen (UE)"));
            l.add(new Check((c & 8) != 0, "Slanje je uključeno (TE)"));
            l.add(new Check((c & 4) != 0, "Prijem je uključen (RE)"));
        }
        return l;
    }
}
