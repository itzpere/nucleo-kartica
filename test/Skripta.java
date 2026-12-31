import cip.*;
import java.nio.file.*;

/** Isto sto i prava ploca u ploca.py: Skripta slika.bin izlaz.bin [pocetak(hex) kraj(hex) bajtova]... Upise granice, saceka da se zavrsi i snimi pocetak RAM-a. */
public class Skripta {
    public static void main(String[] s) throws Exception {
        Mcu m = new Mcu(); m.load(0x08000000, Files.readAllBytes(Paths.get(s[0]))); m.reset(); m.run(1e6);
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        for (int i = 2; i < s.length; i += 3) {
            for (int k = 1; k >= 0; k--) { int v = Integer.parseUnsignedInt(s[i + k], 16); m.put(k == 1 ? 0x20017F00 : 0x20017F04, new byte[] {(byte) v, (byte) (v >> 8), (byte) (v >> 16), (byte) (v >> 24)}); }
            double end = m.nanos() + 30e9;
            while (m.cpu.read32(0x20017F04) != 0 && m.cpu.fault() == null && m.nanos() < end) m.run(m.nanos() + 1e6);
            if (m.cpu.fault() != null || m.cpu.read32(0x20017F04) != 0) { System.out.println("NIJE ZAVRSIO " + m.cpu.fault()); System.exit(1); }
            out.write(m.bytes(0x20000000, Integer.parseInt(s[i + 2])));
        }
        Files.write(Paths.get(s[1]), out.toByteArray());
        System.out.println(m.notes());
    }
}
