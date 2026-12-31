import cip.*;
import java.nio.file.*;
import java.util.*;

/** Scenario program.elf dogadjaji.txt izlaz.csv ms adresa(hex)...: svake ms zapise LED diode, enkoder i trazene promenljive. */
public class Scenario {
    public static void main(String[] s) throws Exception {
        Mcu m = new Mcu();
        Brzina.elf(m, s[0]); m.reset();
        Map<Integer, List<int[]>> events = new HashMap<>();
        for (String l : Files.readAllLines(Paths.get(s[1]))) {
            String[] f = l.split(" ");
            events.computeIfAbsent(Integer.parseInt(f[0]), k -> new ArrayList<>()).add(new int[] {f[1].charAt(0) - 'A', Integer.parseInt(f[2]), Integer.parseInt(f[3])});
        }
        List<String> out = new ArrayList<>();
        for (int ms = 0; ms < Integer.parseInt(s[3]); ms++) {
            for (int[] e : events.getOrDefault(ms, Collections.emptyList())) m.drive(e[0], e[1], e[2]);
            m.run((ms + 1) * 1e6);
            StringBuilder b = new StringBuilder().append(m.cpu.read32(0x40020014) >> 8 & 3).append(',').append(m.cpu.read32(0x40020414) >> 10 & 1).append(',').append(m.cpu.read32(0x40000424));
            for (int i = 4; i < s.length; i++) b.append(',').append(m.cpu.read32(Integer.parseUnsignedInt(s[i], 16)));
            out.add(b.toString());
        }
        Files.write(Paths.get(s[2]), out);
        if (m.cpu.fault() != null || !m.notes().isEmpty()) System.out.println(m.cpu.fault() + " " + m.notes());
    }
}
