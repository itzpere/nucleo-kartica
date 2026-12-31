package ploca;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;

/** Veza sa debagerom (GDB remote protokol), samo na 127.0.0.1, da Windows Firewall ne pita nista. */
final class Gdb {
    private static final String XML = xml();
    private final Simulacija sim;
    private final boolean reader;     // samo cita dok program radi (Live Expressions): ne zaustavlja i ne menja nista
    private final ServerSocket server;
    private Socket client;
    private OutputStream out;
    private boolean ack = true, waiting;
    static final PrintStream LOG = System.getProperty("nucleo.gdb") == null ? null : System.err;

    Gdb(Simulacija sim, boolean reader) throws IOException {
        this.sim = sim; this.reader = reader;
        server = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"));
        Thread t = new Thread(this::serve, reader ? "Nucleo uzivo" : "Nucleo debager"); t.setDaemon(true); t.start();
    }
    int port() { return server.getLocalPort(); }
    void close() { try { server.close(); } catch (IOException e) { } Socket c = client; if (c != null) try { c.close(); } catch (IOException e) { } }

    private void serve() {
        while (!server.isClosed()) {
            try (Socket s = server.accept()) {
                s.setTcpNoDelay(true); client = s; ack = true; waiting = false;
                out = new BufferedOutputStream(s.getOutputStream());
                if (!reader) sim.attach();
                try { talk(new BufferedInputStream(s.getInputStream())); } finally { client = null; if (!reader) sim.detach(); }
            } catch (IOException | RuntimeException e) { if (LOG != null) e.printStackTrace(LOG); }
        }
    }

    private void talk(InputStream in) throws IOException {
        for (int c; (c = in.read()) >= 0; ) {
            if (c == 3) { if (!reader) sim.interrupt(); continue; }
            if (c != '$') continue;
            ByteArrayOutputStream p = new ByteArrayOutputStream();
            while ((c = in.read()) != '#') {
                if (c < 0) return;
                p.write(c == '}' ? in.read() ^ 32 : c);
            }
            in.read(); in.read();       // TCP vec cuva od gresaka, pa se zbir ne proverava
            if (ack) raw("+");
            byte[] b = p.toByteArray(); String s = new String(b, StandardCharsets.ISO_8859_1);
            if (s.equals("k")) return;
            String reply;
            try { reply = answer(s, b); } catch (RuntimeException e) { reply = "E01"; }
            if (LOG != null) LOG.println("GDB " + (s.length() > 90 ? s.substring(0, 90) : s) + " -> " + (reply != null && reply.length() > 90 ? reply.substring(0, 90) : reply));
            if (reply != null) send(reply);
            if (s.startsWith("D")) return;
            if (s.equals("QStartNoAckMode")) ack = false;
        }
    }

    private synchronized void raw(String s) throws IOException { out.write(s.getBytes(StandardCharsets.ISO_8859_1)); out.flush(); }
    private synchronized void send(String s) throws IOException {
        int sum = 0; for (int i = 0; i < s.length(); i++) sum += s.charAt(i);
        raw("$" + s + "#" + String.format("%02x", sum & 255));
    }
    /** Program je stao: signal 5 breakpoint ili korak, 2 pauza, 11 pad. */
    synchronized void stopped(int signal, String watch) {
        if (!waiting || client == null) return;
        waiting = false;
        try { String s = String.format("T%02x", signal) + (watch.isEmpty() ? "" : "watch:" + watch + ";") + "thread:1;"; if (LOG != null) LOG.println("STOP " + s); send(s); } catch (IOException e) { }
    }

    private String answer(String s, byte[] b) {
        if (reader && "GPMXZzcsvC".indexOf(s.charAt(0)) >= 0 || reader && s.startsWith("qRcmd")) return "";
        switch (s.charAt(0)) {
            case '?': return "S05";
            case 'H': case 'T': return "OK";
            case '!': return "";
            case 'D': return "OK";
            case 'g': { StringBuilder r = new StringBuilder(); for (int i = 0; i < 34; i++) r.append(register(i)); return r.toString(); }
            case 'G': { for (int i = 0, at = 1; i < 34; i++) { int n = i > 16 && i < 33 ? 16 : 8; set(i, s.substring(at, at + n)); at += n; } return "OK"; }
            case 'p': { int i = hex(s.substring(1)); return i < 34 ? register(i) : "E01"; }
            case 'P': { int e = s.indexOf('='); set(hex(s.substring(1, e)), s.substring(e + 1)); return "OK"; }
            case 'm': { int[] a = two(s.substring(1)); byte[] m = a[1] > 0x4000 ? null : sim.memory(a[0], a[1]); return m == null ? "E01" : hex(m); }
            case 'M': { int c = s.indexOf(':'); int[] a = two(s.substring(1, c)); return sim.memory(a[0], unhex(s.substring(c + 1))) ? "OK" : "E01"; }
            case 'X': { int c = s.indexOf(':'); int[] a = two(s.substring(1, c)); return sim.memory(a[0], java.util.Arrays.copyOfRange(b, c + 1, b.length)) ? "OK" : "E01"; }
            case 'Z': case 'z': {
                String[] f = s.split(",|;"); boolean on = s.charAt(0) == 'Z'; int a = hex(f[1]);
                if (s.charAt(1) <= '1') { sim.breakpoint(a, on); return "OK"; }
                return s.charAt(1) == '2' ? sim.watch(a, hex(f[2]), on) ? "OK" : "E01" : "";
            }
            case 'c': return go(false, 0, 0);
            case 's': return go(true, 0, 0);
            case 'v':
                if (s.equals("vCont?")) return "vCont;c;C;s;S;r";
                if (!s.startsWith("vCont;")) return "";
                String a = s.substring(6).split(";")[0].split(":")[0];
                if (a.startsWith("r")) { int[] r = {hex(a.substring(1, a.indexOf(','))), hex(a.substring(a.indexOf(',') + 1))}; return go(true, r[0], r[1]); }
                return go(a.charAt(0) == 's' || a.charAt(0) == 'S', 0, 0);
            case 'q': return query(s);
            case 'Q': return s.equals("QStartNoAckMode") ? "OK" : "";
            default: return "";
        }
    }

