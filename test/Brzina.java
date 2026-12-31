import cip.*;
import java.io.*;

/** Koliko puta brze od prave ploce (84 MHz) radi dati .elf. */
public class Brzina {
    static void elf(Mcu m, String file) throws IOException { ploca.Elf.load(m, new File(file)); }

    public static void main(String[] files) throws Exception {
        for (String f : files) {
            Mcu m = new Mcu();
            Cpu cpu = m.cpu;
            elf(m, f); cpu.skipIdle = System.getProperty("sve") == null; m.reset();
            StringBuilder s = new StringBuilder();
            for (int sec = 1; sec <= 6 && cpu.fault() == null; sec++) {
                long t = System.nanoTime(), n = cpu.instructions;
                for (int ms = 1; ms <= 1000; ms++) m.run((sec - 1) * 1e9 + ms * 1e6);
                double dt = (System.nanoTime() - t) / 1e9;
                s.append(String.format("  %.0fx (%.0f mil. instr.)", 1 / dt, (cpu.instructions - n) / 1e6));
            }
            int slash = Math.max(f.lastIndexOf('/'), f.lastIndexOf('\\'));
            System.out.println(f.substring(slash + 1) + s + "  preskoceno=" + cpu.skipped * 100 / cpu.cycles + "% takt=" + m.clock() + " " + m.notes() + " pc=" + Integer.toHexString(cpu.r[15]) + (cpu.fault() == null ? "" : " GRESKA: " + cpu.fault()));
        }
    }
}
