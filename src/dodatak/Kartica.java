package dodatak;

import java.io.*;
import java.util.Collections;
import org.eclipse.core.resources.*;
import org.eclipse.core.runtime.CoreException;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.ui.*;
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

    /** Kad zatvoris karticu u jednom rasporedu (Debug), ona i dalje zivi u drugom (C/C++), pa dispose() ne stigne. Debug se svejedno gasi. */
    private final IPartListener2 closing = new IPartListener2() {
        private IPerspectiveDescriptor shown;
        @Override public void partActivated(IWorkbenchPartReference p) { }
        @Override public void partBroughtToTop(IWorkbenchPartReference p) { }
        @Override public void partClosed(IWorkbenchPartReference p) { }
        @Override public void partOpened(IWorkbenchPartReference p) { }
        @Override public void partInputChanged(IWorkbenchPartReference p) { }
        @Override public void partVisible(IWorkbenchPartReference p) {
            if (ID.equals(p.getId())) shown = p.getPage().getPerspective();
            else if ("Live Expressions".equals(p.getTitle())) { org.eclipse.swt.widgets.Shell s = p.getPage().getWorkbenchWindow().getShell(); s.getDisplay().asyncExec(() -> { if (!s.isDisposed()) columns(s); }); }
        }
        @Override public void partHidden(IWorkbenchPartReference p) { check(p); }
        @Override public void partDeactivated(IWorkbenchPartReference p) { check(p); }      // jedino ovo stigne kad je otvorena i u drugom rasporedu
        private void check(IWorkbenchPartReference p) {
            if (!ID.equals(p.getId())) return;
            IWorkbenchPage page = p.getPage(); IPerspectiveDescriptor in = shown;
            // posle, kad se vidi da li je samo promenjen raspored ili je kartica stvarno zatvorena
            org.eclipse.swt.widgets.Display.getCurrent().asyncExec(() -> { if (page.getPerspective() == in && page.findViewReference(ID) == null) Debag.stop(); });
        }
    };

    @Override public void createPartControl(Composite parent) { sim = new Simulacija(); org.eclipse.core.runtime.preferences.IEclipsePreferences p = org.eclipse.core.runtime.preferences.InstanceScope.INSTANCE.getNode(ID); panel = new Panel(parent, sim, p.get("podesavanja", ""), x -> { p.put("podesavanja", x); try { p.flush(); } catch (org.osgi.service.prefs.BackingStoreException e) { Debag.log(e); } }); panel.open = this::open; getSite().getPage().addPartListener(closing); }
    @Override public void setFocus() { panel.setFocus(); }
    @Override public void dispose() { getSite().getPage().removePartListener(closing); Debag.stop(); if (sim != null) sim.close(); super.dispose(); }

    /** U uzanom prozoru Live Expressions kolona Value ostane van ekrana, a ona je najvaznija. Suzi kolone da stanu sve tri. */
    private static void columns(Composite in) {
        for (org.eclipse.swt.widgets.Control c : in.getChildren()) {
            if (c instanceof org.eclipse.swt.widgets.Tree && c.isVisible()) {
                org.eclipse.swt.widgets.TreeColumn[] t = ((org.eclipse.swt.widgets.Tree) c).getColumns();
                if (t.length < 3 || !t[0].getText().equals("Expression") || !t[1].getText().equals("Type") || !t[2].getText().equals("Value")) continue;
                int w = ((org.eclipse.swt.widgets.Tree) c).getClientArea().width, sum = 0;
                for (org.eclipse.swt.widgets.TreeColumn x : t) sum += x.getWidth();
                if (w > 150 && sum > w) for (int i = 0; i < t.length; i++) t[i].setWidth(i > 2 ? 0 : w * new int[] {45, 20, 35}[i] / 100);
            } else if (c instanceof Composite) columns((Composite) c);
        }
    }

    void run(File elf) { this.elf = elf; sim.load(elf); }
    void say(String s) { sim.say(s); }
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
        } catch (IOException | CoreException e) { Debag.log(e); }
    }
}
