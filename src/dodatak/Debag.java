package dodatak;

import java.io.*;
import java.nio.file.*;
import org.eclipse.cdt.debug.core.sourcelookup.MappingSourceContainer;
import org.eclipse.cdt.debug.internal.core.sourcelookup.*;
import org.eclipse.cdt.dsf.gdb.launching.GdbLaunch;
import org.eclipse.core.resources.IProject;
import org.eclipse.core.runtime.*;
import org.eclipse.debug.core.*;
import org.eclipse.debug.core.sourcelookup.ISourceContainer;
import org.eclipse.debug.ui.DebugUITools;
import org.osgi.framework.*;

/** Pokrece obican Eclipse Debug (GDB Hardware Debugging), povezan sa simulatorom u kartici umesto sa plocom. */
final class Debag {
    private static final String TYPE = "org.eclipse.cdt.debug.gdbjtag.launchConfigurationType", J = "org.eclipse.cdt.debug.gdbjtag.core.", C = "org.eclipse.cdt.launch.", D = "org.eclipse.cdt.dsf.gdb.", MARK = "nucleo.kartica";
    private static ILaunchesListener pending;
    private Debag() { }

    /** Zavrsi prethodni Debug iz kartice: dva ne mogu da voze isti cip. */
    static void stop() {
        for (ILaunch l : DebugPlugin.getDefault().getLaunchManager().getLaunches()) try {
            if (l.getLaunchConfiguration() != null && l.getLaunchConfiguration().getAttribute(MARK, false) && !l.isTerminated()) l.terminate();
        } catch (CoreException e) { log(e); }
    }

    /** Vraca objasnjenje ako ne moze, inace null. */
    static String start(IProject project, File elf, int port, int reader, java.util.function.Consumer<String> say) {
        try {
            File gdb = gdb();
            if (gdb == null) return "U ovom CubeIDE-u nema programa arm-none-eabi-gdb, pa Debug ne može da krene.";
            ILaunchConfigurationType type = DebugPlugin.getDefault().getLaunchManager().getLaunchConfigurationType(TYPE);
            if (type == null) return "U ovom CubeIDE-u nema dodatka GDB Hardware Debugging, pa Debug ne može da krene.";
            ILaunchConfigurationWorkingCopy w = type.newInstance(null, project.getName() + " u Nucleo kartici");
            w.setAttribute(MARK, true);
            w.setAttribute(C + "PROJECT_ATTR", project.getName());
            w.setAttribute(C + "PROGRAM_NAME", elf.getAbsolutePath());
            w.setAttribute(C + "ATTR_BUILD_BEFORE_LAUNCH_ATTR", 0);                 // vec je prevedeno
            w.setAttribute(C + "DEBUGGER_START_MODE", "remote");
            gdb = runnable(gdb); w.setAttribute(D + "DEBUG_NAME", gdb.getAbsolutePath());
            w.setAttribute(D + "NON_STOP", false);
            w.setAttribute(D + "UPDATE_THREADLIST_ON_SUSPEND", false);
            w.setAttribute(J + "useRemoteTarget", true);
            w.setAttribute(J + "jtagDeviceId", "org.eclipse.cdt.debug.gdbjtag.core.jtagdevice.genericDevice");
            w.setAttribute(J + "jtagDevice", "Generic TCP/IP");
            w.setAttribute(J + "ipAddress", "127.0.0.1");
            w.setAttribute(J + "portNumber", port);
            w.setAttribute(J + "connection", "gdb:127.0.0.1:" + port);
            w.setAttribute(J + "doReset", false); w.setAttribute(J + "doHalt", false);
            w.setAttribute(J + "loadImage", false);                                 // program je vec u simulatoru
            w.setAttribute(J + "loadSymbols", true); w.setAttribute(J + "useProjBinaryForSymbols", true);
            w.setAttribute(J + "setStopAt", true); w.setAttribute(J + "stopAt", "main"); w.setAttribute(J + "setResume", true);
            plainPath(w, project, elf);
            live(gdb, elf, reader, say);
            DebugUITools.launch(w, ILaunchManager.DEBUG_MODE);
            return null;
        } catch (CoreException | IOException e) { return "Debug nije krenuo: " + e.getMessage(); }
    }

    /** Prozor Live Expressions: cim nastane nasa sesija, dobije servis koji mu cita vrednosti. Bez njega Debug i dalje radi. */
    private static void live(File gdb, File elf, int port, java.util.function.Consumer<String> say) {
        ILaunchManager all = DebugPlugin.getDefault().getLaunchManager();
        if (pending != null) all.removeLaunchListener(pending);
        all.addLaunchListener(pending = new ILaunchesListener() {
            @Override public void launchesAdded(ILaunch[] ls) {
                for (ILaunch l : ls) try {
                    if (!(l instanceof GdbLaunch) || !l.getLaunchConfiguration().getAttribute(MARK, false)) continue;
                    all.removeLaunchListener(this);
                    Uzivo.add(((GdbLaunch) l).getSession(), gdb, elf, port, say);
                } catch (CoreException e) { log(e); } catch (LinkageError e) { log(e); say.accept("Live Expressions ne radi u ovoj verziji CubeIDE-a. Debug radi, a vrednosti vidiš i pod Promenljive."); }
            }
            @Override public void launchesRemoved(ILaunch[] l) { }
            @Override public void launchesChanged(ILaunch[] l) { }
        });
    }

