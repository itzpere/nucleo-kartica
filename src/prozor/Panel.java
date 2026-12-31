package prozor;

import java.util.List;
import java.util.function.BiConsumer;
import org.eclipse.swt.SWT;
import org.eclipse.swt.custom.ScrolledComposite;
import org.eclipse.swt.graphics.*;
import org.eclipse.swt.layout.*;
import org.eclipse.swt.widgets.*;
import ploca.*;

/** Cela kartica: ploca, stanje, terminal. Ne zna za CubeIDE, pa moze da se otvori i u obicnom prozoru. */
public final class Panel extends Composite {
    private static final String[] NAMES = {"Crvena PA9", "Žuta PA8", "Zelena PB10", "LD2 PA5", "Taster SW1", "Enkoder", "UART"};
    private static final int FRAME = 33, SIDE = 380;

    private final Simulacija sim;
    private final Crtez board;
    private final ScrolledComposite scroll;     // da se u niskoj kartici nista ne odsece
    private final Composite side;
    private final Label status, warnings;
    private final Link place;
    private final Grafik graph;
    private final Table variables;
    /** Otvara red u editoru; postavlja ga CubeIDE deo. */
    public BiConsumer<String, Integer> open;
    private String shownPlace = "";
    private final Label[] values = new Label[7];
    private final Text out;
    private Simulacija.Stanje last;
    private boolean pressed;
    private int down = Crtez.NONE, over = Crtez.NONE, frames;
    private double wheel;

