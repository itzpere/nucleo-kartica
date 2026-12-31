package ploca;

import cip.Mcu;
import java.io.*;
import java.nio.*;
import java.nio.file.*;

/** Upis prevedenog programa u cip. */
public final class Elf {
    private Elf() { }

    public static void load(Mcu mcu, File file) throws IOException {
        ByteBuffer b = ByteBuffer.wrap(Files.readAllBytes(file.toPath())).order(ByteOrder.LITTLE_ENDIAN);
        try {
            if (b.getInt(0) != 0x464C457F || b.get(4) != 1 || b.getShort(18) != 40) throw new IOException(file.getName() + " nije program za STM32.");
            boolean any = false;
            for (int i = 0, p = b.getInt(28); i < b.getShort(44); i++, p += b.getShort(42)) {
                int size = b.getInt(p + 16), at = b.getInt(p + 12), from = b.getInt(p + 4);
                if (b.getInt(p) != 1 || size == 0) continue;
                boolean flash = at >= 0x08000000 && at - 0x08000000 + (long) size <= Mcu.FLASH_BYTES, ram = at >= 0x20000000 && at - 0x20000000 + (long) size <= Mcu.RAM_BYTES;
                if (!flash && !ram) throw new IOException(file.getName() + " ne staje u STM32F401RE. Da li je projekat za drugu ploču?");
                byte[] d = new byte[size];
                b.position(from); b.get(d);
                mcu.load(at, d);
                any |= flash;
            }
            if (!any) throw new IOException(file.getName() + " je prazan.");
        } catch (IndexOutOfBoundsException | BufferUnderflowException e) { throw new IOException(file.getName() + " nije ceo. Prevedi ga ponovo."); }
    }
}
