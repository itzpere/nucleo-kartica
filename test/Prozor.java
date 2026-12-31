import java.io.File;
import org.eclipse.swt.SWT;
import org.eclipse.swt.graphics.*;
import org.eclipse.swt.layout.FillLayout;
import org.eclipse.swt.widgets.*;
import ploca.Simulacija;
import prozor.Panel;

/** Kartica u obicnom prozoru: Prozor program.elf sirina visina slika.png sekundi [obrti] [dugme ili izbor...]. Dugmad se pritisnu na pocetku. */
public class Prozor {
    static void press(Composite c, String text) {
        for (Control k : c.getChildren()) {
            if (k instanceof Button && ((Button) k).getText().equals(text)) { ((Button) k).setSelection(true); k.notifyListeners(SWT.Selection, new Event()); }
            if (k instanceof Combo && ((Combo) k).indexOf(text) >= 0) { ((Combo) k).setText(text); k.notifyListeners(SWT.Selection, new Event()); }
            if (k instanceof org.eclipse.swt.custom.CTabFolder) for (org.eclipse.swt.custom.CTabItem t : ((org.eclipse.swt.custom.CTabFolder) k).getItems()) if (t.getText().equals(text)) { ((org.eclipse.swt.custom.CTabFolder) k).setSelection(t); k.notifyListeners(SWT.Selection, new Event()); }
            if (k instanceof Composite) press((Composite) k, text);
        }
    }
    public static void main(String[] a) {
        Display d = new Display(); Shell s = new Shell(d); s.setLayout(new FillLayout());
        Simulacija sim = new Simulacija(); new Panel(s, sim);
        s.setSize(Integer.parseInt(a[1]), Integer.parseInt(a[2])); s.open();
        sim.load(new File(a[0]));
        for (int i = 6; i < a.length; i++) press(s, a[i]);
        if (a.length > 5) d.timerExec(1000, () -> sim.turn(Integer.parseInt(a[5])));
        d.timerExec((int) (1000 * Double.parseDouble(a[4])), () -> {
            Image i = new Image(d, s.getClientArea()); GC g = new GC(s); g.copyArea(i, 0, 0); g.dispose();
            ImageLoader l = new ImageLoader(); l.data = new ImageData[] {i.getImageData()}; l.save(a[3], SWT.IMAGE_PNG); s.dispose();
        });
        while (!s.isDisposed()) if (!d.readAndDispatch()) d.sleep();
    }
}
