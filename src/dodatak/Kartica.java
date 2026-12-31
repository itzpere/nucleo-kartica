package dodatak;

import java.io.*;
import java.util.Collections;
import org.eclipse.core.resources.*;
import org.eclipse.core.runtime.CoreException;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.ui.ide.IDE;
import org.eclipse.ui.part.ViewPart;
import ploca.Simulacija;
import prozor.Panel;

/** Kartica u CubeIDE-u. Simulator zivi dok je kartica otvorena. */
public final class Kartica extends ViewPart {
    public static final String ID = "nucleo.kartica";
    private Simulacija sim;
    private Panel panel;
    private File elf;

    @Override public void createPartControl(Composite parent) { sim = new Simulacija(); panel = new Panel(parent, sim); panel.open = this::open; }
    @Override public void setFocus() { panel.setFocus(); }
    @Override public void dispose() { if (sim != null) sim.close(); super.dispose(); }

    void run(File elf) { this.elf = elf; sim.load(elf); }
    int debugPort() throws IOException { return sim.debugPort(); }
    int readerPort() throws IOException { return sim.readerPort(); }

    /** Otvori red u editoru. Putanje u .elf-u su prema folderu u kome je preveden (Debug). */
    private void open(String path, int line) {
        try {
            File f = new File(path); if (!f.isAbsolute()) f = new File(elf.getParentFile(), path);
            IFile[] found = ResourcesPlugin.getWorkspace().getRoot().findFilesForLocationURI(f.getCanonicalFile().toURI());
            if (found.length == 0) return;
            IMarker m = found[0].createMarker(IMarker.TEXT);
            m.setAttributes(Collections.singletonMap(IMarker.LINE_NUMBER, line));
            IDE.openEditor(getSite().getPage(), m);
            m.delete();
        } catch (IOException | CoreException e) { }
    }
}
