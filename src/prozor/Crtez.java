package prozor;

import org.eclipse.swt.SWT;
import org.eclipse.swt.graphics.*;
import org.eclipse.swt.widgets.*;

/**
 * Crtez ploce. Mere su u jedinicama starog crteza (18 = 1 mm), izmerenim sa fotografije shielda.
 * Shield je u svom sistemu 900 x 1230 pa zarotiran -90; ST-LINK i USB su gore.
 */
final class Crtez extends Canvas {
    static final int NONE = -1, KNOB = 10, BLUE = 11, BLACK = 12;       // ostalo su brojevi dioda iz Shield-a
    private static final int[][] LEDS = {{478, 0xd23a28, 0x7c130b, 0xff5a44, 0xff2a18}, {359, 0xcfc22a, 0x7d7206, 0xffee5a, 0xffcf10}, {240, 0x2f9f68, 0x0e5a34, 0x7dffb4, 0x1fff80}};
    private static final String MONO = SWT.getPlatform().equals("win32") ? "Consolas" : "Monospace";

    private Image board;
    private final Font font;
    private double scale = 1, ox, oy;
    private final double[] light = new double[4];
    private int angle;
    boolean pressed, blue, black;

    Crtez(Composite parent) {
        super(parent, SWT.DOUBLE_BUFFERED);
        font = new Font(getDisplay(), MONO, 30, SWT.NORMAL);
        addListener(SWT.Paint, e -> paint(e.gc));
        addListener(SWT.Resize, e -> { drop(); redraw(); });
        addListener(SWT.Dispose, e -> { drop(); font.dispose(); });
    }

    private void drop() { if (board != null) board.dispose(); board = null; }

    void light(double[] x) {
        boolean changed = false;
        for (int i = 0; i < 4; i++) { if (Math.abs(x[i] - light[i]) > 0.004 || (x[i] == 0) != (light[i] == 0)) { light[i] = x[i]; changed = true; } }
        if (changed) redraw();
    }
    void turn(int n) { angle += n; redraw(); }

    @Override public Point computeSize(int w, int h, boolean changed) { int x = w == SWT.DEFAULT ? 420 : w; return new Point(x, h == SWT.DEFAULT ? x * 1112 / 1242 : h); }

    /** Sta je na tacki prozora. */
    int hit(int px, int py) {
        double y = (px - ox) / scale - 6, x = 1106 - (py - oy) / scale;
        if (x > 24 && x < 318 && y > 218 && y < 435) return KNOB;
        for (int i = 0; i < 3; i++) if (Math.hypot(x - LEDS[i][0], y - 815) < 58) return i;
        if (Math.abs(x - 948) < 40 && Math.abs(y - 475) < 40) return BLUE;
        if (Math.abs(x - 948) < 40 && Math.abs(y - 762) < 40) return BLACK;
        return Math.hypot(x - 948, y - 326) < 34 ? 3 : NONE;
    }

    // Crtanje