    private String go(boolean step, int from, int to) { synchronized (this) { waiting = true; } sim.go(step, from, to); return null; }

    private String query(String s) {
        if (s.startsWith("qSupported")) return "PacketSize=4000;qXfer:features:read+;QStartNoAckMode+;vContSupported+";
        if (s.equals("qC")) return "QC1";
        if (s.equals("qfThreadInfo")) return "m1";
        if (s.equals("qsThreadInfo")) return "l";
        if (s.startsWith("qAttached")) return "1";
        if (s.startsWith("qXfer:features:read:target.xml:")) {
            int[] a = two(s.substring(s.lastIndexOf(':') + 1)); int end = Math.min(XML.length(), a[0] + a[1]);
            return a[0] >= XML.length() ? "l" : (end == XML.length() ? "l" : "m") + XML.substring(a[0], end);
        }
        if (s.startsWith("qRcmd,")) { if (new String(unhex(s.substring(6)), StandardCharsets.US_ASCII).contains("reset")) sim.restart(); return "OK"; }
        return "";
    }

    // Registri: 0-15, 16 xPSR, 17-32 d0-d15, 33 FPSCR
    private String register(int i) {
        // Citac uvek "stoji" na pocetku main: tako vidi i #define iz main.c (TIM1), a lokalne promenljive ne mogu da pokazu besmislicu.
        if (reader) return i < 16 ? word(i == 15 ? sim.mainAddress() : 0xF0000000) : i == 16 ? word(1 << 24) : i == 33 ? word(0) : word(0) + word(0);
        return i < 17 ? word(sim.register(i)) : i == 33 ? word(sim.register(49)) : word(sim.register(17 + 2 * (i - 17))) + word(sim.register(18 + 2 * (i - 17)));
    }
    private void set(int i, String v) {
        byte[] b = unhex(v);
        if (i < 17) sim.register(i, word(b, 0)); else if (i == 33) sim.register(49, word(b, 0));
        else { sim.register(17 + 2 * (i - 17), word(b, 0)); sim.register(18 + 2 * (i - 17), word(b, 4)); }
    }
    private static String word(int x) { return String.format("%08x", Integer.reverseBytes(x)); }
    private static int word(byte[] b, int i) { return b[i] & 255 | (b[i + 1] & 255) << 8 | (b[i + 2] & 255) << 16 | b[i + 3] << 24; }

    private static int hex(String s) { return (int) Long.parseLong(s, 16); }
    private static int[] two(String s) { int c = s.indexOf(','); return new int[] {hex(s.substring(0, c)), hex(s.substring(c + 1))}; }
    private static String hex(byte[] b) { StringBuilder s = new StringBuilder(2 * b.length); for (byte x : b) s.append(Character.forDigit(x >> 4 & 15, 16)).append(Character.forDigit(x & 15, 16)); return s.toString(); }
    private static byte[] unhex(String s) { byte[] b = new byte[s.length() / 2]; for (int i = 0; i < b.length; i++) b[i] = (byte) Integer.parseInt(s.substring(2 * i, 2 * i + 2), 16); return b; }

    private static String xml() {
        StringBuilder s = new StringBuilder("<?xml version=\"1.0\"?><!DOCTYPE target SYSTEM \"gdb-target.dtd\"><target><architecture>arm</architecture><feature name=\"org.gnu.gdb.arm.m-profile\">");
        for (int i = 0; i < 16; i++) s.append("<reg name=\"").append(i < 13 ? "r" + i : i == 13 ? "sp" : i == 14 ? "lr" : "pc").append("\" bitsize=\"32\" regnum=\"").append(i).append(i == 13 ? "\" type=\"data_ptr\"/>" : i == 15 ? "\" type=\"code_ptr\"/>" : "\"/>");
        s.append("<reg name=\"xpsr\" bitsize=\"32\" regnum=\"16\"/></feature><feature name=\"org.gnu.gdb.arm.vfp\">");
        for (int i = 0; i < 16; i++) s.append("<reg name=\"d").append(i).append("\" bitsize=\"64\" type=\"ieee_double\"/>");
        return s.append("<reg name=\"fpscr\" bitsize=\"32\" type=\"int\" group=\"float\"/></feature></target>").toString();
    }
}
