import cip.*;
/** Pokrece zaboravljeno.elf i proverava prekide, UART i softverski reset. TIM3 ima 19 umesto 20: dok se TIM2 vrti (~2 ms), dva update-a se stope u jedan. */
public class Prekidi {
    public static void main(String[] a) throws Exception {
        Mcu m = new Mcu(); StringBuilder s = new StringBuilder(); m.serial = (v, b) -> s.append((char) v);
        Brzina.elf(m, a[0]); m.reset();
        m.run(20.5e6); int[] x = new int[4]; for (int i = 0; i < 4; i++) x[i] = m.cpu.read32(0x20000000 + 4 * i);
        boolean ok = x[0] == 1000 && x[1] == 19 && x[3] == 4;
        m.send("abc".getBytes(), 115200); m.run(21.5e6); ok &= s.toString().equals("bcd") && m.cpu.read32(0x2000000C) == 0x14;
        System.out.println((ok ? "prekidi dobro: " : "PREKIDI LOSE: ") + java.util.Arrays.toString(x) + " " + s + " start posle reseta 0x" + Integer.toHexString(m.cpu.read32(0x2000000C)) + " " + m.cpu.fault() + m.notes());
    }
}
