package dodatak;

import com.st.stm32cube.ide.mcu.debug.launch.livedata.IGDBLiveDataService;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.eclipse.cdt.dsf.concurrent.*;
import org.eclipse.cdt.dsf.mi.service.command.output.*;
import org.eclipse.cdt.dsf.service.*;
import org.osgi.framework.*;

/**
 * Podaci za prozor Live Expressions iz CubeIDE-a dok program radi u kartici.
 * Prozor u Debug sesiji trazi servis IGDBLiveDataService. Ovaj ima svoj GDB na ulazu simulatora koji samo cita,
 * jer glavni GDB dok program radi ne odgovara na pitanja.
 */
final class Uzivo extends AbstractDsfService implements IGDBLiveDataService {
    private final File gdb, elf;
    private final int port;
    private final java.util.function.Consumer<String> say;
    private static final int WAIT = 4000;            // ms; duze od ovoga znaci da se GDB zaglavio
    private final java.util.Timer clock = new java.util.Timer("Nucleo uzivo rok", true);
    private int failures;
    /** Sta je prozor napravio, redom. Kad se GDB zaglavi, novi dobije iste promenljive pod istim imenima. */
    private final List<String[]> made = new ArrayList<>();      // {ime, naredba}
    private volatile Process process;
    private volatile boolean closed;
    private Writer in;
    private BufferedReader out;
    private int token;

    private Uzivo(DsfSession session, File gdb, File elf, int port, java.util.function.Consumer<String> say) { super(session); this.say = say; this.gdb = gdb; this.elf = elf; this.port = port; }

    static void add(DsfSession session, File gdb, File elf, int port, java.util.function.Consumer<String> say) {
        session.getExecutor().execute(new DsfRunnable() {
            @Override public void run() { new Uzivo(session, gdb, elf, port, say).initialize(new RequestMonitor(ImmediateExecutor.getInstance(), null)); }
        });
    }
    @Override protected BundleContext getBundleContext() { return FrameworkUtil.getBundle(Uzivo.class).getBundleContext(); }
    @Override public void initialize(RequestMonitor rm) {
        super.initialize(new ImmediateRequestMonitor(rm) {
            @Override protected void handleSuccess() { register(new String[] {IGDBLiveDataService.class.getName()}, new Hashtable<String, String>()); rm.done(); }
        });
    }
    @Override public void shutdown(RequestMonitor rm) {
        closed = true; clock.cancel(); Process p = process; if (p != null) p.destroy();
        unregister(); super.shutdown(rm);
    }

    @Override public MIVarCreateInfo createVar(String e) {
        String name = "nucleo" + ++created, command = "-var-create " + name + " * " + quote(e);
        MIOutput o = ask(command); if (o == null) return null;
        remember(name, command); return new MIVarCreateInfo(o);
    }
    private int created;
    private synchronized void remember(String name, String command) { for (String[] m : made) if (m[1].equals(command)) return; made.add(new String[] {name, command}); }
    private synchronized void forget(String name) { made.removeIf(m -> m[0].equals(name) || m[0].startsWith(name + ".")); }
    @Override public MIVarDeleteInfo deleteVar(String name) { forget(name); MIOutput o = ask("-var-delete " + name); return o == null ? null : new MIVarDeleteInfo(o); }
    @Override public MIVarListChildrenInfo listVarChildren(String name, int from, int to) {
        String command = "-var-list-children " + name + (from >= 0 && to > from ? " " + from + " " + to : "");
        MIOutput o = ask(command); if (o == null) return null;
        remember(name, command); return new MIVarListChildrenInfo(o);
    }
    @Override public String evaluateVarExpression(String name) { MIOutput o = ask("-var-evaluate-expression " + name); return o == null ? null : new MIVarEvaluateExpressionInfo(o).getValue(); }
    @Override public String evaluateExpression(String e) { MIOutput o = ask("-data-evaluate-expression " + quote(e)); return o == null ? null : new MIDataEvaluateExpressionInfo(o).getValue(); }
    @Override public MIVarUpdateInfo updateVar(String name) { MIOutput o = ask("-var-update 1 " + name); return o == null ? null : new MIVarUpdateInfo(o); }
    @Override public MIVarSetFormatInfo setFormatVar(String name, String format) {
        String f = format.startsWith("HEX") ? "hexadecimal" : format.startsWith("BINARY") ? "binary" : format.startsWith("OCTAL") ? "octal" : format.startsWith("DECIMAL") ? "decimal" : "natural";
        String command = "-var-set-format " + name + " " + f; MIOutput o = ask(command); if (o == null) return null;
        remember(name, command); return new MIVarSetFormatInfo(o);
    }

    /** Prozor zove iz svoje niti i ceka odgovor. null znaci da izraz ne moze da se izracuna. */
    private synchronized MIOutput ask(String command) {
        if (closed || failures >= 3) return null;
        try {
            if (process == null) start();
            MIOutput o = send(command); failures = 0; return o;
        } catch (IOException e) {
            if (process != null) { process.destroy(); process = null; }
            if (!closed && ++failures < 3) return ask(command);         // novi GDB, isto pitanje
            if (!closed && failures == 3) { Debag.log(e); say.accept("Live Expressions ne odgovara. Pokreni Debug ponovo."); }
            return null;
        }
    }
    private void start() throws IOException {
        process = new ProcessBuilder(gdb.getPath(), "-q", "-nx", "--interpreter=mi2").redirectErrorStream(true).start();
        if (closed) process.destroy();
        in = new OutputStreamWriter(process.getOutputStream(), StandardCharsets.UTF_8);
        out = new BufferedReader(new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8));
        send("-gdb-set confirm off");
        send("-gdb-set stack-cache off");
        if (send("-file-exec-and-symbols " + quote(elf.getPath().replace('\\', '/'))) == null || send("-target-select remote 127.0.0.1:" + port) == null) throw new IOException();
        for (String[] m : made) send(m[1]);
    }
    private MIOutput send(String command) throws IOException {
        Process asked = process;
        java.util.TimerTask late = new java.util.TimerTask() { @Override public void run() { asked.destroyForcibly(); } };      // readLine tada vrati null
        try { clock.schedule(late, WAIT); } catch (IllegalStateException e) { throw new IOException(e); }
        try { return exchange(command); } finally { late.cancel(); }
    }
    private MIOutput exchange(String command) throws IOException {
        String id = String.valueOf(++token), line;
        in.write(id + command + "\n"); in.flush();
        while ((line = out.readLine()) != null) {
            if (!line.startsWith(id + "^")) continue;
            MIResultRecord r = new MIParser().parseMIResultRecord(line);
            return r == null || line.startsWith(id + "^error") ? null : new MIOutput(r, new MIOOBRecord[0]);
        }
        throw new IOException();
    }
    private static String quote(String s) { return "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\""; }
}
