import cip.*;
import java.util.*;

/** Program za pravu plocu (alati/provera-ploce) u simulatoru, protiv brojeva izmerenih na pravom Nucleo-u bez shielda. */
public class Provera {
    public static void main(String[] a) throws Exception {
        Mcu m = new Mcu(); StringBuilder s = new StringBuilder(); m.serial = (v, b) -> s.append((char) v);
        Brzina.elf(m, a[0]); m.reset(); m.drive(Mcu.C, 13, 1);
        for (int i = 0; i < 400 && s.indexOf(">> Okreni") < 0 && m.cpu.fault() == null; i++) m.run(m.nanos() + 1e8);
        Map<String, Integer> board = read(new String(java.nio.file.Files.readAllBytes(java.nio.file.Paths.get(a[1])), "ISO-8859-1")), ours = read(s.toString()); int bad = 0;
        // bez shielda je pin u vazduhu, pa plocin broj tu nista ne znaci
        for (String k : Arrays.asList("mirovanje_pull0", "pwm_bez_moe")) board.remove(k);
        for (Map.Entry<String, Integer> e : board.entrySet()) {
            int want = e.getValue(), got = ours.getOrDefault(e.getKey(), -1);
            double slack = e.getKey().startsWith("petlja") ? 0.15 * want : e.getKey().endsWith("_us") ? 0.01 * want : want > 100 && want < 1000 ? 3 : 0;
            if (Math.abs(got - want) > slack) { bad++; System.out.println("PAD " + e.getKey() + ": nas " + got + ", ploca " + want); }
        }
        System.out.println("provera ploce: " + (board.size() - bad) + " od " + board.size() + " isto" + (m.cpu.fault() == null ? "" : ", PAD " + m.cpu.fault()));
        if (bad > 0 || board.size() < 20) System.exit(1);
    }
    private static Map<String, Integer> read(String s) {
        Map<String, Integer> m = new LinkedHashMap<>();
        for (String l : s.split("\\s+")) if (l.matches("\\w+;-?\\d+")) m.put(l.substring(0, l.indexOf(';')), Integer.parseInt(l.substring(l.indexOf(';') + 1)));
        return m;
    }
}
