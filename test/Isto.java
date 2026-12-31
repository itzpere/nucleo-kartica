import cip.*;
import java.util.*;

/** Preskakanje cekanja ne sme nista da promeni: isti program sa preskakanjem i bez njega, uz iste klikove, mora dati isto u takt. */
public class Isto {
    static List<String> run(String elf, boolean skip) throws Exception {
        Mcu m = new Mcu();
        Brzina.elf(m, elf); m.cpu.skipIdle = skip; m.reset();
        List<String> log = new ArrayList<>();
        Random rnd = new Random(7);
        int phase = 0;
        for (int ms = 1; ms <= 4000; ms++) {
            if (ms % 500 == 200) m.drive(Mcu.A, 6, 1);
            if (ms % 500 == 260) m.drive(Mcu.A, 6, -1);
            if (ms % 50 < 8 && ms > 300) { phase += rnd.nextInt(4) > 0 ? 1 : -1; m.drive(Mcu.B, 4, (phase & 3) == 1 || (phase & 3) == 2 ? 1 : -1); m.drive(Mcu.B, 5, (phase & 3) >= 2 ? 1 : -1); }
            m.run(ms * 1e6);
            log.add(ms + " " + m.cpu.cycles + " " + m.cpu.instructions + " " + Arrays.toString(m.cpu.r) + m.highTime(Mcu.A, 8) + " " + m.highTime(Mcu.A, 9) + " " + m.highTime(Mcu.B, 10) + m.cpu.fault());
        }
        return log;
    }
    public static void main(String[] files) throws Exception {
        for (String f : files) {
            List<String> a = run(f, true), b = run(f, false);
            int i = 0; while (i < a.size() && a.get(i).equals(b.get(i))) i++;
            System.out.println(f.substring(f.lastIndexOf('/') + 1) + (i == a.size() ? ": isto, " + a.get(i - 1) : ": RAZLIKA\n  " + a.get(i) + "\n  " + b.get(i)));
        }
    }
}