    public Panel(Composite parent, Simulacija sim) {
        super(parent, SWT.NONE);
        this.sim = sim;
        GridLayout g = new GridLayout(1, false);
        g.marginWidth = g.marginHeight = 6;
        setLayout(g);
        board = new Crtez(this);
        scroll = new ScrolledComposite(this, SWT.V_SCROLL);
        side = new Composite(scroll, SWT.NONE);
        scroll.setContent(side); scroll.setExpandHorizontal(true); scroll.setExpandVertical(true); scroll.getVerticalBar().setIncrement(20);
        scroll.addListener(SWT.Resize, e -> fit());
        GridLayout sg = new GridLayout(1, false); sg.marginWidth = sg.marginHeight = 0; side.setLayout(sg);

        status = new Label(side, SWT.WRAP); status.setLayoutData(wide());
        place = new Link(side, SWT.WRAP); place.setLayoutData(hidden(wide())); place.setVisible(false);
        place.addListener(SWT.Selection, e -> { if (last != null && last.file != null && open != null) open.accept(last.file, last.line); });
        warnings = new Label(side, SWT.WRAP); warnings.setLayoutData(hidden(wide())); warnings.setVisible(false);
        Composite row = new Composite(side, SWT.NONE); row.setLayoutData(wide());     // prelama se kad je kartica uska
        RowLayout rl = new RowLayout(); rl.marginLeft = rl.marginRight = rl.marginTop = rl.marginBottom = 0; rl.center = true; row.setLayout(rl);
        push(row, "RESET", "Crni taster na Nucleo ploči", () -> sim.reset());
        push(row, "◀", "Enkoder jedan zub ulevo (strelica ili točkić miša)", () -> turn(-1));
        Button sw = push(row, "SW1", "Taster SW1 (PA6), drži pritisnuto (ili razmak)", () -> { });
        sw.addListener(SWT.MouseDown, e -> press(true)); sw.addListener(SWT.MouseUp, e -> press(false));
        push(row, "▶", "Enkoder jedan zub udesno (strelica ili točkić miša)", () -> turn(1));
        Combo bounce = new Combo(row, SWT.READ_ONLY); bounce.setItems("bez poskakivanja", "poskakuje", "loš kontakt"); bounce.select(1);
        bounce.setToolTipText("Kako se ponašaju kontakti tastera i enkodera");
        bounce.addListener(SWT.Selection, e -> sim.bounce(bounce.getSelectionIndex()));

        Button showGraph = new Button(row, SWT.TOGGLE), showVariables = new Button(row, SWT.TOGGLE);
        showGraph.setText("Grafik"); showGraph.setToolTipText("Signali kroz vreme, sa merenjem trajanja");
        showVariables.setText("Promenljive"); showVariables.setToolTipText("Vrednosti globalnih i static promenljivih dok program radi");

        Composite scope = new Composite(side, SWT.NONE); GridLayout sl = new GridLayout(3, false); sl.marginWidth = sl.marginHeight = 0; scope.setLayout(sl); scope.setLayoutData(hidden(wide())); scope.setVisible(false);
        Combo span = new Combo(scope, SWT.READ_ONLY); span.setItems("200 ms", "500 ms", "1 s", "2 s", "5 s", "10 s"); span.select(3); span.setToolTipText("Koliko vremena se vidi");
        Button freeze = new Button(scope, SWT.TOGGLE); freeze.setText("Zamrzni");
        Label hint = new Label(scope, SWT.NONE); hint.setText("prevuci da izmeriš"); hint.setLayoutData(wide());
        graph = new Grafik(scope, sim); GridData gd = new GridData(SWT.FILL, SWT.TOP, true, false, 3, 1); gd.heightHint = 210; graph.setLayoutData(gd);
        span.addListener(SWT.Selection, e -> graph.span(new int[] {200, 500, 1000, 2000, 5000, 10000}[span.getSelectionIndex()]));
        freeze.addListener(SWT.Selection, e -> graph.freeze(freeze.getSelection()));
        showGraph.addListener(SWT.Selection, e -> show(scope, showGraph.getSelection()));

        variables = new Table(side, SWT.BORDER | SWT.FULL_SELECTION); GridData vd = hidden(wide()); vd.heightHint = 150; variables.setLayoutData(vd); variables.setVisible(false);
        variables.setHeaderVisible(true); variables.setLinesVisible(true);
        for (String t : new String[] {"Promenljiva", "Vrednost", "Fajl"}) { TableColumn c = new TableColumn(variables, SWT.LEFT); c.setText(t); c.setWidth(t.equals("Fajl") ? 70 : 120); }
        showVariables.addListener(SWT.Selection, e -> show(variables, showVariables.getSelection()));

        Composite table = row(side, 2);
        table.setLayoutData(wide());
        for (int i : new int[] {2, 1, 0, 3, 4, 5}) line(table, i);
        Composite uart = row(side, 4);
        uart.setLayoutData(wide());
        line(uart, Shield.UART);
        Combo baud = new Combo(uart, SWT.READ_ONLY); baud.setItems("9600", "19200", "38400", "57600", "115200"); baud.select(4);
        baud.setToolTipText("Brzina terminala");
        baud.addListener(SWT.Selection, e -> sim.terminal(Integer.parseInt(baud.getText())));
        out = new Text(side, SWT.MULTI | SWT.READ_ONLY | SWT.V_SCROLL | SWT.WRAP | SWT.BORDER);
        GridData big = new GridData(SWT.FILL, SWT.FILL, true, true); big.minimumHeight = 48; big.heightHint = 60; big.widthHint = 200; out.setLayoutData(big);
        push(uart, "Obriši", "Obriši primljeni tekst", () -> out.setText(""));
        Composite entry = row(side, 3); entry.setLayoutData(wide());
        Text input = new Text(entry, SWT.BORDER | SWT.SINGLE); input.setLayoutData(wide()); input.setMessage("Tekst za UART");
        Button lf = new Button(entry, SWT.CHECK); lf.setText("\\n"); lf.setToolTipText("Dodaj kraj reda. RealTerm ga sam ne dodaje.");
        Runnable send = () -> { if (!input.getText().isEmpty() || lf.getSelection()) sim.send(input.getText() + (lf.getSelection() ? "\n" : "")); input.selectAll(); };
        push(entry, "Pošalji", null, send);
        input.addListener(SWT.DefaultSelection, e -> send.run());

        board.addListener(SWT.MouseDown, e -> { if (e.button == 1) { board.setFocus(); down(board.hit(e.x, e.y)); } });
        board.addListener(SWT.MouseUp, e -> { if (e.button == 1) up(board.hit(e.x, e.y)); });
        board.addListener(SWT.MouseMove, e -> {
            int h = board.hit(e.x, e.y);
            if (h == over) return;
            over = h;
            board.setCursor(h == Crtez.NONE ? null : getDisplay().getSystemCursor(SWT.CURSOR_HAND));
            board.setToolTipText(h == Crtez.NONE ? null : h == Crtez.KNOB ? "Točkić okreće enkoder, klik je SW1" : h == Crtez.BLUE ? "Plavi taster B1 (PC13)" : h == Crtez.BLACK ? "RESET ploče" : NAMES[h] + ": zašto ne radi?");
        });
        board.addListener(SWT.MouseVerticalWheel, e -> { e.doit = false; wheel += e.count / 3.0; int n = (int) wheel; if (n != 0) { wheel -= n; turn(n); } });
        board.addListener(SWT.KeyDown, e -> { if (e.keyCode == SWT.ARROW_RIGHT) turn(1); else if (e.keyCode == SWT.ARROW_LEFT) turn(-1); else if (e.character == ' ') press(true); });
        board.addListener(SWT.KeyUp, e -> { if (e.character == ' ') press(false); });
        board.addListener(SWT.FocusOut, e -> up(Crtez.NONE));
        board.addListener(SWT.Traverse, e -> { if (e.detail == SWT.TRAVERSE_ARROW_NEXT || e.detail == SWT.TRAVERSE_ARROW_PREVIOUS) e.doit = false; });
        addListener(SWT.Resize, e -> arrange());
        arrange();
        tick();
    }

