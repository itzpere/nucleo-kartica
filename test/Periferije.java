import cip.*;
import java.util.*;

/** Periferije prema ST uputstvu RM0368. Ocekivani brojevi su izracunati rucno, ne iz simulatora. Takt je 16 MHz (HSI) osim gde pise. */
public class Periferije {
    static final int T1 = 0x40010000, T2 = 0x40000000, T3 = 0x40000400, GA = 0x40020000, GB = 0x40020400, GC = 0x40020800, RCC = 0x40023800, U2 = 0x40004400, EXTI = 0x40013C00, SYSCFG = 0x40013800;
    static final int CR1 = 0, SMCR = 8, DIER = 12, SR = 16, EGR = 20, CCMR1 = 24, CCER = 32, CNT = 36, PSC = 40, ARR = 44, RCR = 48, CCR1 = 52, CCR2 = 56, BDTR = 68;
    static int bad, good;
    static Mcu m;

    static void w(int a, int v) { m.write(a, 4, v, m.cpu.cycles); }
    static int r(int a) { return m.read(a, 4, m.cpu.cycles); }
    static void us(double t) { m.run(m.nanos() + t * 1000 - 40); }
    static void is(String what, long got, long want, long tol) { if (Math.abs(got - want) <= tol) good++; else { bad++; System.out.println("PAD " + what + ": " + got + ", treba " + want); } }
    static void is(String what, long got, long want) { is(what, got, want, 0); }
    static Mcu fresh() {
        Mcu x = new Mcu();
        x.load(0x08000000, new byte[] {0, (byte) 0x80, 1, 0x20, 9, 0, 0, 8, (byte) 0xFE, (byte) 0xE7, 0, 0});     // while(1);
        x.reset();
        return x;
    }
    static void start() { m = fresh(); w(RCC + 0x30, 7); w(RCC + 0x40, 0x2000F); w(RCC + 0x44, 0x4001); w(GB + 12, 0); }
    static void af(int port, int pin, int af) {
        int g = GA + 0x400 * port, l = pin < 8 ? 0x20 : 0x24, s = 4 * (pin & 7);
        w(g + l, r(g + l) & ~(15 << s) | af << s); w(g, r(g) & ~(3 << 2 * pin) | 2 << 2 * pin);
    }
    /** Jacina u promilima, tokom zadatog vremena. */
    static long duty(int port, int pin, double us) { long h = m.highTime(port, pin), c = m.cpu.cycles; us(us); return Math.round(1000.0 * (m.highTime(port, pin) - h) / (m.cpu.cycles - c)); }
    static void turn(int[] phase, int n) {
        for (int i = 0; i < Math.abs(n); i++) { phase[0] += n > 0 ? 1 : -1; int p = phase[0] & 3; m.drive(1, 4, p == 1 || p == 2 ? 1 : 0); m.drive(1, 5, p >= 2 ? 1 : 0); us(50); }
    }

    static void timers() {
        start(); w(T2 + PSC, 15); w(T2 + ARR, 999); w(T2 + EGR, 1); w(T2 + SR, 0); w(T2 + CR1, 1);
        us(500); is("CNT posle 500 us", r(T2 + CNT), 500, 1); is("UIF pre isteka", r(T2 + SR) & 1, 0);
        us(501); is("UIF posle 1 ms", r(T2 + SR) & 1, 1); is("CNT posle preliva", r(T2 + CNT), 1, 1);
        w(T2 + SR, -1); is("upis 1 ne brise", r(T2 + SR) & 1, 1); w(T2 + SR, ~1); is("upis 0 brise", r(T2 + SR) & 1, 0);
        w(T2 + PSC, 159); us(499); is("novi PSC jos ne vazi", r(T2 + CNT), 500, 2); us(510); int c = r(T2 + CNT); us(1000); is("novi PSC vazi posle update-a", r(T2 + CNT) - c, 100, 1);

        start(); w(T2 + PSC, 15); w(T2 + ARR, 999); w(T2 + EGR, 1); w(T2 + CR1, 0x81); w(T2 + SR, 0); us(100); w(T2 + ARR, 199); us(200);
        is("ARPE: stari ARR jos vazi", r(T2 + CNT), 300, 1); us(800); is("ARPE: novi ARR", r(T2 + CNT), 100, 2);
        start(); w(T2 + PSC, 15); w(T2 + ARR, 99); w(T2 + EGR, 1); w(T2 + CR1, 0x11); us(30); is("brojanje nadole", r(T2 + CNT), 99 - 30 + 1 - 1, 1);
        start(); w(T2 + PSC, 15); w(T2 + ARR, 99); w(T2 + EGR, 1); w(T2 + CR1, 9); us(150); is("One Pulse stane", r(T2 + CR1) & 1, 0); is("One Pulse CNT", r(T2 + CNT), 0);
        start(); w(T3 + PSC, 15); w(T3 + ARR, 100); w(T3 + EGR, 1); w(T3 + CR1, 0x21); us(150); is("center: silazi", r(T3 + CNT), 50, 1); is("center DIR", r(T3 + CR1) >> 4 & 1, 1); us(100); is("center: opet raste", r(T3 + CNT), 50, 1);
        start(); w(T1 + PSC, 15); w(T1 + ARR, 99); w(T1 + RCR, 3); w(T1 + EGR, 1); w(T1 + SR, 0); w(T1 + CR1, 1); us(390); is("RCR ceka 4 periode", r(T1 + SR) & 1, 0); us(20); is("RCR posle 4", r(T1 + SR) & 1, 1);
    }

