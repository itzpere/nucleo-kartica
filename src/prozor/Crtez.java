package prozor;

import org.eclipse.swt.SWT;
import org.eclipse.swt.graphics.*;
import org.eclipse.swt.widgets.*;

/**
 * Crtez ploce. Mere su u jedinicama starog crteza (18 = 1 mm), izmerenim sa fotografije shielda.
 * Shield je u svom sistemu 640 x 1230 pa zarotiran -90 (x raste nagore, y nadesno); ST-LINK i USB su gore.
 * Pravi shield je visi: prazan deo i otpornici su izostavljeni, da u uskoj kartici ostane mesta za ostalo.
 * Vrednosti se pisu na ploci, pored onoga na sta se odnose.
 */
final class Crtez extends Canvas {
    static final int NONE = -1, KNOB = 10, BLUE = 11, BLACK = 12;       // ostalo su brojevi iz Shield-a: diode, SW1 i enkoder
    private static final int[][] LEDS = {{478, 0xd23a28, 0x7c130b, 0xff5a44, 0xff2a18}, {359, 0xcfc22a, 0x7d7206, 0xffee5a, 0xffcf10}, {240, 0x2f9f68, 0x0e5a34, 0x7dffb4, 0x1fff80}};
    private static final String MONO = SWT.getPlatform().equals("win32") ? "Consolas" : "Monospace";

    private static final int W = 1242, H = 764, TOP = 758, EDGE = 640, LAMP = 746, ENC = 256, NUC = 695;       // TOP: gde je x = 0; NUC: red sa LD2, B1 i RESET

    private Image board;
    private final Font font;
    private final Font[] big = new Font[4], small = new Font[4];       // od vece ka manjoj, uzima se prva koja staje
    private String[] info = {"", "", "", "", "", ""};
    private double scale = 1, ox, oy;
    private final double[] light = new double[4];
    private int angle;
    boolean pressed, blue, black;

    Crtez(Composite parent) {
        super(parent, SWT.DOUBLE_BUFFERED);
        font = new Font(getDisplay(), MONO, 30, SWT.NORMAL);
        FontData f = getDisplay().getSystemFont().getFontData()[0];
        for (int i = 0; i < 4; i++) { big[i] = new Font(getDisplay(), f.getName(), f.getHeight() + 1 - i, SWT.BOLD); small[i] = new Font(getDisplay(), f.getName(), Math.max(6, f.getHeight() - 1 - i), SWT.NORMAL); }
        addListener(SWT.Paint, e -> paint(e.gc));
        addListener(SWT.Resize, e -> { drop(); redraw(); });
        addListener(SWT.Dispose, e -> { drop(); font.dispose(); for (Font x : big) x.dispose(); for (Font x : small) x.dispose(); });
    }

    private void drop() { if (board != null) board.dispose(); board = null; }

    void light(double[] x) {
        boolean changed = false;
        for (int i = 0; i < 4; i++) { if (Math.abs(x[i] - light[i]) > 0.004 || (x[i] == 0) != (light[i] == 0)) { light[i] = x[i]; changed = true; } }
        if (changed) redraw();
    }
    /** Tekst za svaku diodu, SW1 i enkoder; deo posle prvog ", " ide sitnije, u drugi red. */
    boolean buttonShown = true;        // da li je stanje SW1 stalo na plocu
    void info(String[] x) { if (!java.util.Arrays.equals(x, info)) { info = x.clone(); redraw(); } }
    static int height(int width) { return width * H / W; }
    void turn(int n) { angle += n; redraw(); }

    @Override public Point computeSize(int w, int h, boolean changed) { int x = w == SWT.DEFAULT ? 420 : w; return new Point(x, h == SWT.DEFAULT ? height(x) : h); }

    /** Sta je na tacki prozora. */
    int hit(int px, int py) {
        double y = (px - ox) / scale - 6, x = TOP - (py - oy) / scale;
        if (x > 24 && x < 318 && y > 148 && y < 365) return KNOB;
        for (int i = 0; i < 3; i++) if (Math.abs(x - LEDS[i][0]) < 58 && y > LAMP - 58 && y < 1110) return i;
        if (y > 130 && y < 570 && x > 340 && x < 530) return x > 455 ? 4 : 5;
        if (Math.abs(x - NUC) < 42 && Math.abs(y - 475) < 60) return BLUE;
        if (Math.abs(x - NUC) < 42 && Math.abs(y - 762) < 60) return BLACK;
        return Math.abs(x - NUC) < 42 && Math.abs(y - 326) < 50 ? 3 : NONE;
    }

