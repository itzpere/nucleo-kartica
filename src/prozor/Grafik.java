package prozor;

import org.eclipse.swt.SWT;
import org.eclipse.swt.graphics.*;
import org.eclipse.swt.widgets.*;
import ploca.Simulacija;

/** Signali kroz vreme. Pokazi misem na signal da vidis koliko traje, prevuci da izmeris bilo koji razmak. */
final class Grafik extends Canvas {
    private static final String[] NAME = {"PA9", "PA8", "PB10", "SW1", "ENC A", "ENC B"};
    private static final int[][] COLOR = {{255, 90, 80}, {255, 205, 40}, {70, 210, 110}, {120, 180, 255}, {200, 150, 255}, {240, 150, 210}};
    private static final int LEFT = 48;

    private final Simulacija sim;
    private final Color[] colors = new Color[NAME.length];
    private final Color back, grid, text;
    private final Font[] fonts = new Font[4];       // sve manja slova, za nisku karticu
    private final float[][] data = new float[Simulacija.SIGNALS][Simulacija.KEEP];
    private int span = 2000, have, mouse = -1, row = -1, from = -1;
    private boolean frozen;

    Grafik(Composite parent, Simulacija sim) {
        super(parent, SWT.DOUBLE_BUFFERED | SWT.NO_BACKGROUND);
        this.sim = sim;
        for (int i = 0; i < colors.length; i++) colors[i] = new Color(getDisplay(), COLOR[i][0], COLOR[i][1], COLOR[i][2]);
        back = new Color(getDisplay(), 24, 27, 31); grid = new Color(getDisplay(), 52, 58, 66); text = new Color(getDisplay(), 190, 198, 208);
        FontData f = getFont().getFontData()[0];
        for (int i = 0; i < 4; i++) fonts[i] = new Font(getDisplay(), f.getName(), Math.max(5, f.getHeight() - 2 * i), SWT.NORMAL);
        addListener(SWT.Dispose, e -> { for (Font x : fonts) x.dispose(); for (Color c : colors) c.dispose(); back.dispose(); grid.dispose(); text.dispose(); });
        addListener(SWT.Paint, e -> paint(e.gc));
        addListener(SWT.MouseMove, e -> { mouse = e.x; row = Math.max(0, e.y / Math.max(1, (getClientArea().height - 16) / NAME.length)); redraw(); });
        addListener(SWT.MouseExit, e -> { mouse = -1; redraw(); });
        addListener(SWT.MouseDown, e -> { from = e.x; redraw(); });
        addListener(SWT.MouseUp, e -> { from = -1; redraw(); });
    }

    void span(int ms) { span = ms; refresh(true); }
    void freeze(boolean on) { frozen = on; }
    /** Dok meris (drzis taster misa) slika stoji. */
    void refresh(boolean force) { if (!force && (frozen || from >= 0)) return; have = sim.signals(data, Simulacija.KEEP); redraw(); }

    private double msPerPixel() { return (double) span / Math.max(1, getClientArea().width - LEFT - 4); }
    private int index(int x) { return Simulacija.KEEP - span + (int) ((x - LEFT) * msPerPixel()); }

