package dodatak;

import java.io.File;
import org.eclipse.core.commands.*;
import org.eclipse.core.resources.*;
import org.eclipse.core.runtime.*;
import org.eclipse.core.runtime.jobs.Job;
import org.eclipse.jface.dialogs.MessageDialog;
import org.eclipse.jface.viewers.*;
import org.eclipse.ui.*;
import org.eclipse.ui.handlers.HandlerUtil;

/** Dva dugmeta, Pokreni i Debug: sacuva, prevede otvoreni projekat i pusti ga u kartici. Program sa greskama se ne pokrece. */
public final class Pokreni extends AbstractHandler {
    private static final String TITLE = "Nucleo kartica";
    private static IProject lastProject;

    @Override public Object execute(ExecutionEvent event) throws ExecutionException {
        IWorkbenchWindow window = HandlerUtil.getActiveWorkbenchWindowChecked(event);
        IWorkbenchPage page = window.getActivePage();
        try { page.showView(Kartica.ID); } catch (PartInitException e) { throw new ExecutionException("Kartica ne može da se otvori", e); }
        IProject project = project(page);
        if (project == null) { tell(window, "Otvori main.c projekta koji hoćeš da pokreneš, pa klikni ponovo."); return null; }
        if (!page.saveAllEditors(true)) return null;
        lastProject = project;
        boolean debug = event.getCommand().getId().endsWith(".debug");
        Job job = new Job("Nucleo kartica: prevodim " + project.getName()) {
            @Override protected IStatus run(IProgressMonitor monitor) {
                String problem = null;
                try {
                    project.refreshLocal(IResource.DEPTH_INFINITE, monitor);      // izmene van editora
                    project.build(IncrementalProjectBuilder.INCREMENTAL_BUILD, monitor);
                    project.refreshLocal(IResource.DEPTH_INFINITE, monitor);
                    if (project.findMaxProblemSeverity(IMarker.PROBLEM, true, IResource.DEPTH_INFINITE) == IMarker.SEVERITY_ERROR) problem = "Program ima greške, pa nije pokrenut. Pogledaj karticu Problems.";
                } catch (CoreException e) { problem = "Prevođenje nije uspelo: " + e.getStatus().getMessage(); }
                if (monitor.isCanceled()) return Status.CANCEL_STATUS;
                File elf = newest(project.getLocation().toFile());
                if (problem == null && elf == null) problem = "Projekat " + project.getName() + " još nije preveden (čekić), ili nije za STM32.";
                String text = problem;
                window.getShell().getDisplay().asyncExec(() -> { if (window.getShell().isDisposed()) return; if (text != null) tell(window, text); else start(window, project, elf, debug); });
                return Status.OK_STATUS;
            }
        };
        job.setUser(false);
        job.schedule();
        return null;
    }

    private static void start(IWorkbenchWindow window, IProject project, File elf, boolean debug) {
        try {
            Debag.stop();
            // Debug perspektiva ima svoj raspored, pa se kartica u njoj otvara posebno. Simulator je isti.
            if (debug) PlatformUI.getWorkbench().showPerspective("org.eclipse.debug.ui.DebugPerspective", window);
            Kartica view = (Kartica) window.getActivePage().showView(Kartica.ID);
            view.run(elf);
            String problem = debug ? Debag.start(project, elf, view.debugPort(), view.readerPort(), view::say) : null;
            if (problem != null) tell(window, problem);
        } catch (CoreException | java.io.IOException e) { tell(window, "Nije uspelo: " + e.getMessage()); }
    }

    private static void tell(IWorkbenchWindow w, String s) { MessageDialog.openInformation(w.getShell(), TITLE, s); }

    /** Projekat fajla u editoru; ako ga nema, izabrani projekat, pa poslednji pokrenut, pa jedini otvoren. */
    private static IProject project(IWorkbenchPage page) {
        IEditorPart editor = page.getActiveEditor();
        IResource r = editor == null ? null : Adapters.adapt(editor.getEditorInput(), IResource.class);
        if (r == null) {
            ISelection s = page.getWorkbenchWindow().getSelectionService().getSelection("org.eclipse.ui.navigator.ProjectExplorer");
            Object o = s instanceof IStructuredSelection ? ((IStructuredSelection) s).getFirstElement() : null;
            if (o != null) r = Adapters.adapt(o, IResource.class);
        }
        if (r != null && r.getProject() != null) return r.getProject();
        if (lastProject != null && lastProject.isAccessible()) return lastProject;
        IProject only = null;
        for (IProject p : ResourcesPlugin.getWorkspace().getRoot().getProjects()) if (p.isOpen()) { if (only != null) return null; only = p; }
        return only;
    }

    private static File newest(File project) {
        File best = null;
        File[] dirs = project.listFiles(File::isDirectory);
        if (dirs != null) for (File d : dirs) {
            File[] elfs = d.listFiles((x, n) -> n.endsWith(".elf"));
            if (elfs != null) for (File f : elfs) if (best == null || f.lastModified() > best.lastModified()) best = f;
        }
        return best;
    }
}