    static void pwm() {
        for (int arr : new int[] {999, 9}) for (int psc : new int[] {15, 0}) for (int k = 0; k <= 5; k++) {
            start(); af(0, 8, 1); af(0, 9, 1); int ccr = (arr + 1) * k / 4;      // 0, 25, 50, 75, 100 i 125 %
            w(T1 + PSC, psc); w(T1 + ARR, arr); w(T1 + CCMR1, 0x7868); w(T1 + CCER, 0x11); w(T1 + CCR1, ccr); w(T1 + CCR2, ccr); w(T1 + EGR, 1); w(T1 + CR1, 1);
            is("PWM bez MOE", duty(0, 8, 5000), 0); w(T1 + BDTR, 0x8000);
            int want = Math.min(1000, 1000 * ccr / (arr + 1));
            is("PWM1 arr=" + arr + " ccr=" + ccr, duty(0, 8, 10000), want, 2); is("PWM2 arr=" + arr + " ccr=" + ccr, duty(0, 9, 10000), 1000 - want, 2);
            w(T1 + CCER, 0x13); is("PWM obrnut", duty(0, 8, 10000), 1000 - want, 2);
        }
        start(); af(0, 8, 1); w(T1 + PSC, 15); w(T1 + ARR, 100); w(T1 + CCMR1, 0x68); w(T1 + CCER, 1); w(T1 + CCR1, 30); w(T1 + EGR, 1); w(T1 + BDTR, 0x8000); w(T1 + CR1, 0x21); is("PWM center", duty(0, 8, 20000), 300, 6);
        start(); af(0, 8, 1); w(T1 + PSC, 15); w(T1 + ARR, 99); w(T1 + CCMR1, 0x30); w(T1 + CCER, 1); w(T1 + CCR1, 40); w(T1 + EGR, 1); w(T1 + BDTR, 0x8000); w(T1 + CR1, 1); is("OC toggle", duty(0, 8, 20000), 500, 6);
        us(100 - m.nanos() / 1000 % 100); is("AF bez CCxE", 0, 0); w(T1 + CCER, 0); is("CCxE = 0", duty(0, 8, 1000), 0);
        start(); af(1, 10, 1); w(T2 + PSC, 15); w(T2 + ARR, 999); w(T2 + 28, 0x68); w(T2 + CCER, 0x100); w(T2 + 60, 100); w(T2 + EGR, 1); w(T2 + CR1, 1); is("zelena PB10 = TIM2 CH3", duty(1, 10, 20000), 100, 1);
        start(); w(GA, r(GA) | 1 << 16); w(GA + 0x18, 1 << 8); is("GPIO izlaz 1", duty(0, 8, 1000), 1000); w(GA + 0x18, 1 << 24); is("GPIO izlaz 0", duty(0, 8, 1000), 0);
    }