    private void paint(GC gc) {
        Rectangle r = getClientArea();
        if (r.width < 20 || r.height < 20) return;
        if (board == null) {
            scale = Math.min(r.width / 1242.0, r.height / 1112.0); ox = (r.width - 1242 * scale) / 2; oy = (r.height - 1112 * scale) / 2;
            board = new Image(getDisplay(), r.width, r.height);
            GC g = new GC(board);
            g.setBackground(getBackground()); g.fillRectangle(r);
            base(g); board(g);
            g.setTransform(null); g.dispose();
        }
        gc.drawImage(board, 0, 0);
        base(gc);
        for (int i = 0; i < 3; i++) lamp(gc, LEDS[i][0], 815, 52, 112, LEDS[i][3], LEDS[i][4], light[i]);
        lamp(gc, 948, 326, 0, 62, 0x7dffb4, 0x1fff80, light[3]);
        if (light[3] > 0) { gc.setAlpha((int) (255 * (0.25 + 0.75 * glow(light[3])))); fill(gc, 0x9dffc8); gc.fillRectangle(930, 315, 36, 22); gc.setAlpha(255); }
        at(gc, 171, 326, 90 + angle * 18, () -> {
            int k = pressed ? 55 : 60;
            disc(gc, 0, 0, k, pressed ? 0x8d9499 : 0xc3c9cd, 0x565d62, 3);
            fill(gc, 0x5a6166); gc.fillArc(-k, -k, 2 * k, 2 * k, 47, 86);
            line(gc, 0x2c3135, 7); gc.drawLine(0, 0, 0, -38);
        });
        button(gc, 948, 475, blue ? 0x16398a : 0x2f63d0);
        button(gc, 948, 762, black ? 0x000000 : 0x2a2a2a);
        gc.setTransform(null);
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
        t.translate((float) ox, (float) oy); t.scale((float) scale, (float) scale); t.translate(6, 1106); t.rotate(-90);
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
    private void mid(GC gc, double x, double y, String s) { text(gc, x, y, 0, s, 23, 0, 1, 0xeef7f0); }

    private void resistor(GC gc, int x, int y, int angle, boolean ten) {
        int[] bands = {0x6b3a1e, 0x17130f, ten ? 0xf08a1c : 0xc0202a, 0xb8923c};
        at(gc, x, y, angle, () -> {
            line(gc, 0xc4c9cc, 6); gc.drawLine(-70, 0, 70, 0);
            disc(gc, -70, 0, 10, 0xd5d9db, 0, 0); disc(gc, 70, 0, 10, 0xd5d9db, 0, 0);
            box(gc, -50, -18, 28, 36, 16, 0xd9bf82); box(gc, 22, -18, 28, 36, 16, 0xd9bf82); box(gc, -40, -14, 80, 28, 6, 0xd9bf82);
            for (int i = 0; i < 4; i++) { int h = i % 3 == 0 ? 34 : 26; fill(gc, bands[i]); gc.fillRectangle(new int[] {-41, -16, 4, 30}[i], -h / 2, 11, h); }
        });
    }

    private void board(GC gc) {
        final int dark = 0x2b4c8c, chip = 0x1d1f22;
        at(gc, 900, 1230, 180, () -> {      // Nucleo viri iza shielda
            box(gc, -204, 70, 230, 1090, 20, 0xeef0f2);
            box(gc, -190, 150, 62, 62, 0, chip); box(gc, -104, 236, 40, 52, 0, chip);
            for (int i = 0; i < 18; i++) box(gc, -184 + i % 3 * 30, 318 + i / 3 * 20, 18, 10, 0, 0xa9793f);
            box(gc, -190, 540, 112, 112, 0, 0x24272b); disc(gc, -174, 556, 5, 0x6a6f75, 0, 0);
            box(gc, -190, 690, 58, 120, 56, 0x9aa1a5); line(gc, 0x767d82, 3); gc.drawRoundRectangle(-190, 690, 58, 120, 56, 56);
            box(gc, -196, 1000, 150, 30, 0, 0x17181a); for (int i = 0; i < 5; i++) disc(gc, -181 + 30 * i, 1015, 6, 0xd5d9db, 0, 0);
            box(gc, -204, 560, 12, 110, 4, 0xaeb4b8); line(gc, 0x767d82, 2); gc.drawRectangle(-204, 560, 12, 110);
            for (int y : new int[] {430, 717}) { box(gc, -86, y, 76, 76, 12, 0xc9ced2); line(gc, 0x8d9499, 2); gc.drawRoundRectangle(-86, y, 76, 76, 12, 12); }
            box(gc, -66, 893, 36, 22, 6, 0x3c6b4c);
            text(gc, -162, 985, -90, "NUCLEO-F401RE", 19, 0, 0, dark); text(gc, -162, 500, -90, "USB", 19, 0, 1, dark);
            text(gc, -98, 468, -90, "RESET", 19, 0, 1, dark); text(gc, -98, 755, -90, "B1", 19, 0, 1, dark); text(gc, -80, 904, -90, "LD2", 19, 0, 1, dark);
        });
        box(gc, 0, 0, 900, 1230, 8, 0x0c7a50); line(gc, 0x0a5f3f, 3); gc.drawRoundRectangle(1, 1, 898, 1228, 8, 8);
        line(gc, 0x2f9468, 3);
        for (int[] p : new int[][] {{305, 280, 362, 280, 362, 458, 587, 678, 587, 1114}, {42, 435, 42, 941, 60, 975}, {134, 435, 134, 941, 160, 975}, {240, 867, 275, 938, 313, 938}, {478, 867, 445, 938, 405, 938},
            {313, 1075, 313, 1114}, {358, 1075, 358, 1114}, {405, 1075, 405, 1114}}) gc.drawPolyline(p);
        for (int y : new int[] {23, 1114}) {
            line(gc, 0xeef7f0, 3); gc.drawRectangle(12, y, 873, 90);
            for (int i = 0; i < 38; i++) { int x = 35 + 46 * (i % 19), q = y + (i < 19 ? 21 : 67); disc(gc, x, q, 14, 0xc9a94a, 0, 0); disc(gc, x, q, 8, 0xb9bdbf, 0, 0); disc(gc, x - 2, q - 2, 3, 0xf4f6f7, 0, 0); }
        }
        line(gc, 0xeef7f0, 3); gc.drawRectangle(8, 200, 324, 435);
        silk(gc, 254, 450, "SW1 - PA6", 152, 23); silk(gc, 46, 450, "ENC A - PB4", 180, 23); silk(gc, 17, 450, "ENC B - PB5", 180, 23);
        resistor(gc, 431, 279, 0, true); mid(gc, 431, 322, "R6");
        line(gc, 0xeef7f0, 3); gc.drawRectangle(181, 649, 357, 224); gc.drawLine(300, 649, 300, 873); gc.drawLine(419, 649, 419, 873);
        String[] names = {"PA3", "GREEN", "PA8", "YELLOW", "PA9", "RED"}; int[] xs = {188, 278, 307, 397, 426, 516};
        for (int i = 0; i < 6; i++) silk(gc, xs[i], 656, names[i], 0, 23);
        for (int i = 0; i < 3; i++) { silk(gc, 232 + 119 * i, 722, "D" + (3 - i), 0, 23); silk(gc, new int[] {305, 350, 397}[i], 884, "R" + (3 - i), 0, 23); resistor(gc, new int[] {313, 358, 405}[i], 1006, -90, false); }
        mid(gc, 104, 958, "R5"); resistor(gc, 104, 983, 0, true); resistor(gc, 104, 1028, 0, true); mid(gc, 104, 1070, "R4");
        silk(gc, 850, 314, "Mechatronics exam board V1.0", 627, 36);
        String[] t = {"TIM1 CH1 - PA8", "TIM1 CH2 - PA9", "TIM3 CH1 - PB4", "TIM3 CH2 - PB5"};
        for (int i = 0; i < 4; i++) silk(gc, 817 - 30 * i, 713, t[i], 228, 23);
        for (int[] l : LEDS) { disc(gc, l[0], 815, 52, l[2], 0x0a3524, 3); disc(gc, l[0] - 5, 810, 38, l[1], 0, 0); gc.setAlpha(115); disc(gc, l[0] - 16, 797, 9, 0xffffff, 0, 0); gc.setAlpha(255); }
        for (int x : new int[] {24, 292}) for (int y : new int[] {262, 364}) box(gc, x, y, 26, 26, 16, 0xd5d9db);
        box(gc, 42, 218, 258, 217, 16, 0x959ca0); line(gc, 0x5d6468, 3); gc.drawRoundRectangle(42, 218, 258, 217, 16, 16);
        for (int x : new int[] {78, 204}) for (int y : new int[] {222, 418}) box(gc, x, y, 60, 13, 0, 0x4d5357);
        disc(gc, 171, 326, 84, 0x9aa1a6, 0x737a7f, 4);
    }
}
