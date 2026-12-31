package prozor;

import java.util.List;
import java.util.function.BiConsumer;
import org.eclipse.swt.SWT;
import org.eclipse.swt.custom.*;
import org.eclipse.swt.graphics.*;
import org.eclipse.swt.layout.*;
import org.eclipse.swt.widgets.*;
import ploca.*;

/** Cela kartica: ploca, stanje, terminal. Ne zna za CubeIDE, pa moze da se otvori i u obicnom prozoru. */
public final class Panel extends Composite {
    private static final String[] NAMES = {"Crvena PA9", "Žuta PA8", "Zelena PB10", "LD2 PA5", "Taster SW1", "Enkoder", "UART"};
    private static final int FRAME = 33, SIDE = 380;
    private static final String[] BOUNCE = {"Bez poskakivanja", "Poskakuju", "Loš kontakt"};
    private static final int[] BAUD = {9600, 19200, 38400, 57600, 115200}, SPAN = {0, 200, 500, 1000, 2000, 5000, 10000};

    private final Simulacija sim;
    private final Link status;
    private final Label warnings, uart;
    private final Crtez board;
    private final Composite side;               // dugmad i tabovi: ispod ploce, a u sirokoj kartici pored nje
    private final CTabFolder tabs;
    private final Grafik graph;
    private final Table variables;
    private final Text out;
    /** Otvara red u editoru; postavlja ga CubeIDE deo. */
    public BiConsumer<String, Integer> open;
    private String shown = "", said = "";
    private Simulacija.Stanje last;
    private boolean pressed;
    private int down = Crtez.NONE, over = Crtez.NONE, frames;
    private double wheel;

    /** Poskakivanje, brzina UART-a i otvoren tab: pamte se izmedju pokretanja CubeIDE-a. */
    private final int[] keep = {1, 4, 0};
    private final java.util.function.Consumer<String> save;

