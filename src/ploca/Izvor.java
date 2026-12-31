package ploca;

import java.io.*;
import java.nio.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/** Sta .elf zna o izvornom kodu (DWARF 2-4): funkcije, redovi i promenljive iz tvojih fajlova. */
public final class Izvor {
    /** Promenljiva sa stalnim mestom u RAM-u: globalna ili static. */
    public static final class Promenljiva {
        public final String name, file; public final int address, size, count;
        private final char kind;            // i = sa znakom, u = bez znaka, f = float, b = bool, c = char
        private final Map<Integer, String> names;
        Promenljiva(String name, String file, int address, int size, int count, char kind, Map<Integer, String> names) {
            this.name = name; this.file = file; this.address = address; this.size = size; this.count = count; this.kind = kind; this.names = names;
        }
        public int bytes() { return size * count; }
        public String show(byte[] b) {
            StringBuilder s = new StringBuilder();
            for (int i = 0; i < Math.min(count, 8); i++) s.append(i == 0 ? "" : ", ").append(one(b, i * size));
            return count == 1 ? s.toString() : "{" + s + (count > 8 ? ", …}" : "}");
        }
        private String one(byte[] b, int at) {
            long u = 0; for (int i = size - 1; i >= 0; i--) u = u << 8 | b[at + i] & 255;
            long v = size == 8 ? u : u << 64 - 8 * size >> 64 - 8 * size;
            if (names != null) { String n = names.get((int) v); if (n == null) n = names.get((int) u); return n == null ? "" + u : n + " (" + u + ")"; }
            if (kind == 'f') return size == 4 ? "" + Float.intBitsToFloat((int) u) : "" + Double.longBitsToDouble(u);
            if (kind == 'b') return u == 0 ? "false" : "true";
            if (kind == 'c' && u >= 32 && u < 127) return u + " '" + (char) u + "'";
            return kind == 'i' ? "" + v : Long.toUnsignedString(u);
        }
    }

    public final List<Promenljiva> variables = new ArrayList<>();
    private final TreeMap<Integer, String> functions = new TreeMap<>();
    private final Map<Integer, Integer> sizes = new HashMap<>();
    private final Map<String, Integer> symbols = new HashMap<>();
    private final TreeMap<Integer, Object[]> rows = new TreeMap<>();      // adresa -> {putanja, red}, ili {null, 0} na kraju
    private ByteBuffer b;
    private final Map<String, int[]> sections = new HashMap<>();

    /** Nikad ne baca izuzetak: bez podataka o izvoru sve ostalo i dalje radi. */
    public Izvor(File elf) {
        try {
            b = ByteBuffer.wrap(Files.readAllBytes(elf.toPath())).order(ByteOrder.LITTLE_ENDIAN);
            int sh = b.getInt(32), n = b.getShort(48), names = b.getInt(sh + b.getShort(50) * 40 + 16);
            for (int i = 0, p = sh; i < n; i++, p += 40) sections.put(text(names + b.getInt(p)), new int[] {b.getInt(p + 16), b.getInt(p + 20)});
            try { symbols(); } catch (RuntimeException e) { }
            try { lines(); } catch (RuntimeException e) { }
            try { variables(); } catch (RuntimeException e) { }
        } catch (IOException | RuntimeException e) { }
        b = null;
        variables.sort(Comparator.comparing((Promenljiva v) -> !v.file.equals("main.c")).thenComparing(v -> v.file));
    }

    /** Adresa funkcije ili 0. */
    public int function(String name) { return symbols.getOrDefault(name, 0); }
    public String functionAt(int pc) {
        Map.Entry<Integer, String> f = functions.floorEntry(pc);
        return f == null || pc - f.getKey() >= Math.max(2, sizes.get(f.getKey())) ? null : f.getValue();
    }
    /** {putanja fajla, red} ili null. */
    public Object[] line(int pc) { Map.Entry<Integer, Object[]> l = rows.floorEntry(pc); return l == null || l.getValue()[0] == null ? null : l.getValue(); }
    /** "funkcija klik, main.c red 123", koliko se zna. */
    public String where(int pc) {
        String f = functionAt(pc); Object[] l = line(pc);
        return (f == null ? "adresa 0x" + Integer.toHexString(pc) : "funkcija " + f) + (l == null ? "" : ", " + base((String) l[0]) + " red " + l[1]);
    }
    private static String base(String p) { return p.substring(Math.max(p.lastIndexOf('/'), p.lastIndexOf('\\')) + 1); }

    // Citanje