    private static GridData hidden(GridData g) { g.exclude = true; return g; }
    private void show(Control c, boolean on) { ((GridData) c.getLayoutData()).exclude = !on; c.setVisible(on); side.layout(true, true); fit(); }

    private void variables() {
        List<String[]> l = sim.variables();
        if (l.isEmpty()) l.add(new String[] {"(nema ih)", "", ""});
        while (variables.getItemCount() > l.size()) variables.remove(variables.getItemCount() - 1);
        for (int i = 0; i < l.size(); i++) {
            TableItem t = i < variables.getItemCount() ? variables.getItem(i) : new TableItem(variables, SWT.NONE);
            for (int k = 0; k < 3; k++) if (!t.getText(k).equals(l.get(i)[k])) t.setText(k, l.get(i)[k]);
        }
    }

    private static GridData wide() { return new GridData(SWT.FILL, SWT.CENTER, true, false); }
    private static Composite row(Composite parent, int columns) {
        Composite c = new Composite(parent, SWT.NONE);
        GridLayout g = new GridLayout(columns, false); g.marginWidth = g.marginHeight = 0; g.verticalSpacing = 3; c.setLayout(g);
        return c;
    }
    private static Button push(Composite parent, String text, String tip, Runnable r) {
        Button b = new Button(parent, SWT.PUSH); b.setText(text); b.setToolTipText(tip); b.addListener(SWT.Selection, e -> r.run());
        return b;
    }
    private void line(Composite parent, int what) {
        Link n = new Link(parent, SWT.NONE); n.setText("<a>" + NAMES[what] + "</a>"); n.setToolTipText("Zašto ne radi?"); n.addListener(SWT.Selection, e -> why(what));
        values[what] = new Label(parent, SWT.NONE); values[what].setLayoutData(wide());
    }

    /** Usko: ploca gore, ostalo ispod. Siroko: jedno pored drugog. */
    private void arrange() {
        Rectangle r = getClientArea();
        boolean two = r.width > 760 && r.width > r.height;
        ((GridLayout) getLayout()).numColumns = two ? 2 : 1;
        int w = two ? r.width - SIDE - 18 : r.width - 12, h = Math.min(w * 1112 / 1242, two ? r.height - 12 : Math.max(160, r.height - 250));
        GridData b = two ? new GridData(SWT.FILL, SWT.FILL, true, true) : new GridData(SWT.FILL, SWT.TOP, true, false);
        if (!two) b.heightHint = Math.max(100, h);
        b.widthHint = 100;
        board.setLayoutData(b);
        GridData s = new GridData(SWT.FILL, SWT.FILL, !two, true); s.widthHint = two ? SIDE : 100; scroll.setLayoutData(s);
        layout(true, true);
        fit();
    }

    private void fit() { int w = scroll.getClientArea().width; if (w > 0) scroll.setMinHeight(side.computeSize(w, SWT.DEFAULT).y); }

    private void turn(int n) { sim.turn(n); board.turn(n); }
    private void press(boolean on) { if (on == pressed) return; pressed = on; board.pressed = on; board.redraw(); sim.press(on); }