    public Panel(Composite parent, Simulacija sim) { this(parent, sim, "", x -> { }); }
    public Panel(Composite parent, Simulacija sim, String saved, java.util.function.Consumer<String> save) {
        super(parent, SWT.NONE);
        this.sim = sim; this.save = save;
        if (saved.matches("[0-2],[0-4],[0-2]")) for (int i = 0; i < 3; i++) keep[i] = saved.charAt(2 * i) - '0';
        sim.bounce(keep[0]); sim.terminal(BAUD[keep[1]]);
        GridLayout g = new GridLayout(1, false);
        g.marginWidth = g.marginHeight = 6;
        setLayout(g);
        status = new Link(this, SWT.WRAP); status.setLayoutData(wide());
        status.addListener(SWT.Selection, e -> { if (last != null && last.file != null && open != null) open.accept(last.file, last.line); });
        warnings = new Label(this, SWT.WRAP); warnings.setLayoutData(wide()); ((GridData) warnings.getLayoutData()).exclude = true; warnings.setVisible(false);
        board = new Crtez(this);
        side = row(this, 1);
        buttons(row(side, 5));

        tabs = new CTabFolder(side, SWT.BORDER | SWT.FLAT); tabs.setLayoutData(new GridData(SWT.FILL, SWT.FILL, true, true));
        Composite serial = tab("UART", 1);
        Composite top = row(serial, 3); top.setLayoutData(wide());
        Link why = new Link(top, SWT.NONE); why.setText("<a>UART</a>"); why.setToolTipText("Zašto ne radi?"); why.addListener(SWT.Selection, e -> why(Shield.UART));
        uart = new Label(top, SWT.NONE); uart.setLayoutData(wide());
        out = new Text(serial, SWT.MULTI | SWT.READ_ONLY | SWT.V_SCROLL | SWT.WRAP | SWT.BORDER);
        GridData big = new GridData(SWT.FILL, SWT.FILL, true, true); big.widthHint = big.heightHint = 40; out.setLayoutData(big);
        push(top, "Obriši", "Obriši primljeni tekst", () -> out.setText(""));
        Composite entry = row(serial, 3); entry.setLayoutData(wide());
        Text input = new Text(entry, SWT.BORDER | SWT.SINGLE); GridData id = wide(); id.widthHint = 60; input.setLayoutData(id); input.setMessage("Tekst za UART");
        Button lf = new Button(entry, SWT.CHECK); lf.setText("\\n"); lf.setToolTipText("Dodaj kraj reda. RealTerm ga sam ne dodaje.");
        Runnable send = () -> { if (!input.getText().isEmpty() || lf.getSelection()) sim.send(input.getText() + (lf.getSelection() ? "\n" : "")); input.selectAll(); };
        push(entry, "Pošalji", null, send);
        input.addListener(SWT.DefaultSelection, e -> send.run());

        Composite scope = tab("Grafik", 3);
        Combo span = new Combo(scope, SWT.READ_ONLY); span.setItems("PWM perioda", "200 ms", "500 ms", "1 s", "2 s", "5 s", "10 s"); span.select(4); span.setToolTipText("Koliko vremena se vidi");
        Button freeze = new Button(scope, SWT.TOGGLE); freeze.setText("Zamrzni");
        Label hint = new Label(scope, SWT.NONE); hint.setText("prevuci i meri"); hint.setLayoutData(wide());
        graph = new Grafik(scope, sim); GridData gd = new GridData(SWT.FILL, SWT.FILL, true, true, 3, 1); gd.heightHint = 40; graph.setLayoutData(gd);
        span.addListener(SWT.Selection, e -> { graph.span(SPAN[span.getSelectionIndex()]); hint.setVisible(span.getSelectionIndex() > 0); });
        freeze.addListener(SWT.Selection, e -> graph.freeze(freeze.getSelection()));

        Composite watch = tab("Promenljive", 1);
        variables = new Table(watch, SWT.FULL_SELECTION); GridData vd = new GridData(SWT.FILL, SWT.FILL, true, true); vd.widthHint = vd.heightHint = 40; variables.setLayoutData(vd);
        variables.setHeaderVisible(true); variables.setLinesVisible(true);
        for (String t : new String[] {"Promenljiva", "Vrednost", "Fajl"}) { TableColumn c = new TableColumn(variables, SWT.LEFT); c.setText(t); }
        variables.addListener(SWT.Resize, e -> { int w = variables.getClientArea().width; for (int i = 0; i < 3; i++) variables.getColumn(i).setWidth(w * new int[] {45, 30, 25}[i] / 100); });
        tabs.setSelection(keep[2]);
        tabs.addListener(SWT.Selection, e -> { if (tabs.getSelectionIndex() == 0) tabs.getItem(0).setText("UART"); keep(2, tabs.getSelectionIndex()); arrange(); });        // grafiku treba vise visine

        mouse();
        addListener(SWT.Resize, e -> arrange());
        arrange();
        tick();
    }

    private void keep(int what, int value) { keep[what] = value; save.accept(keep[0] + "," + keep[1] + "," + keep[2]); }