    static void encoder() {
        int[] p = {0};
        start(); af(1, 4, 2); af(1, 5, 2); w(T3 + ARR, 0xFFFF); w(T3 + CCMR1, 0x0101); w(T3 + CCER, 0x11); w(T3 + SMCR, 3); w(T3 + EGR, 1);
        turn(p, 4); is("enkoder bez CEN", r(T3 + CNT), 0); w(T3 + CR1, 1);
        turn(p, 12); is("3 kliknuta napred", r(T3 + CNT), 12); is("DIR gore", r(T3 + CR1) >> 4 & 1, 0); turn(p, -20); is("5 nazad", r(T3 + CNT), 0xFFF8); is("DIR dole", r(T3 + CR1) >> 4 & 1, 1);
        w(T3 + ARR, 19); w(T3 + EGR, 1); is("UG pri brojanju nadole", r(T3 + CNT), 19); w(T3 + CNT, 0); turn(p, -4); is("ARR=19 unazad", r(T3 + CNT), 16); turn(p, 4); is("ARR=19 napred", r(T3 + CNT), 0);
        w(T3 + SMCR, 1); w(T3 + CNT, 0); turn(p, 8); is("samo TI1", r(T3 + CNT), 4); w(T3 + SMCR, 2); w(T3 + CNT, 0); turn(p, 8); is("samo TI2", r(T3 + CNT), 4);
        w(T3 + SMCR, 3); w(T3 + CCER, 0x13); w(T3 + CNT, 10); turn(p, 4); is("obrnut A menja smer", r(T3 + CNT), 6);
        start(); af(1, 4, 2); w(T3 + PSC, 15); w(T3 + ARR, 0xFFFF); w(T3 + CCMR1, 1); w(T3 + CCER, 1); w(T3 + EGR, 1); w(T3 + CR1, 1);
        us(100); m.drive(1, 4, 1); us(10); int a = r(T3 + CCR1); is("CC1IF brise citanje CCR1", r(T3 + SR) >> 1 & 1, 0); m.drive(1, 4, 0); us(240); m.drive(1, 4, 1); us(1); is("merenje periode", r(T3 + CCR1) - a, 250, 1);
        start(); af(1, 4, 2); w(T3 + ARR, 9); w(T3 + CCMR1, 1); w(T3 + SMCR, 0x57); w(T3 + EGR, 1); w(T3 + SR, 0); w(T3 + CR1, 1); for (int i = 0; i < 13; i++) { m.drive(1, 4, 1); us(3); m.drive(1, 4, 0); us(3); } is("brojanje impulsa", r(T3 + CNT), 3); is("i UIF", r(T3 + SR) & 1, 1);
    }

    static void uart() {
        start(); af(0, 2, 7); af(0, 3, 7);
        List<Integer> got = new ArrayList<>(); List<Double> at = new ArrayList<>(); int[] baud = {0};
        m.serial = (v, b) -> { got.add(v); at.add(m.nanos()); baud[0] = b; };
        w(U2 + 8, 139); w(U2 + 12, 0x200C); double t0 = m.nanos();      // 16 MHz / 115200
        is("TXE na pocetku", r(U2) >> 7 & 1, 1); w(U2 + 4, 'a'); is("TXE odmah opet", r(U2) >> 7 & 1, 1); w(U2 + 4, 'b'); is("TXE dok ceka", r(U2) >> 7 & 1, 0); is("TC u toku", r(U2) >> 6 & 1, 0);
        us(300); is("stigla oba", got.size(), 2); is("prvo slovo", got.get(0), 'a'); is("bajt traje 87 us", Math.round((at.get(1) - at.get(0)) / 1000), 87, 1); is("TC na kraju", r(U2) >> 6 & 1, 1); is("brzina", baud[0], 115108, 1);
        m.send("Xy".getBytes(), 115200); us(95); is("RXNE", r(U2) >> 5 & 1, 1); is("primljeno X", r(U2 + 4), 'X'); is("RXNE obrisan", r(U2) >> 5 & 1, 0); us(90); is("primljeno y", r(U2 + 4), 'y');
        m.send("123".getBytes(), 115200); us(300); is("ORE kad se ne cita", r(U2) >> 3 & 1, 1); is("ostaje prvi", r(U2 + 4), '1'); is("ORE obrisan", r(U2) >> 3 & 1, 0);
        m.send("A".getBytes(), 9600); us(2000); is("pogresna brzina nije A", r(U2 + 4) == 'A' ? 1 : 0, 0);
        w(GA + 0x20, 0); m.send("A".getBytes(), 115200); us(200); is("PA3 nije na AF7: izgubljeno", m.serialLost(), 1); got.clear(); w(U2 + 4, 'q'); us(200); is("PA2 nije na AF7: nista", got.size(), 0);
    }