    /**
     * CDT ne prepoznaje nasa slova u putanji koju mu GDB javi (stignu kao \305\241). Zato GDB umesto foldera projekta vidi obicno ime,
     * a Eclipse ga vraca u pravi folder. Prvo cd, jer GDB inace nadje fajl preko radnog foldera i zaobidje zamenu. Radi se samo kad u putanji ima takvih slova.
     */
    private static void plainPath(ILaunchConfigurationWorkingCopy w, IProject project, File elf) throws CoreException {
        String real = project.getLocation().toOSString();
        if (real.chars().allMatch(c -> c < 128)) return;
        String plain = windows() ? "C:/nucleo-projekat" : "/nucleo-projekat";
        // Fajl se u programu zove Debug/../Core/Src/main.c, pa prvo menjamo i to "..", inace breakpointi ne nadju fajl.
        String sep = File.separator;
        w.setAttribute(J + "initCommands", "cd " + (windows() ? "C:/" : "/") + "\n" + replace(elf.getParent() + sep + "..", plain) + replace(real, plain));
        CSourceLookupDirector d = new CSourceLookupDirector();
        d.initializeDefaults(w);
        MappingSourceContainer map = new MappingSourceContainer("Nucleo kartica");
        map.setIsMappingWithBackendEnabled(false);        // inace CDT posalje GDB-u obrnutu zamenu i ponisti ovu
        map.addMapEntry(new MapEntrySourceContainer(plain, project.getLocation()));
        ISourceContainer[] old = d.getSourceContainers(), all = java.util.Arrays.copyOf(old, old.length + 1);
        System.arraycopy(old, 0, all, 1, old.length); all[0] = map;
        d.setSourceContainers(all);
        w.setAttribute(ILaunchConfiguration.ATTR_SOURCE_LOCATOR_ID, "org.eclipse.cdt.debug.core.sourceLocator");
        w.setAttribute(ILaunchConfiguration.ATTR_SOURCE_LOCATOR_MEMENTO, d.getMemento());
    }

    private static String replace(String from, String to) { return "set substitute-path \"" + from.replace("\\", "\\\\") + "\" \"" + to + "\"\n"; }

    static void log(Throwable e) { Platform.getLog(FrameworkUtil.getBundle(Debag.class)).log(new Status(IStatus.WARNING, MARK, "Nucleo kartica: " + e, e)); }

    /** GDB koji dolazi uz CubeIDE; ime dodatka se razlikuje na Windowsu i Linuxu. */
    private static File gdb() {
        String name = "tools/bin/arm-none-eabi-gdb" + (windows() ? ".exe" : "");
        File best = null;
        for (Bundle b : FrameworkUtil.getBundle(Debag.class).getBundleContext().getBundles()) {
            if (!b.getSymbolicName().contains(".externaltools.gnu-")) continue;
            try { File f = new File(FileLocator.getBundleFile(b), name); if (f.isFile() && (best == null || b.getSymbolicName().contains("gnu-tools-for-stm32"))) best = f; } catch (IOException e) { }
        }
        return best;
    }
    private static boolean windows() { return Platform.OS_WIN32.equals(Platform.getOS()); }

    /**
     * Novi Linux nema libncurses.so.5 koju ovaj GDB trazi. Ako bez nje ne radi, vraca mali omotac koji GDB-u da onu iz dodatka.
     * Promenljiva okruzenja u podesavanjima nije dovoljna: CDT bez nje prvo proverava verziju.
     */
    private static File runnable(File gdb) throws IOException {
        if (!Platform.OS_LINUX.equals(Platform.getOS()) || works(gdb)) return gdb;
        Bundle me = FrameworkUtil.getBundle(Debag.class);
        java.nio.file.Path dir = Platform.getStateLocation(me).append("gdb").toFile().toPath();
        Files.createDirectories(dir);
        for (String n : new String[] {"libncurses.so.5", "libtinfo.so.5"})
            if (!Files.exists(dir.resolve(n))) try (InputStream in = me.getEntry("linux/" + n).openStream()) { Files.copy(in, dir.resolve(n)); }
        File script = dir.resolve("arm-none-eabi-gdb").toFile();
        String text = "#!/bin/sh\nLD_LIBRARY_PATH=" + quote(dir.toString()) + "${LD_LIBRARY_PATH:+:$LD_LIBRARY_PATH} exec " + quote(gdb.getPath()) + " \"$@\"\n";
        Files.write(script.toPath(), text.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        script.setExecutable(true);
        return script;
    }
    private static String quote(String s) { return "'" + s.replace("'", "'\\''") + "'"; }
    private static boolean works(File gdb) {
        try {
            Process p = new ProcessBuilder(gdb.getPath(), "--version").redirectErrorStream(true).redirectOutput(new File("/dev/null")).start();
            return p.waitFor(5, java.util.concurrent.TimeUnit.SECONDS) && p.exitValue() == 0;
        } catch (IOException e) { return false; } catch (InterruptedException e) { Thread.currentThread().interrupt(); return false; }
    }
}