    private Button sw;
    private void buttons(Composite row) {
        row.setLayoutData(wide());
        push(row, "◀", "Enkoder jedan zub ulevo (strelica ili točkić miša)", () -> turn(-1));
        sw = push(row, "SW1", "Taster SW1 (PA6), drži pritisnuto (ili razmak)", () -> { });
        sw.addListener(SWT.MouseDown, e -> press(true)); sw.addListener(SWT.MouseUp, e -> press(false));
        push(row, "▶", "Enkoder jedan zub udesno (strelica ili točkić miša)", () -> turn(1));
        push(row, "RESET", "Crni taster na Nucleo ploči", () -> sim.reset()).setLayoutData(new GridData(SWT.RIGHT, SWT.CENTER, true, false));
        Menu m = new Menu(this);
        choice(m, "Kontakti tastera i enkodera", BOUNCE, keep[0], i -> { sim.bounce(i); keep(0, i); });
        String[] bauds = new String[BAUD.length]; for (int i = 0; i < BAUD.length; i++) bauds[i] = String.valueOf(BAUD[i]);
        choice(m, "Brzina UART terminala", bauds, keep[1], i -> { sim.terminal(BAUD[i]); keep(1, i); });
        Menu help = sub(m, "Zašto ne radi?");
        for (int i = 0; i < NAMES.length; i++) { int what = i; MenuItem x = new MenuItem(help, SWT.PUSH); x.setText(NAMES[i]); x.addListener(SWT.Selection, e -> why(what)); }
        Button gear = push(row, "⚙", "Podešavanja: poskakivanje, brzina UART-a, zašto ne radi", () -> { });
        gear.addListener(SWT.Selection, e -> { m.setLocation(gear.toDisplay(0, gear.getSize().y)); m.setVisible(true); });
    }
    private Menu sub(Menu m, String name) { MenuItem x = new MenuItem(m, SWT.CASCADE); x.setText(name); Menu s = new Menu(m); x.setMenu(s); return s; }
    private void choice(Menu m, String name, String[] items, int on, java.util.function.IntConsumer pick) {
        Menu s = sub(m, name);
        for (int i = 0; i < items.length; i++) { int k = i; MenuItem x = new MenuItem(s, SWT.RADIO); x.setText(items[i]); x.setSelection(i == on); x.addListener(SWT.Selection, e -> { if (x.getSelection()) pick.accept(k); }); }
    }
    private Composite tab(String name, int columns) {
        Composite c = new Composite(tabs, SWT.NONE); GridLayout l = new GridLayout(columns, false); l.marginWidth = l.marginHeight = 3; l.verticalSpacing = 3; c.setLayout(l);
        CTabItem t = new CTabItem(tabs, SWT.NONE); t.setText(name); t.setControl(c);
        return c;
    }

    private void mouse() {
        board.addListener(SWT.MouseDown, e -> { if (e.button == 1) { board.setFocus(); down(board.hit(e.x, e.y)); } });
        board.addListener(SWT.MouseUp, e -> { if (e.button == 1) up(board.hit(e.x, e.y)); });
        board.addListener(SWT.MouseMove, e -> {
            int h = board.hit(e.x, e.y);
            if (h == over) return;
            over = h;
            board.setCursor(h == Crtez.NONE ? null : getDisplay().getSystemCursor(SWT.CURSOR_HAND));
            board.setToolTipText(h == Crtez.NONE ? null : h == Crtez.KNOB ? "Točkić okreće enkoder, klik je SW1" : h == Crtez.BLUE ? "Plavi taster B1 (PC13)" : h == Crtez.BLACK ? "RESET ploče" : NAMES[h] + (h == 3 && last != null && last.led[3] != null ? " (" + last.led[3] + ")" : "") + ": zašto ne radi?");
        });
        board.addListener(SWT.MouseVerticalWheel, e -> { e.doit = false; wheel += e.count / 3.0; int n = (int) wheel; if (n != 0) { wheel -= n; turn(n); } });
        board.addListener(SWT.KeyDown, e -> { if (e.keyCode == SWT.ARROW_RIGHT) turn(1); else if (e.keyCode == SWT.ARROW_LEFT) turn(-1); else if (e.character == ' ') press(true); });
        board.addListener(SWT.KeyUp, e -> { if (e.character == ' ') press(false); });
        board.addListener(SWT.FocusOut, e -> up(Crtez.NONE));
        board.addListener(SWT.Traverse, e -> { if (e.detail == SWT.TRAVERSE_ARROW_NEXT || e.detail == SWT.TRAVERSE_ARROW_PREVIOUS) e.doit = false; });
    }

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