    // Crtanje

    private void paint(GC gc) {
        Rectangle r = getClientArea();
        if (r.width < 20 || r.height < 20) return;
        if (board == null) {
            scale = Math.min((double) r.width / W, (double) r.height / H); ox = (r.width - W * scale) / 2; oy = (r.height - H * scale) / 2;
            board = new Image(getDisplay(), r.width, r.height);
            GC g = new GC(board);
            g.setBackground(getBackground()); g.fillRectangle(r);
            base(g); board(g);
            g.setTransform(null); g.dispose();
        }
        gc.drawImage(board, 0, 0);
        base(gc);
        for (int i = 0; i < 3; i++) lamp(gc, LEDS[i][0], LAMP, 52, 100, LEDS[i][3], LEDS[i][4], light[i]);
        lamp(gc, NUC, 326, 0, 62, 0x7dffb4, 0x1fff80, light[3]);
        if (light[3] > 0) { gc.setAlpha((int) (255 * (0.25 + 0.75 * glow(light[3])))); fill(gc, 0x9dffc8); gc.fillRectangle(NUC - 18, 315, 36, 22); gc.setAlpha(255); }
        at(gc, 171, ENC, 90 + angle * 18, () -> {
            int k = pressed ? 55 : 60;
            disc(gc, 0, 0, k, pressed ? 0x8d9499 : 0xc3c9cd, 0x565d62, 3);
            fill(gc, 0x5a6166); gc.fillArc(-k, -k, 2 * k, 2 * k, 47, 86);
            line(gc, 0x2c3135, 7); gc.drawLine(0, 0, 0, -38);
        });
        button(gc, NUC, 475, blue ? 0x16398a : 0x2f63d0);
        button(gc, NUC, 762, black ? 0x000000 : 0x2a2a2a);
        gc.setTransform(null);
        for (int i = 0; i < 3; i++) write(gc, info[i], 822, LEDS[i][0], 288, 112);
        buttonShown = write(gc, info[4], 138, 500, 430, 88); write(gc, info[5], 138, 396, 430, 115);
    }

    /** Vrednost u pikselima, sistemskim slovima, da se cita i kad je ploca mala: levo od y, na sredini oko x. */
    private boolean write(GC gc, String s, int y, int x, int width, int height) {
        if (s.isEmpty()) return true;
        double w = width * scale, h = height * scale;
        gc.setFont(big[2]);
        boolean digit = Character.isDigit(s.charAt(s.length() - 1));       // "izlaz 0": cifra je vazna, ne sme u sitni red
        String[] both = s.contains(", ") || digit || gc.textExtent(s, SWT.DRAW_TRANSPARENT).x <= w ? s.split(", ", 2) : s.split(" ", 2);      // "nije podesen" u dva reda
        if (both.length > 1 && value(gc, both, y, x, w, h)) return true;
        String main = s.split(", ", 2)[0];        // nema mesta za sitni red
        return value(gc, new String[] {main}, y, x, w, h) || value(gc, new String[] {main.substring(main.lastIndexOf(' ') + 1)}, y, x, w, h);
    }
    private boolean value(GC gc, String[] t, int y, int x, double w, double h) {
        for (int i = 0; i < 4; i++) {
            gc.setFont(big[i]); Point a = gc.textExtent(t[0], SWT.DRAW_TRANSPARENT);
            gc.setFont(small[i]); Point b = t.length > 1 ? gc.textExtent(t[1], SWT.DRAW_TRANSPARENT) : new Point(0, 0);
            int gap = t.length > 1 ? 4 : 0;      // slova imaju prazno gore i dole, pa redovi mogu blize
            if (Math.max(a.x, b.x) > w || a.y + b.y - gap > h * 1.25) continue;
            int left = (int) (ox + (y + 6) * scale), top = (int) (oy + (TOP - x) * scale - (a.y + b.y - gap) / 2.0);
            line(gc, 0xffffff, 1); gc.setFont(big[i]); gc.drawText(t[0], left, top, SWT.DRAW_TRANSPARENT);
            if (t.length > 1) { line(gc, 0xd3ebdf, 1); gc.setFont(small[i]); gc.drawText(t[1], left, top + a.y - gap, SWT.DRAW_TRANSPARENT); }
            return true;
        }
        return false;
    }