    private String text(int p) { int e = p; while (b.get(e) != 0) e++; byte[] x = new byte[e - p]; b.position(p); b.get(x); return new String(x, StandardCharsets.UTF_8); }
    private String text() { String s = text(b.position()); b.get(); return s; }
    private long uleb() { long v = 0; for (int s = 0; ; s += 7) { int x = b.get(); v |= (long) (x & 127) << s; if (x >= 0) return v; } }
    private long sleb() { long v = 0; for (int s = 0; ; ) { int x = b.get(); v |= (long) (x & 127) << s; s += 7; if (x >= 0) return s < 64 && (x & 64) != 0 ? v | -1L << s : v; } }
    private void skip(long n) { b.position(b.position() + (int) n); }

    private void symbols() {
        int[] t = sections.get(".symtab"), s = sections.get(".strtab");
        for (int p = t[0]; p < t[0] + t[1]; p += 16) {
            int type = b.get(p + 12) & 15, at = b.getInt(p + 4) & ~1;
            if (type != 2) continue;
            String name = text(s[0] + b.getInt(p));
            symbols.put(name, at);
            boolean strong = b.get(p + 12) >> 4 != 2;       // slabo ime je samo zamena, npr. za sve prekide bez funkcije
            if (strong || !functions.containsKey(at)) { functions.put(at, name); sizes.put(at, b.getInt(p + 8)); }
        }
    }

    private void lines() {
        int[] d = sections.get(".debug_line");
        for (int p = d[0], end; p < d[0] + d[1]; p = end) {
            end = p + 4 + b.getInt(p);
            int version = b.getShort(p + 4), program = p + 10 + b.getInt(p + 6);
            b.position(p + 10);
            int min = b.get() & 255; if (version >= 4) b.get();
            b.get(); int lineBase = b.get(), range = b.get() & 255, first = b.get() & 255;
            int[] args = new int[first]; for (int i = 1; i < first; i++) args[i] = b.get();
            List<String> dirs = new ArrayList<>(), files = new ArrayList<>(); dirs.add(""); files.add("");
            while (b.get(b.position()) != 0) dirs.add(text());
            b.get();
            while (b.get(b.position()) != 0) { String f = text(); int dir = (int) uleb(); uleb(); uleb(); files.add(dir == 0 || f.startsWith("/") || f.indexOf(':') == 1 ? f : dirs.get(dir) + "/" + f); }
            b.position(program);
            int pc = 0, file = 1, line = 1, start = 0;
            TreeMap<Integer, Object[]> part = new TreeMap<>();
            while (b.position() < end) {
                int op = b.get() & 255; boolean row = false;
                if (op >= first) { pc += (op - first) / range * min; line += lineBase + (op - first) % range; row = true; }
                else switch (op) {
                    case 0: {
                        int size = (int) uleb(), next = b.position() + size, sub = b.get();
                        if (sub == 1) { if (start >= 0x08000000) { rows.putAll(part); rows.put(pc, new Object[] {null, 0}); } part.clear(); pc = 0; file = 1; line = 1; start = 0; }
                        else if (sub == 2) { pc = b.getInt() & ~1; start = pc; }
                        b.position(next); break;
                    }
                    case 1: row = true; break;
                    case 2: pc += (int) uleb() * min; break;
                    case 3: line += (int) sleb(); break;
                    case 4: file = (int) uleb(); break;
                    case 8: pc += (255 - first) / range * min; break;
                    case 9: pc += b.getShort() & 0xFFFF; break;
                    default: for (int i = 0; i < args[op]; i++) uleb();
                }
                if (row) part.put(pc, new Object[] {files.get(file), line});
            }
        }
    }

    private static final class Die { int tag, parent, type, spec, size, location, count; long value; boolean declaration, bound; String name; int encoding; }

    private void variables() {
        int[] info = sections.get(".debug_info"), str = sections.get(".debug_str"), abb = sections.get(".debug_abbrev");
        for (int cu = info[0], end; cu < info[0] + info[1]; cu = end) {
            end = cu + 4 + b.getInt(cu);
            if (b.getShort(cu + 4) > 4) continue;
            Map<Integer, int[]> abbrev = new HashMap<>();
            b.position(abb[0] + b.getInt(cu + 6));
            for (int code; (code = (int) uleb()) != 0; ) {
                List<Integer> l = new ArrayList<>(); l.add((int) uleb()); l.add((int) b.get());
                while (true) { int at = (int) uleb(), form = (int) uleb(); if (at == 0 && form == 0) break; l.add(at); l.add(form); }
                abbrev.put(code, l.stream().mapToInt(x -> x).toArray());
            }
            b.position(cu + 11);
            Map<Integer, Die> dies = new LinkedHashMap<>();
            ArrayDeque<Integer> parents = new ArrayDeque<>();
            String unit = null;
            while (b.position() < end) {
                int at = b.position() - cu, code = (int) uleb();
                if (code == 0) { if (!parents.isEmpty()) parents.pop(); continue; }
                int[] a = abbrev.get(code);
                Die d = new Die(); d.tag = a[0]; d.parent = parents.isEmpty() ? 0 : parents.peek();
                for (int i = 2; i < a.length; i += 2) attribute(d, a[i], a[i + 1], str[0]);
                dies.put(at, d);
                if (unit == null) { unit = d.name == null ? "" : d.name; if (!mine(unit)) break; }
                if (a[1] != 0) parents.push(at);
            }
            if (!mine(unit)) continue;
            for (Die d : dies.values()) if (d.tag == 0x34 && d.location - 0x20000000 >= 0 && d.location - 0x20000000 < 0x18000) variable(dies, d, base(unit));
        }
    }

