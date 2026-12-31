import java.io.File;
import java.nio.file.*;
import java.util.List;
import ploca.*;

/** Ploca u pravom vremenu: Ploca mh75.elf uart.elf. Taster, enkoder, poskakivanje, UART, ponovno ucitavanje, losi fajlovi. */
public class Ploca {
    static int bad;
    static void is(String what, Object got, Object want) { if (!got.equals(want)) { bad++; System.out.println("PAD " + what + ": " + got + ", treba " + want); } }
    static void ms(int t) throws Exception { Thread.sleep(t); }
    public static void main(String[] a) throws Exception {
        for (int mode = 0; mode < 3; mode++) {      // 40 pritisaka i okretanja: nijedan se ne sme izgubiti ni udvostruciti
            Shield s = new Shield(); s.bounce = mode; Elf.load(s.mcu, new File(a[0])); s.mcu.reset(); s.run(2e8);
            boolean on = s.mcu.level(0, 8);
            int wrong = 0;
            for (int i = 0; i < 40; i++) { s.press(true); s.run(s.mcu.nanos() + 9e7); s.press(false); s.run(s.mcu.nanos() + 9e7); on = !on; if (s.mcu.level(0, 8) != on) { wrong++; on = !on; } }
            is("pritisci, poskakivanje " + mode, wrong, 0);
            s.turn(-20); s.run(s.mcu.nanos() + 5e8); is("nazad gasi crvenu", s.mcu.level(0, 9), false);
            s.turn(30); s.run(s.mcu.nanos() + 5e8); is("napred pali crvenu, poskakivanje " + mode, s.mcu.level(0, 9), true);
        }
        Simulacija sim = new Simulacija();
        File f = File.createTempFile("proba", ".elf"); Files.copy(Paths.get(a[0]), f.toPath(), StandardCopyOption.REPLACE_EXISTING);
        sim.load(f); Simulacija.Stanje x = sim.read(null); ms(2000); Simulacija.Stanje y = sim.read(x);
        is("pravo vreme", Math.abs(y.seconds - x.seconds - 2) < 0.06, true); is("zuta svetli", y.light[1] > 0.99, true); is("bez upozorenja", y.warnings.toString(), "[]");
        Files.copy(Paths.get(a[1]), f.toPath(), StandardCopyOption.REPLACE_EXISTING); f.setLastModified(System.currentTimeMillis() - 5000);
        is("ucita novu verziju", sim.reloadIfBuilt(), true); is("samo jednom", sim.reloadIfBuilt(), false);
        ms(200); sim.send("HAL"); ms(200); y = sim.read(null); is("UART vraca slova + 1", y.text, "IBM");
        sim.terminal(9600); ms(300); sim.send("HAL"); ms(200); y = sim.read(null); is("pogresna brzina nije IBM", y.text.contains("IBM"), false); is("i upozori", y.warnings.toString().contains("nije ista"), true); is("takt upozorenje", y.warnings.toString().contains("16 MHz"), true);
        try (java.net.Socket c = new java.net.Socket("127.0.0.1", sim.debugPort())) {
            c.setTcpNoDelay(true);      // Debug ne menja program sam, ali kaze da je zastareo
            ms(200); is("debug bez upozorenja", sim.read(null).warnings.toString().contains("stara verzija"), false);
            f.setLastModified(System.currentTimeMillis() - 2000); is("debug ne menja program", sim.reloadIfBuilt(), false);
            is("debug upozori", sim.read(null).warnings.toString().contains("stara verzija"), true);
        }
        ms(200);
        Files.write(f.toPath(), new byte[100]); sim.load(f); is("los fajl", sim.read(null).problem, f.getName() + " nije program za STM32.");
        f.delete(); sim.load(f); is("nema fajla", sim.read(null).problem.startsWith("Nema fajla"), true); is("zasto bez programa", sim.why(0).size(), 0);
        sim.close(); System.out.println(bad == 0 ? "ploca dobro" : "ploca: " + bad + " lose");
    }
}
