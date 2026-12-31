import java.io.*;
import java.net.Socket;
import java.nio.file.*;
import java.util.*;
import ploca.Simulacija;

/** Pokusaj da se simulator pokvari: ostecen program, nasumican kod, besmisleni GDB paketi i klikovi iz vise niti. Posle svega ispravan program mora da radi. Lom mh75.elf [seme] */
public class Lom {
    static int bad;
    static Simulacija.Stanje state;
    static void sleep(int ms) throws Exception { Thread.sleep(ms); }
    static boolean works(Simulacija s, File good) throws Exception {
        s.load(good); sleep(150); state = s.read(null);
        double a = state.seconds; sleep(150); state = s.read(state);
        return state.problem == null && state.seconds > a + 0.05;
    }
    static void check(String what, boolean ok) { if (!ok) { bad++; System.out.println("PAD " + what + ": " + (state == null ? "" : state.problem)); } }

    public static void main(String[] a) throws Exception {
        File good = new File(a[0]); byte[] elf = Files.readAllBytes(good.toPath());
        Random r = new Random(a.length > 1 ? Long.parseLong(a[1]) : 1);
        Thread.setDefaultUncaughtExceptionHandler((t, e) -> { bad++; System.out.println("PAD nit " + t.getName() + ": " + e); e.printStackTrace(System.out); });
        File f = File.createTempFile("lom", ".elf"); f.deleteOnExit();
        Simulacija s = new Simulacija(); Map<String, Integer> said = new TreeMap<>();
        for (int i = 0; i < 120; i++) {      // ostecen fajl: skracen, sa pogresnim bajtovima u zaglavlju, u kodu ili svuda
            byte[] b = elf.clone();
            if (i % 4 == 0) b = Arrays.copyOf(b, r.nextInt(b.length));
            else for (int k = 1 + r.nextInt(60); k > 0; k--) b[i % 4 == 1 ? r.nextInt(300) : i % 4 == 2 ? 0x10000 + r.nextInt(11000) : r.nextInt(b.length)] = (byte) r.nextInt();
            Files.write(f.toPath(), b);
            try { s.load(f); sleep(25); state = s.read(null); s.variables(); s.why(r.nextInt(7)); s.pwm(0); String p = state.problem == null ? "radi" : state.problem.replaceAll("0x\\w+|\\d+", "#"); said.merge(p.length() > 90 ? p.substring(0, 90) : p, 1, Integer::sum); }
            catch (Throwable e) { bad++; System.out.println("PAD ostecen fajl " + i + ": " + e); StackTraceElement[] t = e.getStackTrace(); for (int k = 0; k < Math.min(4, t.length); k++) System.out.println("   " + t[k]); }
        }
        said.forEach((k, v) -> System.out.println("  " + v + "x " + k));
        check("ispravan program posle ostecenih", works(s, good));

        int port = s.debugPort(), reader = s.readerPort();      // besmisleni paketi
        String[] start = {"m", "M", "X", "G", "g", "p", "P", "Z0,", "z0,", "Z2,", "vCont;", "vCont;r", "qXfer:features:read:target.xml:", "qRcmd,", "s", "c", "D", "H", "?", "", "q", "Q", "v"};
        for (int i = 0; i < 60; i++) try (Socket c = new Socket("127.0.0.1", i % 3 == 0 ? reader : port)) {
            OutputStream o = c.getOutputStream(); c.setSoTimeout(300);
            for (int k = 0; k < 20; k++) {
                StringBuilder p = new StringBuilder(start[r.nextInt(start.length)]);
                for (int n = r.nextInt(12); n > 0; n--) p.append("0123456789abcdef,:;=-xZ".charAt(r.nextInt(23)));
                o.write(("$" + p + "#00").getBytes("ISO-8859-1")); if (r.nextInt(6) == 0) o.write(3);
            }
            o.flush(); if (r.nextBoolean()) sleep(5);
        } catch (IOException e) { }
        sleep(300); check("ispravan program posle GDB smeca", works(s, good));

        Thread[] t = new Thread[6];      // sve odjednom, kao nestrpljiv korisnik
        for (int i = 0; i < t.length; i++) { int id = i; Random q = new Random(r.nextLong()); t[i] = new Thread(() -> {
            float[][] d = new float[Simulacija.SIGNALS][Simulacija.KEEP]; Simulacija.Stanje x = null;
            for (int k = 0; k < 400; k++) switch (q.nextInt(id == 0 ? 11 : 9)) {
                case 0: s.press(q.nextBoolean()); break; case 1: s.turn(q.nextInt(9) - 4); break; case 2: s.blue(q.nextBoolean()); break;
                case 3: s.send("abc\n"); break; case 4: x = s.read(x); break; case 5: s.signals(d, Simulacija.KEEP); break; case 6: s.variables(); break;
                case 7: s.why(q.nextInt(7)); break; case 8: s.bounce(q.nextInt(3)); break; case 9: s.reset(); break; default: s.load(good);
            } }, "korisnik " + i); t[i].start(); }
        for (Thread x : t) { x.join(20000); if (x.isAlive()) { bad++; System.out.println("PAD zaglavljeno: " + x.getName() + " " + Arrays.toString(x.getStackTrace())); } }
        check("ispravan program posle guzve", works(s, good));

        java.lang.reflect.Field shield = Simulacija.class.getDeclaredField("shield"); shield.setAccessible(true);      // greska u samom simulatoru
        Object broken = new ploca.Shield(); synchronized (s) { shield.set(s, broken); java.lang.reflect.Field m = ploca.Shield.class.getDeclaredField("mcu"); m.setAccessible(true); m.set(broken, null); }
        sleep(200); state = s.read(null); if (state.problem == null || !state.problem.startsWith("Greška u simulatoru")) { bad++; System.out.println("PAD greska u simulatoru nije prijavljena: " + state.problem); }
        check("ispravan program posle greske u simulatoru", works(s, good));

        for (int i = 0; i < 40; i++) { Simulacija x = new Simulacija(); x.load(good); x.debugPort(); x.readerPort(); x.close(); }      // curenje niti
        sleep(300); int left = 0; for (Thread x : Thread.getAllStackTraces().keySet()) if (x.getName().startsWith("Nucleo")) left++;
        if (left > 3) { bad++; System.out.println("PAD ostalo niti: " + left); }
        System.out.println(bad == 0 ? "lom: ok" : "lom: LOSE " + bad); System.exit(bad == 0 ? 0 : 1);
    }
}
