import java.io.File;
import ploca.*;

/** Simulator bez prozora za probu sa pravim GDB-om: Debager program.elf sekundi. Ispise port, pa na kraju stanje. */
public class Debager {
    public static void main(String[] a) throws Exception {
        Simulacija s = new Simulacija(); s.load(new File(a[0]));
        System.out.println(s.debugPort() + (a.length > 2 ? " " + s.readerPort() : "")); System.out.flush();
        Thread.sleep((long) (1000 * Double.parseDouble(a[1])));
        Simulacija.Stanje x = s.read(null);
        System.out.println(x.problem + " | " + x.place + " | " + x.warnings);
        for (String[] v : s.variables()) System.out.println("  " + v[2] + " " + v[0] + " = " + v[1]);
        System.exit(0);
    }
}