    static void rest() {
        start(); w(SYSCFG + 0x14, 0x20); w(EXTI, 1 << 13); w(EXTI + 12, 1 << 13); m.drive(2, 13, 1); is("EXTI ne na rastucu", r(EXTI + 20), 0); m.drive(2, 13, 0); is("EXTI na opadajucu", r(EXTI + 20), 1 << 13); w(EXTI + 20, 1 << 13); is("PR brise 1", r(EXTI + 20), 0);
        is("PA6 u vazduhu", r(GA + 16) >> 6 & 1, 0); w(GA + 12, r(GA + 12) | 1 << 12); is("PA6 pull-up", r(GA + 16) >> 6 & 1, 1); m.drive(0, 6, 0); is("PA6 na masi", r(GA + 16) >> 6 & 1, 0);
        m = fresh(); w(GA, 1 << 16); is("GPIOA bez takta", r(GA), 0); is("i poruka", m.notes().size(), 1);
        start(); is("HSI", m.clock(), 16000000); w(RCC + 4, 4 | 84 << 6 | 0 << 16 | 1 << 22); w(RCC, 0x83 | 1 << 16 | 1 << 24); w(RCC + 8, 2 | 4 << 10); is("HSE/4*84/2 = 84 MHz", m.clock(), 84000000); is("SWS", r(RCC + 8) >> 2 & 3, 2);
        w(T2 + PSC, 83); w(T2 + ARR, 999); w(T2 + EGR, 1); w(T2 + CR1, 1); w(T1 + PSC, 83); w(T1 + ARR, 999); w(T1 + EGR, 1); w(T1 + CR1, 1); us(700); is("APB1/2: tajmer ipak na 84", r(T2 + CNT), 700, 1); is("TIM1 na 84", r(T1 + CNT), 700, 1);
        w(RCC + 8, 2 | 5 << 10); w(T2 + CNT, 0); us(200); is("APB1/4: tajmer na 42", r(T2 + CNT), 100, 1);
    }

    /** Tajmer koji se pita stalno i tajmer koji se pita retko moraju se slagati. */
    static void lazy(long seed) {
        Random R = new Random(seed);
        Mcu[] x = new Mcu[2]; for (int i = 0; i < 2; i++) { start(); af(0, 8, 1); af(0, 7, 1); af(0, 9, 1); w(T1 + BDTR, 0x8000); x[i] = m; }
        int[] cms = {0, 0, 0, 0x20, 0x40, 0x60};
        String log = "";
        for (int step = 0; step < 12; step++) {
            for (int n = R.nextInt(4); n >= 0; n--) {
                int[] o = {CR1, CR1, PSC, ARR, ARR, CCR1, CCR2, CCMR1, CCMR1, CCER, RCR, CNT, EGR, SR}; int k = o[R.nextInt(o.length)], v;
                switch (k) {
                    case CR1: v = (R.nextInt(6) > 0 ? 1 : 0) | (R.nextInt(8) == 0 ? 8 : 0) | R.nextInt(2) << 4 | cms[R.nextInt(6)] | R.nextInt(2) << 7 | (R.nextInt(8) == 0 ? 2 : 0); break;
                    case CCMR1: v = R.nextInt(8) << 4 | R.nextInt(2) << 3 | R.nextInt(8) << 12 | R.nextInt(2) << 11; break;
                    case CCER: v = R.nextInt(256); break; case PSC: case RCR: v = R.nextInt(3); break; case EGR: v = 1; break; case SR: v = 0; break;
                    default: v = R.nextInt(R.nextBoolean() ? 6 : 40);
                }
                log += " " + Integer.toHexString(k) + "=" + v;
                for (Mcu q : x) { m = q; w(T1 + k, v); }
            }
            long until = x[0].cpu.cycles + R.nextInt(R.nextBoolean() ? 30 : 3000); log += " @" + (until - x[0].cpu.cycles);
            for (int i = 0; i < 2; i++) { m = x[i]; while (m.cpu.cycles < until) { m.cpu.cycles += i == 0 ? 1 : until - m.cpu.cycles; if (i == 0) r(T1 + CNT); } }
            String[] s = new String[2];
            for (int i = 0; i < 2; i++) { m = x[i]; s[i] = "CNT " + r(T1 + CNT) + " SR " + r(T1 + SR) + " CR1 " + r(T1 + CR1) + " A8 " + m.highTime(0, 8) + " A9 " + m.highTime(0, 9) + " A7 " + m.highTime(0, 7) + m.level(0, 8); }
            if (!s[0].equals(s[1])) { bad++; if (log.length() < 230) System.out.println("PAD lenji tajmer, seme " + seed + ":" + log + "\n  cesto: " + s[0] + "\n  retko: " + s[1]); return; }
        }
        good++;
    }

    public static void main(String[] a) {
        timers(); pwm(); encoder(); uart(); rest();
        System.out.println("rucno: " + good + " dobro, " + bad + " lose"); good = 0;
        long from = a.length > 0 ? Long.parseLong(a[0]) : 0;
        for (long s = from; s < from + 20000; s++) lazy(s);
        System.out.println("lenji tajmer: " + good + " dobro; ukupno lose " + bad);
    }
}