    /** Usko: ploca gore, ostalo ispod. Siroko: jedno pored drugog. Nista se ne skroluje: ploca se smanji da tabovi stanu. */
    private void arrange() {
        Rectangle r = getClientArea();
        boolean two = r.width > 700 && r.width > r.height;
        ((GridLayout) getLayout()).numColumns = two ? 2 : 1;
        ((GridData) status.getLayoutData()).horizontalSpan = ((GridData) warnings.getLayoutData()).horizontalSpan = two ? 2 : 1;
        int head = status.computeSize(r.width - 12, SWT.DEFAULT).y + (warnings.getVisible() ? warnings.computeSize(r.width - 12, SWT.DEFAULT).y + 5 : 0);
        GridData b = two ? new GridData(SWT.FILL, SWT.FILL, true, true) : new GridData(SWT.FILL, SWT.TOP, true, false);
        if (!two) b.heightHint = Math.max(90, Math.min(Crtez.height(r.width - 12), r.height - head - (tabs.getSelectionIndex() == 1 ? 245 : 210)));
        b.widthHint = 100;
        board.setLayoutData(b);
        GridData s = new GridData(SWT.FILL, SWT.FILL, !two, true); s.widthHint = two ? SIDE : 100; side.setLayoutData(s);
        layout(true, true);
    }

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
        if (was >= 0 && was <= 5 && was == what) why(was);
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
        if (!s.text.isEmpty()) { if (out.getCharCount() > 40000) { String old = out.getText(); out.setText(old.substring(old.indexOf('\n', old.length() - 20000) + 1)); } out.append(s.text); if (tabs.getSelectionIndex() != 0) tabs.getItem(0).setText("UART •"); }
        if (!isVisible()) return;
        board.light(s.light);
        if (frames % 3 != 0) return;        // tekst deset puta u sekundi
        if (graph.isVisible()) graph.refresh(false);
        if (variables.isVisible()) variables();
        boolean runs = s.program != null && s.problem == null;
        String now = s.program == null ? "Klikni zeleni ▶ na vrhu ove kartice da pokreneš projekat koji ti je otvoren." : s.problem != null ? s.problem
            : s.halted ? "⏸ " + name(s) + " stoji:" : name(s) + (s.debugging ? " (Debug)" : "") + " radi " + (int) s.seconds + " s, takt " + s.clock / 1000000 + " MHz";
        now = now.replace("&", "&&");
        if (s.place != null && (s.debugging || s.problem != null)) now += " " + (s.file == null || open == null ? s.place : "<a>" + s.place + "</a>");
        String warn = !runs || s.warnings.isEmpty() ? "" : "⚠ " + String.join("\n⚠ ", s.warnings);
        if (!now.equals(shown)) status.setText(now);
        if (!warn.equals(said)) { warnings.setText(warn); warnings.setVisible(!warn.isEmpty()); ((GridData) warnings.getLayoutData()).exclude = warn.isEmpty(); }
        if (now.length() / 8 != shown.length() / 8 || !warn.equals(said)) arrange();        // mozda se prelama drugacije
        shown = now; said = warn;
        String[] t = {"", "", "", "", "", ""};
        if (runs) {
            System.arraycopy(s.led, 0, t, 0, 4);
            int c = s.top == 65535 && s.count > 32767 ? s.count - 65536 : s.count;
            t[4] = "SW1 = " + (s.button ? 1 : 0);
            t[5] = (s.encoderOn ? "CNT " + s.count + (c != s.count ? " (" + c + ")" : "") : "TIM3 stoji") + ", " + (s.encoderOn ? "ARR " + s.top + "  " : "") + "A=" + (s.a ? 1 : 0) + " B=" + (s.b ? 1 : 0);
        }
        board.info(t);
        String b = board.buttonShown || t[4].isEmpty() ? "SW1" : t[4];        // na maloj ploci stanje pise na dugmetu
        if (!sw.getText().equals(b)) { sw.setText(b); sw.getParent().layout(); }
        String speed = !runs ? "" : s.baud == 0 ? "nije podešen" : s.baud + " bps";
        if (!uart.getText().equals(speed)) uart.setText(speed);
    }
    private static String name(Simulacija.Stanje s) { String n = s.program.getName(); return n.endsWith(".elf") ? n.substring(0, n.length() - 4) : n; }

    @Override public boolean setFocus() { return board.setFocus(); }
}