    private static double glow(double d) { return Math.pow(d, 0.45); }      // oko vidi 10 % ispune mnogo jace od 10 %

    private void lamp(GC gc, int x, int y, int r, int halo, int core, int color, double d) {
        if (d <= 0) return;
        double p = glow(d);
        fill(gc, color);
        for (int i = 0; i < 14; i++) { int q = halo - i * (halo - r) / 16; gc.setAlpha(Math.max(1, (int) (24 * p))); gc.fillOval(x - q, y - q, 2 * q, 2 * q); }
        if (r > 0) {
            gc.setAlpha((int) (255 * (0.25 + 0.75 * p))); gc.fillOval(x - r, y - r, 2 * r, 2 * r);
            fill(gc, core); gc.setAlpha((int) (200 * p)); gc.fillOval(x - r * 3 / 4, y - r * 3 / 4, r * 3 / 2, r * 3 / 2);
            fill(gc, 0xffffff); gc.setAlpha((int) (110 * p)); for (int q = r / 2; q > 4; q -= 6) gc.fillOval(x - q, y - q, 2 * q, 2 * q);
        }
        gc.setAlpha(255);
    }

    private void base(GC gc) {
        gc.setAdvanced(true); gc.setAntialias(SWT.ON); gc.setTextAntialias(SWT.ON); gc.setInterpolation(SWT.HIGH);
        gc.setFont(font); gc.setLineCap(SWT.CAP_ROUND); gc.setLineJoin(SWT.JOIN_ROUND);
        Transform t = new Transform(getDisplay());
        t.translate((float) ox, (float) oy); t.scale((float) scale, (float) scale); t.translate(6, TOP); t.rotate(-90);
        gc.setTransform(t); t.dispose();
    }

    private void at(GC gc, double x, double y, double angle, Runnable r) {
        Transform old = new Transform(getDisplay()), t = new Transform(getDisplay());
        gc.getTransform(old); gc.getTransform(t);
        t.translate((float) x, (float) y); t.rotate((float) angle); gc.setTransform(t);
        r.run();
        gc.setTransform(old); old.dispose(); t.dispose();
    }

    private void fill(GC gc, int rgb) { Color c = new Color(getDisplay(), rgb >> 16, rgb >> 8 & 255, rgb & 255); gc.setBackground(c); c.dispose(); }
    private void line(GC gc, int rgb, int width) { Color c = new Color(getDisplay(), rgb >> 16, rgb >> 8 & 255, rgb & 255); gc.setForeground(c); c.dispose(); gc.setLineWidth(width); }
    private void disc(GC gc, int x, int y, int r, int rgb, int edge, int width) {
        fill(gc, rgb); gc.fillOval(x - r, y - r, 2 * r, 2 * r);
        if (width > 0) { line(gc, edge, width); gc.drawOval(x - r, y - r, 2 * r, 2 * r); }
    }
    private void box(GC gc, int x, int y, int w, int h, int round, int rgb) { fill(gc, rgb); gc.fillRoundRectangle(x, y, w, h, round, round); }
    private void button(GC gc, int x, int y, int rgb) { disc(gc, x, y, 26, rgb, 0x3a3f44, 2); gc.setAlpha(60); fill(gc, 0xffffff); gc.fillOval(x - 14, y - 16, 16, 14); gc.setAlpha(255); }

    /** Natpis visine size (u jedinicama crteza), po zelji rastegnut na duzinu. anchor 0 = pocetak, 1 = sredina. */
    private void text(GC gc, double x, double y, double angle, String s, double size, double length, int anchor, int rgb) {
        at(gc, x, y, angle, () -> {
            Point e = gc.textExtent(s, SWT.DRAW_TRANSPARENT);
            double k = size * 1.17 / e.y, kx = length > 0 ? length / e.x : k;
            Transform t = new Transform(getDisplay()); gc.getTransform(t); t.scale((float) kx, (float) k); gc.setTransform(t); t.dispose();
            line(gc, rgb, 1);
            gc.drawText(s, anchor == 1 ? -e.x / 2 : 0, (int) (-e.y * 0.79), SWT.DRAW_TRANSPARENT);
        });
    }
    private void silk(GC gc, double x, double y, String s, double length, double size) { text(gc, x, y, 90, s, size, length, 0, 0xeef7f0); }