    private void down(int what) {
        down = what;
        if (what == Crtez.KNOB) press(true);
        if (what == Crtez.BLUE) { sim.blue(true); board.blue = true; }
        if (what == Crtez.BLACK) board.black = true;
        board.redraw();
    }
    private void up(int what) {
        int was = down;
        down = Crtez.NONE;
        press(false);
        if (was == Crtez.BLUE) sim.blue(false);
        if (was == Crtez.BLACK && what == was) sim.reset();
        board.blue = board.black = false; board.redraw();
        if (was >= 0 && was <= Shield.LD2 && was == what) why(was);
    }

    private void why(int what) {
        StringBuilder s = new StringBuilder();
        boolean ok = true;
        List<Shield.Check> l = sim.why(what);
        for (Shield.Check c : l) { s.append(c.ok ? "✓  " : ok ? "✗  " : "    ").append(c.text).append(c.ok || !ok ? "\n" : "   ← prvo ovo\n"); ok &= c.ok; }
        MessageBox m = new MessageBox(getShell(), SWT.OK | (ok ? SWT.ICON_INFORMATION : SWT.ICON_WARNING));
        m.setText(NAMES[what]);
        m.setMessage(l.isEmpty() ? "Program nije pokrenut." : (ok ? "Sve je podešeno kako treba.\n\n" : "") + s);
        m.open();
    }

    private void tick() {
        if (isDisposed()) return;
        getDisplay().timerExec(FRAME, this::tick);
        if (frames++ % 15 == 0) sim.reloadIfBuilt();
        Simulacija.Stanje s = sim.read(last);
        last = s;
        if (!s.text.isEmpty()) { if (out.getCharCount() > 20000) out.setText(""); out.append(s.text); }
        if (!isVisible()) return;
        board.light(s.light);
        if (frames % 3 != 0) return;        // tekst deset puta u sekundi
        if (graph.isVisible()) graph.refresh(false);
        if (variables.isVisible()) variables();
        boolean runs = s.program != null && s.problem == null;
        set(status, s.program == null ? "Klikni zeleni ▶ na vrhu ove kartice da pokreneš projekat koji ti je otvoren." : s.problem != null ? s.problem
            : s.halted ? "⏸ " + name(s) + ": zaustavljen u Debug-u" : name(s) + (s.debugging ? " (Debug)" : "") + " radi " + (int) s.seconds + " s, takt " + s.clock / 1000000 + " MHz");
        String at = s.place == null || !s.debugging && s.problem == null ? "" : s.file == null || open == null ? s.place : "<a>" + s.place + "</a>";
        if (!at.equals(shownPlace)) { shownPlace = at; place.setText(at); show(place, !at.isEmpty()); }
        for (int i = 0; i < 4; i++) set(values[i], runs ? s.led[i] : "");
        set(values[4], runs ? "PA6 = " + (s.button ? 1 : 0) : "");
        int c = s.top == 65535 && s.count > 32767 ? s.count - 65536 : s.count;
        set(values[5], !runs ? "" : (s.encoderOn ? "TIM3 CNT = " + s.count + (c != s.count ? " (" + c + ")" : "") + ", ARR = " + s.top : "TIM3 nije pokrenut") + "   A=" + (s.a ? 1 : 0) + " B=" + (s.b ? 1 : 0));
        set(values[6], !runs ? "" : s.baud == 0 ? "nije podešen" : s.baud + " bps");
        set(warnings, runs ? s.warnings.isEmpty() ? "" : "⚠ " + String.join("\n⚠ ", s.warnings) : "");
    }
    private static String name(Simulacija.Stanje s) { String n = s.program.getName(); return n.endsWith(".elf") ? n.substring(0, n.length() - 4) : n; }

    private void set(Label l, String s) {
        if (l.getText().equals(s)) return;
        boolean lines = (l == status || l == warnings) && l.getText().length() / 30 != s.length() / 30 || l.getText().isEmpty() != s.isEmpty();
        l.setText(s);
        if (l == warnings) ((GridData) l.getLayoutData()).exclude = s.isEmpty();
        if (l == warnings) l.setVisible(!s.isEmpty());
        if (lines) { side.layout(true, true); fit(); }
    }

    @Override public boolean setFocus() { return board.setFocus(); }
}
