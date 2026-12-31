import cip.*;
import java.nio.file.*;

/** Izvrsi sliku fleša do kraja i snimi deo RAM-a: Slika ulaz.bin izlaz.bin adresa(hex) duzina. Za poredjenje sa Renode-om. */
public class Slika {
    public static void main(String[] s) throws Exception {
        Cpu cpu = new Cpu(new Bus() {
            public int read(int a, int size, long now) { return 0; }
            public void write(int a, int size, int v, long now) { }
            public long nextEvent() { return Long.MAX_VALUE; }
            public void advance(long now) { }
        }, 4 << 20, 4 << 20);
        cpu.load(0x08000000, Files.readAllBytes(Paths.get(s[0])));
        cpu.reset(); cpu.run(2_000_000_000L);
        if (cpu.fault() != null) System.out.println("GRESKA: " + cpu.fault());
        int a = Integer.parseUnsignedInt(s[2], 16), len = Integer.parseInt(s[3]);
        byte[] out = new byte[len];
        for (int i = 0; i < len; i++) out[i] = (byte) (cpu.read32(a + i & ~3) >>> (a + i & 3) * 8);
        Files.write(Paths.get(s[1]), out);
        System.out.println(cpu.instructions + " instrukcija, pc=" + Integer.toHexString(cpu.r[15]));
    }
}