    private void board(GC gc) {
        final int dark = 0x2b4c8c;
        box(gc, EDGE - 20, 70, 134, 1090, 20, 0xeef0f2);        // Nucleo viri iza shielda
        box(gc, EDGE + 58, 560, 60, 116, 6, 0xaeb4b8); line(gc, 0x767d82, 2); gc.drawRectangle(EDGE + 58, 560, 56, 116);
        for (int y : new int[] {437, 724}) { box(gc, NUC - 38, y, 76, 76, 12, 0xc9ced2); line(gc, 0x8d9499, 2); gc.drawRoundRectangle(NUC - 38, y, 76, 76, 12, 12); }
        box(gc, NUC - 18, 315, 36, 22, 6, 0x3c6b4c);
        text(gc, NUC - 10, 100, 90, "LD2 PA5", 30, 0, 0, dark); text(gc, NUC - 10, 372, 90, "B1", 30, 0, 0, dark);
        text(gc, EDGE + 26, 618, 90, "USB", 26, 0, 1, dark); text(gc, NUC - 10, 815, 90, "RESET", 30, 0, 0, dark); text(gc, NUC - 10, 955, 90, "F401RE", 30, 0, 0, dark);
        box(gc, 0, 0, EDGE, 1230, 8, 0x0c7a50); line(gc, 0x0a5f3f, 3); gc.drawRoundRectangle(1, 1, EDGE - 2, 1228, 8, 8);
        for (int y : new int[] {23, 1114}) {
            line(gc, 0xeef7f0, 3); gc.drawRectangle(12, y, 616, 90);
            for (int i = 0; i < 26; i++) { int x = 44 + 46 * (i % 13), q = y + (i < 13 ? 21 : 67); disc(gc, x, q, 14, 0xc9a94a, 0, 0); disc(gc, x, q, 8, 0xb9bdbf, 0, 0); disc(gc, x - 2, q - 2, 3, 0xf4f6f7, 0, 0); }
        }
        silk(gc, 580, 300, "Mechatronics exam board V1.0", 627, 34);
        line(gc, 0xeef7f0, 3); gc.drawRectangle(8, 130, 324, 435);
        silk(gc, 254, 380, "SW1 - PA6", 152, 25); silk(gc, 46, 380, "ENC A - PB4", 180, 25); silk(gc, 17, 380, "ENC B - PB5", 180, 25);
        gc.drawRectangle(181, 580, 357, 224); gc.drawLine(300, 580, 300, 804); gc.drawLine(419, 580, 419, 804);
        String[] names = {"PB10", "GREEN", "PA8", "YELLOW", "PA9", "RED"}; int[] xs = {188, 274, 307, 393, 426, 512};
        for (int i = 0; i < 6; i++) silk(gc, xs[i], 587, names[i], 0, 25);
        String[] t = {"TIM1 CH1 - PA8", "TIM1 CH2 - PA9", "TIM3 CH1 - PB4", "TIM3 CH2 - PB5"};
        for (int i = 0; i < 4; i++) silk(gc, i % 2 == 0 ? 105 : 60, i < 2 ? 590 : 860, t[i], 235, 26);
        for (int[] l : LEDS) { disc(gc, l[0], LAMP, 52, l[2], 0x0a3524, 3); disc(gc, l[0] - 5, LAMP - 5, 38, l[1], 0, 0); gc.setAlpha(115); disc(gc, l[0] - 16, LAMP - 18, 9, 0xffffff, 0, 0); gc.setAlpha(255); }
        for (int x : new int[] {24, 292}) for (int y : new int[] {192, 294}) box(gc, x, y, 26, 26, 16, 0xd5d9db);
        box(gc, 42, 148, 258, 217, 16, 0x959ca0); line(gc, 0x5d6468, 3); gc.drawRoundRectangle(42, 148, 258, 217, 16, 16);
        for (int x : new int[] {78, 204}) for (int y : new int[] {152, 348}) box(gc, x, y, 60, 13, 0, 0x4d5357);
        disc(gc, 171, ENC, 84, 0x9aa1a6, 0x737a7f, 4);
    }
}