    private static boolean mine(String unit) {
        String f = base(unit);
        return f.endsWith(".c") && !unit.contains("Drivers") && !f.startsWith("system_") && !f.startsWith("stm32f4xx") && !f.startsWith("sys");
    }

    private void variable(Map<Integer, Die> dies, Die v, String file) {
        Die spec = dies.get(v.spec), t = dies.get(v.type != 0 ? v.type : spec == null ? 0 : spec.type);
        String name = v.name != null ? v.name : spec == null ? null : spec.name;
        int count = 1;
        while (t != null && (t.tag == 0x16 || t.tag == 0x35 || t.tag == 0x26 || t.tag == 1)) {      // typedef, volatile, const, niz
            if (t.tag == 1) for (Die x : dies.values()) if (x.tag == 0x21 && dies.get(x.parent) == t) count *= x.bound ? x.count + 1 : Math.max(1, x.count);
            t = dies.get(t.type);
        }
        if (name == null || t == null || t.tag != 0x24 && t.tag != 4 || t.size < 1 || t.size > 8 || count < 1 || count > 1024) return;
        Map<Integer, String> names = null;
        if (t.tag == 4) { names = new HashMap<>(); for (Die x : dies.values()) if (x.tag == 0x28 && dies.get(x.parent) == t) names.put((int) x.value, x.name); }
        char kind = t.encoding == 4 ? 'f' : t.encoding == 2 ? 'b' : t.encoding == 5 || t.encoding == 6 && t.name.startsWith("signed") ? 'i' : t.encoding == 8 && "char".equals(t.name) ? 'c' : 'u';
        for (Die p = dies.get(v.parent); p != null; p = dies.get(p.parent)) if (p.tag == 0x2E && p.name != null) { name += "  (" + p.name + ")"; break; }
        variables.add(new Promenljiva(name, file, v.location, t.size, count, kind, names));
    }

    private void attribute(Die d, int at, int form, int str) {
        long v = 0; String s = null; int block = -1, from = 0;
        switch (form) {
            case 0x01: v = b.getInt(); break;                                       // addr
            case 0x03: block = b.getShort() & 0xFFFF; break;
            case 0x04: block = b.getInt(); break;
            case 0x05: v = b.getShort() & 0xFFFF; break;
            case 0x06: case 0x17: case 0x13: case 0x10: v = b.getInt(); break;      // data4, sec_offset, ref4, ref_addr
            case 0x07: case 0x14: case 0x20: v = b.getLong(); break;
            case 0x08: s = text(); break;
            case 0x09: case 0x18: block = (int) uleb(); break;
            case 0x0A: block = b.get() & 255; break;
            case 0x0B: case 0x0C: case 0x11: v = b.get() & 255; break;
            case 0x0D: v = sleb(); break;
            case 0x0E: { int p = b.getInt(), here = b.position(); s = text(str + p); b.position(here); break; }
            case 0x0F: case 0x15: v = uleb(); break;
            case 0x12: v = b.getShort() & 0xFFFF; break;
            case 0x19: v = 1; break;
            default: throw new IllegalStateException("form " + form);
        }
        if (block >= 0) { from = b.position(); if (at == 2 && block == 5 && b.get(from) == 3) d.location = b.getInt(from + 1); b.position(from + block); return; }
        switch (at) {
            case 0x03: d.name = s; break;
            case 0x0B: d.size = (int) v; break;
            case 0x1C: d.value = v; break;
            case 0x2F: d.count = (int) v; d.bound = true; break;
            case 0x37: d.count = (int) v; break;
            case 0x3E: d.encoding = (int) v; break;
            case 0x47: d.spec = (int) v; break;
            case 0x49: d.type = (int) v; break;
            default:
        }
    }
}