    private void paint(GC g) {
        Rectangle r = getClientArea();
        g.setBackground(back); g.fillRectangle(r);
        if (span == 0) { periods(g, r); return; }
        int h = (r.height - 16) / NAME.length, first = Simulacija.KEEP - have, w = r.width - LEFT - 4;
        double k = msPerPixel();
        for (Font f : fonts) { g.setFont(f); if (g.getFontMetrics().getHeight() <= h + 3) break; }
        g.setForeground(grid);
        int step = span / 5;
        for (int t = 0; t <= span; t += step) { int x = LEFT + (int) (t / k); g.drawLine(x, 0, x, r.height - 16); }
        g.setForeground(text);
        for (int t = step; t < span; t += step) { String s = span > 500 ? "-" + String.valueOf((span - t) / 1000.0).replaceAll("\\.0$", "").replace('.', ',') + " s" : "-" + (span - t) + " ms"; g.drawText(s, LEFT + (int) (t / k) - g.textExtent(s).x / 2, r.height - 15, true); }
        for (int i = 0; i < NAME.length; i++) {
            int top = i * h + 3, base = top + h - 7;
            g.setForeground(colors[i]); g.setBackground(colors[i]);
            g.drawText(NAME[i], 3, top + (h - 7 - g.getFontMetrics().getHeight()) / 2, true);
            int before = -1;
            for (int x = 0; x < w; x++) {
                int a = Math.max(0, Simulacija.KEEP - span + (int) (x * k)), b = Math.min(Simulacija.KEEP, Math.max(a + 1, Simulacija.KEEP - span + (int) ((x + 1) * k)));
                if (a < first) continue;
                float lo = 1, hi = 0;
                for (int j = a; j < b; j++) { lo = Math.min(lo, data[i][j]); hi = Math.max(hi, data[i][j]); }
                int y0 = base - Math.round(hi * (h - 7)), y1 = base - Math.round(lo * (h - 7));
                if (before >= 0) { y0 = Math.min(y0, before); y1 = Math.max(y1, before); }
                g.fillRectangle(LEFT + x, y0, 1, y1 - y0 + 2);      // linija duzine 0 se na GTK-u ne vidi
                before = base - Math.round(data[i][b - 1] * (h - 7));
            }
        }
        if (mouse < LEFT || row >= NAME.length) return;
        g.setForeground(text); g.drawLine(mouse, 0, mouse, r.height - 16);
        String s;
        if (from >= 0 && Math.abs(mouse - from) > 2) {
            g.drawLine(from, 0, from, r.height - 16);
            double ms = Math.abs(mouse - from) * k; s = Math.round(ms) + " ms";
        } else s = measure(row, Math.min(Simulacija.KEEP - 1, index(mouse)), first);
        if (s == null) return;
        Point p = g.textExtent(s); int x = Math.max(0, Math.min(r.width - p.x - 8, mouse + 8)), y = Math.min(r.height - p.y - 6, row * h + 2);
        g.setBackground(grid); g.fillRectangle(x, y, p.x + 8, p.y + 4); g.drawText(s, x + 4, y + 2, true);
    }

    /** Dve periode PWM-a, izracunate iz tajmera. Grafik kroz vreme pamti samo prosek svake milisekunde. */
    private void periods(GC g, Rectangle r) {
        for (Font f : fonts) { g.setFont(f); if (g.getFontMetrics().getHeight() <= r.height / 6) break; }
        int h = r.height / 3, w = r.width - LEFT - 6, line = g.getFontMetrics().getHeight();
        for (int i = 0; i < 3; i++) {
            double[] p = sim.pwm(i);
            int top = i * h + line + 6, base = (i + 1) * h - 6;
            g.setForeground(colors[i]); g.setBackground(colors[i]);
            g.drawText(NAME[i], 3, i * h + 3, true);
            if (p == null) { g.setForeground(text); g.drawText("nije PWM", LEFT, i * h + 3, true); continue; }
            double us = 1e6 / p[0], on = p[1];
            for (int k = 0; k < 2; k++) {
                int x0 = LEFT + k * w / 2, x1 = LEFT + (int) ((k + on) * w / 2), x2 = LEFT + (k + 1) * w / 2;
                if (x1 > x0) g.fillRectangle(x0, top, x1 - x0, 2);
                if (x2 > x1) g.fillRectangle(x1, base, x2 - x1, 2);
                if (on > 0 && on < 1) { g.fillRectangle(x0, top, 2, base - top + 2); g.fillRectangle(x1, top, 2, base - top + 2); }
            }
            g.setForeground(text);
            g.drawText(Math.round(on * 100) + " %, " + time(us * on) + " od " + time(us) + ", " + (p[0] >= 1000 ? number(p[0] / 1000) + " kHz" : number(p[0]) + " Hz"), LEFT, i * h + 3, true);
        }
    }
    private static String time(double us) { return us >= 1000 ? number(us / 1000) + " ms" : number(us) + " µs"; }
    private static String number(double x) { return String.valueOf(Math.round(x * 100) / 100.0).replaceAll("\\.0$", "").replace('.', ','); }

    /** Koliko dugo je signal isti oko ovog trenutka: "1 traje 500 ms". */
    private String measure(int i, int at, int first) {
        if (at < first) return null;
        float v = data[i][at];
        int a = at, b = at;
        while (a > first && same(data[i][a - 1], v)) a--;
        while (b < Simulacija.KEEP - 1 && same(data[i][b + 1], v)) b++;
        String cut = a == first || b == Simulacija.KEEP - 1 ? " bar " : " ";
        boolean pwm = v > 0.02 && v < 0.98 && b - a > 3;
        return NAME[i] + (pwm ? " = " + Math.round(v * 100) + " %," : v > 0.5 ? " = 1" : " = 0") + cut + (b - a + 1) + " ms";
    }
    private static boolean same(float a, float b) { return Math.abs(a - b) < 0.08 || b > 0.98 && a > 0.9 || b < 0.02 && a < 0.1; }

    @Override public Point computeSize(int w, int h, boolean changed) { return new Point(w == SWT.DEFAULT ? 200 : w, h == SWT.DEFAULT ? 210 : h); }
}
