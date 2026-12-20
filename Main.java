import javax.swing.*;
import javax.swing.plaf.basic.BasicScrollBarUI;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.DefaultTableModel;
import javax.swing.text.BadLocationException;
import javax.swing.text.DefaultCaret;
import javax.swing.text.SimpleAttributeSet;
import javax.swing.text.StyleConstants;
import java.awt.*;
import java.awt.event.*;
import java.awt.font.TextAttribute;
import java.awt.geom.*;
import java.io.*;
import java.util.*;
import java.util.List;
import java.util.function.*;

/**
 * Dependency Resolution & Build Order Planning System.
 * Java Swing, no libraries. Run: javac Main.java && java Main
 *
 * Visual identity: a planner's drafting sheet. Warm paper, ink, hairline rules, and a single
 * vermilion "red pen" that is reserved for the critical path and for errors. Motion is used only
 * where it explains something (levels appearing in build order, the critical path tracing itself,
 * bars sliding when the worker count changes). Set -DreduceMotion=true or REDUCE_MOTION=1 to disable it.
 */
public class Main {
    // ================= THEME =================
    static final Color PAPER = new Color(0xF2EEE4), PAPER2 = new Color(0xE8E2D3), SHEET = new Color(0xFAF8F2), NODE = new Color(0xFFFEFA),
            RULE = new Color(0xCDC6B4), GRID = new Color(0xECE7D9), INK = new Color(0x1E1C19), INK2 = new Color(0x6A6558), FAINT = new Color(0x9C9684),
            RED = new Color(0xD8431C), COBALT = new Color(0x2748A8), COBALT_T = new Color(0xDCE3F4),
            OCHRE = new Color(0xE0A53A), OCHRE_T = new Color(0xF3E1B8), MOSS = new Color(0x3F6B3A);

    static Set<String> HAVE;
    static final Map<String, Font> FC = new HashMap<>(), TF = new HashMap<>();
    static Font pick(String tag, String[] names, String fallback, int style, int size) {
        return FC.computeIfAbsent(tag + style + ":" + size, k -> {
            if (HAVE == null) HAVE = new HashSet<>(Arrays.asList(GraphicsEnvironment.getLocalGraphicsEnvironment().getAvailableFontFamilyNames()));
            for (String f : names) if (HAVE.contains(f)) return new Font(f, style, size);
            return new Font(fallback, style, size);
        });
    }
    /** Display face for headings and numerals of emphasis: a text serif, never a geometric sans. */
    static Font serif(int style, int size) { return pick("serif", new String[]{"Newsreader", "Source Serif 4", "Source Serif Pro", "Fraunces", "Iowan Old Style", "Palatino Linotype", "Georgia", "Cambria", "DejaVu Serif"}, Font.SERIF, style, size); }
    static Font ui(int style, int size) { return pick("ui", new String[]{"IBM Plex Sans", "Source Sans 3", "Segoe UI", "Helvetica Neue", "Arial", "DejaVu Sans"}, Font.SANS_SERIF, style, size); }
    /** Monospace for numbers, times and chains: columns of figures line up. */
    static Font mono(int style, int size) { return pick("mono", new String[]{"IBM Plex Mono", "JetBrains Mono", "Cascadia Mono", "Consolas", "Menlo", "DejaVu Sans Mono"}, Font.MONOSPACED, style, size); }
    static Font tracked(Font f, float t) {
        return TF.computeIfAbsent(f.getName() + f.getStyle() + f.getSize() + ":" + t, k -> { Map<TextAttribute, Object> m = new HashMap<>(); m.put(TextAttribute.TRACKING, t); return f.deriveFont(m); });
    }
    static Color mix(Color a, Color b, double t) {
        return new Color((int) (a.getRed() + (b.getRed() - a.getRed()) * t), (int) (a.getGreen() + (b.getGreen() - a.getGreen()) * t), (int) (a.getBlue() + (b.getBlue() - a.getBlue()) * t));
    }
    static Color alpha(Color c, int a) { return new Color(c.getRed(), c.getGreen(), c.getBlue(), Math.max(0, Math.min(255, a))); }
    static int stepc(int a, int b, double k) { int d = b - a; if (Math.abs(d) <= 1) return b; int m = (int) Math.round(d * k); return a + (m == 0 ? Integer.signum(d) : m); }
    /** Moves colour a toward b; used for cross-fades between node states. */
    static Color approach(Color a, Color b, double k) { return a.equals(b) ? b : new Color(stepc(a.getRed(), b.getRed(), k), stepc(a.getGreen(), b.getGreen(), k), stepc(a.getBlue(), b.getBlue(), k)); }
    static double clamp(double v, double lo, double hi) { return Math.max(lo, Math.min(hi, v)); }
    static void aa(Graphics2D g) {
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
    }
    static void txt(Graphics2D g, String s, Font f, Color c, double x, double y) { g.setFont(f); g.setColor(c); g.drawString(s, (float) x, (float) y); }
    static int sw(Graphics2D g, String s, Font f) { return g.getFontMetrics(f).stringWidth(s); }
    static String clip(FontMetrics fm, String s, int w) {
        if (fm.stringWidth(s) <= w) return s;
        int n = s.length(); while (n > 1 && fm.stringWidth(s.substring(0, n) + "\u2026") > w) n--; return s.substring(0, n) + "\u2026";
    }
    /** Small tracked capitals: the typographic voice for labels and section heads. */
    static void caps(Graphics2D g, String s, double x, double y, Color c) { txt(g, s.toUpperCase(), tracked(ui(Font.BOLD, 10), 0.1f), c, x, y); }

    // ================= MOTION =================
    static final boolean REDUCED = Boolean.getBoolean("reduceMotion") || System.getenv("REDUCE_MOTION") != null;
    static double ease(double t) { t = clamp(t, 0, 1); return 1 - Math.pow(1 - t, 3); }

    /** One-shot tween: calls fn(eased 0..1) every 16 ms, then runs the optional follow-up. */
    static final class Tween {
        final javax.swing.Timer timer; final DoubleConsumer fn; final int ms; long t0; Runnable done;
        Tween(int ms, DoubleConsumer fn) {
            this.ms = ms; this.fn = fn;
            timer = new javax.swing.Timer(16, e -> {
                double p = (System.nanoTime() - t0) / 1e6 / this.ms;
                if (p >= 1) { ((javax.swing.Timer) e.getSource()).stop(); fn.accept(1); if (done != null) done.run(); } else fn.accept(ease(p));
            });
        }
        Tween then(Runnable r) { done = r; return this; }
        void play() { timer.stop(); if (REDUCED) { fn.accept(1); if (done != null) done.run(); return; } t0 = System.nanoTime(); fn.accept(0); timer.start(); }
        void stop() { timer.stop(); }
    }
    /** A value that eases toward a target. */
    static final class Smooth {
        double v, t; Smooth(double x) { v = t = x; }
        boolean step(double k, double eps) { double d = t - v; if (REDUCED || Math.abs(d) < eps) { v = t; return false; } v += d * k; return true; }
        boolean step(double k) { return step(k, 0.004); }
    }
    /** Runs a step function every frame while something is still moving, then goes idle. */
    static final class Pulse {
        final javax.swing.Timer t; final Component c; final BooleanSupplier step;
        Pulse(Component c, BooleanSupplier step) {
            this.c = c; this.step = step;
            t = new javax.swing.Timer(16, e -> { boolean more = step.getAsBoolean(); c.repaint(); if (!more) ((javax.swing.Timer) e.getSource()).stop(); });
            t.setCoalesce(true);
        }
        void kick() { if (REDUCED) { step.getAsBoolean(); c.repaint(); } else if (!t.isRunning()) t.start(); }
    }

    // ================= EXCEPTIONS =================
    static class BuildPlannerException extends RuntimeException { BuildPlannerException(String m) { super(m); } }
    static class InvalidInputException extends BuildPlannerException { InvalidInputException(String m) { super(m); } }
    static class DuplicateModuleException extends BuildPlannerException {
        DuplicateModuleException(String n, String ex) { super("'" + n + "' already exists as '" + ex + "'"); }
    }
    static class MissingDependencyException extends BuildPlannerException {
        MissingDependencyException(String d, String by) { super("Missing module: " + d + " (required by " + by + ")"); }
    }
    static class CircularDependencyException extends BuildPlannerException {
        final List<String> cycle;
        CircularDependencyException(List<String> c) { super("Cycle detected: " + String.join(" -> ", c)); cycle = c; }
    }

    // ================= MODEL =================
    interface Validatable { void validate(); }
    enum ModuleStatus { PENDING, BUILDING, BUILT, FAILED }

    /** Encapsulated module. Equality uses the normalized (case-insensitive) key. */
    static final class Module implements Validatable {
        private final String name, key; private final int time; private final List<String> deps;
        ModuleStatus status = ModuleStatus.PENDING;
        Module(String name, int time, List<String> deps) {
            this.name = name == null ? "" : name.trim(); this.key = key(this.name); this.time = time;
            LinkedHashMap<String, String> d = new LinkedHashMap<>();
            for (String s : deps) if (!s.trim().isEmpty()) d.putIfAbsent(key(s), s.trim());
            this.deps = new ArrayList<>(d.values());
            validate();
        }
        public void validate() {
            if (name.isEmpty()) throw new InvalidInputException("Module name cannot be empty");
            if (time <= 0) throw new InvalidInputException("Build time must be a positive number");
            for (String d : deps) if (key(d).equals(key)) throw new InvalidInputException(name + " cannot depend on itself");
        }
        static String key(String s) { return s.trim().toLowerCase(Locale.ROOT); }
        String name() { return name; } String key() { return key; } int time() { return time; } List<String> deps() { return deps; }
        Set<String> depKeys() { Set<String> s = new HashSet<>(); for (String d : deps) s.add(key(d)); return s; }
        @Override public boolean equals(Object o) { return o instanceof Module m && m.key.equals(key); }
        @Override public int hashCode() { return key.hashCode(); }
        @Override public String toString() { return name; }
    }

    /** Dependency graph; also acts as the module repository. */
    static class Graph {
        final Map<String, Module> mods = new LinkedHashMap<>();
        void add(Module m) { Module ex = mods.get(m.key()); if (ex != null) throw new DuplicateModuleException(m.name(), ex.name()); mods.put(m.key(), m); }
        void check() { for (Module m : mods.values()) for (String d : m.deps()) if (!mods.containsKey(Module.key(d))) throw new MissingDependencyException(d, m.name()); }
        List<Module> dependents(String k) {
            List<Module> r = new ArrayList<>();
            for (Module m : mods.values()) if (m.depKeys().contains(k)) r.add(m);
            return r;
        }
    }

    // ================= ALGORITHMS =================
    /** DFS with a recursion stack; returns the exact cycle (as names) or null. */
    static List<String> findCycle(Graph g) {
        Map<String, Integer> color = new HashMap<>(); Deque<String> stack = new ArrayDeque<>();
        for (String k : g.mods.keySet()) { List<String> c = dfs(g, k, color, stack); if (c != null) return c; }
        return null;
    }
    private static List<String> dfs(Graph g, String k, Map<String, Integer> color, Deque<String> stack) {
        int c = color.getOrDefault(k, 0);
        if (c == 2) return null;
        if (c == 1) {
            List<String> path = new ArrayList<>(stack); Collections.reverse(path);
            List<String> cyc = new ArrayList<>();
            for (String s : path.subList(path.indexOf(k), path.size())) cyc.add(g.mods.get(s).name());
            cyc.add(g.mods.get(k).name()); return cyc;
        }
        color.put(k, 1); stack.push(k);
        for (String d : g.mods.get(k).deps()) { List<String> r = dfs(g, Module.key(d), color, stack); if (r != null) return r; }
        stack.pop(); color.put(k, 2); return null;
    }

    interface BuildOrderStrategy { String label(); List<Module> sort(Graph g); }
    static abstract class GraphAlgorithm {
        protected void guard(Graph g) { g.check(); List<String> c = findCycle(g); if (c != null) throw new CircularDependencyException(c); }
    }
    /** Kahn's algorithm (in-degrees + queue). */
    static class KahnSorter extends GraphAlgorithm implements BuildOrderStrategy {
        public String label() { return "Kahn (BFS)"; }
        public List<Module> sort(Graph g) {
            guard(g);
            Map<String, Integer> in = new HashMap<>(); Deque<Module> q = new ArrayDeque<>(); List<Module> out = new ArrayList<>();
            for (Module m : g.mods.values()) { in.put(m.key(), m.deps().size()); if (m.deps().isEmpty()) q.add(m); }
            while (!q.isEmpty()) {
                Module m = q.poll(); out.add(m);
                for (Module d : g.dependents(m.key())) if (in.merge(d.key(), -1, Integer::sum) == 0) q.add(d);
            }
            return out;
        }
    }
    /** DFS post-order alternative; swappable at runtime (polymorphism). */
    static class DfsSorter extends GraphAlgorithm implements BuildOrderStrategy {
        public String label() { return "DFS post-order"; }
        public List<Module> sort(Graph g) {
            guard(g); List<Module> out = new ArrayList<>(); Set<String> seen = new HashSet<>();
            for (Module m : g.mods.values()) visit(g, m, seen, out);
            return out;
        }
        private void visit(Graph g, Module m, Set<String> seen, List<Module> out) {
            if (!seen.add(m.key())) return;
            for (String d : m.deps()) visit(g, g.mods.get(Module.key(d)), seen, out);
            out.add(m);
        }
    }

    /** Immutable result: order, parallel levels, times, critical path. */
    static final class Plan {
        final List<Module> order, critical; final List<List<Module>> levels;
        final Set<String> critKeys = new HashSet<>(), critEdges = new HashSet<>();
        final int sequential, parallel;
        Plan(List<Module> ord) {
            order = List.copyOf(ord);
            Map<String, Integer> lvl = new HashMap<>(), fin = new HashMap<>(); Map<String, String> pred = new HashMap<>();
            List<List<Module>> lv = new ArrayList<>(); int seq = 0, best = -1; String last = null;
            for (Module m : order) {
                int l = 0, start = 0; String p = null;
                for (String d : m.deps()) {
                    String dk = Module.key(d); l = Math.max(l, lvl.get(dk) + 1);
                    if (p == null || fin.get(dk) > start) { start = fin.get(dk); p = dk; }
                }
                lvl.put(m.key(), l); fin.put(m.key(), start + m.time()); if (p != null) pred.put(m.key(), p);
                while (lv.size() <= l) lv.add(new ArrayList<>());
                lv.get(l).add(m); seq += m.time();
                if (fin.get(m.key()) > best) { best = fin.get(m.key()); last = m.key(); }
            }
            Map<String, Module> by = new HashMap<>(); for (Module m : order) by.put(m.key(), m);
            LinkedList<Module> cr = new LinkedList<>();
            for (String k = last; k != null; k = pred.get(k)) { cr.addFirst(by.get(k)); critKeys.add(k); if (pred.get(k) != null) critEdges.add(pred.get(k) + ">" + k); }
            levels = Collections.unmodifiableList(lv); critical = Collections.unmodifiableList(cr); sequential = seq; parallel = best;
        }
    }

    /** List scheduling on a limited number of workers: slot = {lane, start, end}. */
    static class Schedule {
        final Map<String, int[]> slot = new LinkedHashMap<>(); int makespan;
        Schedule(Plan p, int w) {
            int[] free = new int[w]; Map<String, Integer> fin = new HashMap<>();
            for (Module m : p.order) {
                int ready = 0; for (String d : m.deps()) ready = Math.max(ready, fin.get(Module.key(d)));
                int lane = 0; for (int i = 1; i < w; i++) if (free[i] < free[lane]) lane = i;
                int st = Math.max(ready, free[lane]), en = st + m.time(); free[lane] = en; fin.put(m.key(), en);
                slot.put(m.key(), new int[]{lane, st, en}); makespan = Math.max(makespan, en);
            }
        }
    }

    /** Change impact: BFS over reverse dependencies. */
    static class ImpactResult {
        final Map<String, Integer> dist = new LinkedHashMap<>(); final Map<String, String> parent = new HashMap<>(); int seq, par;
        ImpactResult(Graph g, Plan p, String key) {
            Deque<String> q = new ArrayDeque<>(); dist.put(key, 0); q.add(key);
            while (!q.isEmpty()) {
                String k = q.poll();
                for (Module d : g.dependents(k)) if (!dist.containsKey(d.key())) { dist.put(d.key(), dist.get(k) + 1); parent.put(d.key(), k); q.add(d.key()); }
            }
            Map<String, Integer> fin = new HashMap<>();
            for (Module m : p.order) if (dist.containsKey(m.key())) {
                int st = 0; for (String d : m.deps()) st = Math.max(st, fin.getOrDefault(Module.key(d), 0));
                fin.put(m.key(), st + m.time()); seq += m.time(); par = Math.max(par, st + m.time());
            }
        }
    }

    /** Facade used by the UI. */
    static class BuildPlannerService {
        BuildOrderStrategy strategy = new KahnSorter();
        Plan plan(Graph g) { return new Plan(strategy.sort(g)); }
    }

    // ================= CSV =================
    static final String SAMPLE = """
            # name,buildTime,dependencies
            Utils,2,
            Logger,1,Utils
            Config,1,Utils
            Database,4,Config;Logger
            Security,3,Utils;Config
            UserService,3,Database;Security
            ProductService,3,Database
            PaymentService,5,Database;Security
            OrderService,4,UserService;ProductService;PaymentService
            WebUI,5,OrderService;ProductService
            Application,2,WebUI;OrderService
            """;
    static Graph parseCsv(BufferedReader br) throws IOException {
        Graph g = new Graph(); String ln; int n = 0;
        while ((ln = br.readLine()) != null) {
            n++; ln = ln.trim(); if (ln.isEmpty() || ln.startsWith("#")) continue;
            String[] p = ln.split(",", -1);
            if (p.length < 2) throw new InvalidInputException("Line " + n + ": expected name,buildTime,deps");
            int t; try { t = Integer.parseInt(p[1].trim()); } catch (NumberFormatException e) { throw new InvalidInputException("Line " + n + ": build time must be a number"); }
            try { g.add(new Module(p[0], t, p.length > 2 ? Arrays.asList(p[2].split(";")) : List.of())); }
            catch (BuildPlannerException e) { throw new InvalidInputException("Line " + n + ": " + e.getMessage()); }
        }
        return g;
    }

    // ================= UI: CONTROLS =================
    /** Section head: tracked capitals, optional figure on the right, hairline beneath. */
    static class Heading extends JComponent {
        final String left; String right = "";
        Heading(String l) { left = l; setPreferredSize(new Dimension(10, 36)); setMinimumSize(new Dimension(10, 36)); }
        protected void paintComponent(Graphics g0) {
            Graphics2D g = (Graphics2D) g0.create(); aa(g); int w = getWidth(), h = getHeight();
            caps(g, left, 20, h - 12, INK);
            if (!right.isEmpty()) { Font f = mono(Font.PLAIN, 11); txt(g, right, f, INK2, w - 20 - sw(g, right, f), h - 12); }
            g.setColor(RULE); g.fillRect(0, h - 1, w, 1); g.dispose();
        }
    }
    /** Wordmark: a three-node graph whose one red edge is the critical path. */
    static class Brand extends JComponent {
        Brand() { setPreferredSize(new Dimension(372, 64)); setMinimumSize(new Dimension(236, 64)); }
        protected void paintComponent(Graphics g0) {
            Graphics2D g = (Graphics2D) g0.create(); aa(g); int cy = getHeight() / 2, oy = cy - 15;
            g.setStroke(new BasicStroke(1.6f)); g.setColor(INK); g.drawLine(6, oy + 8, 15, oy + 21);
            g.setColor(RED); g.setStroke(new BasicStroke(2.6f)); g.drawLine(24, oy + 8, 15, oy + 21);
            g.setColor(INK); g.fillRect(2, oy + 2, 8, 8); g.fillRect(20, oy + 2, 8, 8); g.fillRect(11, oy + 20, 8, 8);
            txt(g, "Build Planner", serif(Font.BOLD, 25), INK, 44, cy + 2);
            if (getWidth() >= 340) caps(g, "Dependency resolution & build order", 45, cy + 20, INK2); else caps(g, "Build order", 45, cy + 20, INK2); g.dispose();
        }
    }
    static class Btn extends JButton {
        static final int SOLID = 0, LINE = 1, TEXT = 2, DANGER = 3;
        final int kind; final Smooth h = new Smooth(0); final Pulse pulse;
        Btn(String t, int kind) {
            super(t); this.kind = kind; setFont(ui(Font.BOLD, 12)); setFocusPainted(false); setBorderPainted(false); setContentAreaFilled(false); setOpaque(false);
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR)); setBorder(BorderFactory.createEmptyBorder(8, kind == TEXT ? 9 : 14, 8, kind == TEXT ? 9 : 14));
            pulse = new Pulse(this, () -> h.step(0.3));
            addMouseListener(new MouseAdapter() {
                public void mouseEntered(MouseEvent e) { h.t = 1; pulse.kick(); }
                public void mouseExited(MouseEvent e) { h.t = 0; pulse.kick(); }
            });
            addFocusListener(new FocusAdapter() { public void focusGained(FocusEvent e) { repaint(); } public void focusLost(FocusEvent e) { repaint(); } });
        }
        protected void paintComponent(Graphics g0) {
            Graphics2D g = (Graphics2D) g0.create(); aa(g); int w = getWidth() - 1, hh = getHeight() - 1, dy = getModel().isPressed() ? 1 : 0; double k = h.v;
            Color fill = null, txt, line = null;
            switch (kind) {
                case SOLID: fill = mix(INK, new Color(0x4B463D), k); txt = SHEET; break;
                case LINE: fill = alpha(INK, (int) (k * 22)); txt = INK; line = INK; break;
                case DANGER: fill = alpha(RED, (int) (k * 255)); txt = mix(RED, SHEET, k); line = RED; break;
                default: txt = mix(INK2, INK, k);
            }
            if (!isEnabled()) { txt = FAINT; if (line != null) line = RULE; }
            if (fill != null) { g.setColor(fill); g.fillRoundRect(0, dy, w, hh, 4, 4); }
            if (line != null) { g.setColor(line); g.drawRoundRect(0, dy, w, hh, 4, 4); }
            Font f = getFont(); FontMetrics fm = g.getFontMetrics(f); int tw = fm.stringWidth(getText()), base = (getHeight() + fm.getAscent() - fm.getDescent()) / 2 + dy, x = (getWidth() - tw) / 2;
            txt(g, getText(), f, txt, x, base);
            if (kind == TEXT) { g.setColor(mix(RULE, INK, k)); g.fillRect(x, base + 3, tw, 1); }
            if (isFocusOwner()) { g.setColor(COBALT); g.setStroke(new BasicStroke(2f)); g.drawRoundRect(1, 1, w - 2, hh - 2, 4, 4); }
            g.dispose();
        }
    }
    /** Navigation tab: plain text, optional index figure. The sliding underline lives in Nav. */
    static class NavTab extends JToggleButton {
        final String num; final int th; final Smooth h = new Smooth(0); final Pulse pulse;
        NavTab(String t, String num, int th) {
            super(t); this.num = num; this.th = th; setFont(ui(Font.BOLD, num != null ? 14 : 12)); setFocusPainted(false); setBorderPainted(false); setContentAreaFilled(false); setOpaque(false);
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR)); pulse = new Pulse(this, () -> h.step(0.3));
            addMouseListener(new MouseAdapter() {
                public void mouseEntered(MouseEvent e) { h.t = 1; pulse.kick(); }
                public void mouseExited(MouseEvent e) { h.t = 0; pulse.kick(); }
            });
            addFocusListener(new FocusAdapter() { public void focusGained(FocusEvent e) { repaint(); } public void focusLost(FocusEvent e) { repaint(); } });
        }
        public Dimension getPreferredSize() {
            int w = getFontMetrics(getFont()).stringWidth(getText()); if (num != null) w += getFontMetrics(mono(Font.PLAIN, 11)).stringWidth(num) + 8; return new Dimension(w, th);
        }
        protected void paintComponent(Graphics g0) {
            Graphics2D g = (Graphics2D) g0.create(); aa(g); Font f = getFont(); FontMetrics fm = g.getFontMetrics(f); int base = (getHeight() + fm.getAscent() - fm.getDescent()) / 2, x = 0;
            if (num != null) { Font nf = mono(Font.PLAIN, 11); txt(g, num, nf, isSelected() ? RED : FAINT, 0, base); x = sw(g, num, nf) + 8; }
            txt(g, getText(), f, isSelected() ? INK : mix(INK2, INK, h.v), x, base);
            if (isFocusOwner()) { g.setColor(COBALT); g.setStroke(new BasicStroke(2f)); g.drawRect(-2, 4, getWidth() + 3, getHeight() - 9); }
            g.dispose();
        }
    }
    /** A row of mutually exclusive text tabs with an underline that glides to the selection. */
    static class Nav extends JPanel {
        final List<NavTab> tabs = new ArrayList<>(); final Smooth ux = new Smooth(0), uw = new Smooth(0); final Pulse pulse; final int thick; final IntConsumer cb; boolean init; int sel;
        Nav(String[] labels, boolean numbered, IntConsumer cb) {
            super(new FlowLayout(FlowLayout.LEFT, numbered ? 20 : 18, 0)); setOpaque(false); this.cb = cb; thick = numbered ? 3 : 2;
            pulse = new Pulse(this, () -> { boolean a = ux.step(0.26, 0.2), b = uw.step(0.26, 0.2); return a || b; });
            ButtonGroup bg = new ButtonGroup();
            for (int i = 0; i < labels.length; i++) {
                final int idx = i; NavTab t = new NavTab(labels[i], numbered ? String.format("%02d", i + 1) : null, numbered ? 63 : 30);
                bg.add(t); tabs.add(t); add(t); t.addActionListener(e -> { sel = idx; repaint(); cb.accept(idx); });
            }
            tabs.get(0).setSelected(true);
        }
        void select(int i) { tabs.get(i).setSelected(true); sel = i; repaint(); cb.accept(i); }
        protected void paintChildren(Graphics g0) {
            super.paintChildren(g0); Rectangle r = tabs.get(sel).getBounds(); if (r.width == 0) return;
            if (!init) { ux.v = ux.t = r.x; uw.v = uw.t = r.width; init = true; } else if (ux.t != r.x || uw.t != r.width) { ux.t = r.x; uw.t = r.width; pulse.kick(); }
            g0.setColor(INK); g0.fillRect((int) Math.round(ux.v), getHeight() - thick, (int) Math.round(uw.v), thick);
        }
    }
    /** Underline-only text field; the focus line draws in from the left. */
    static class Field extends JTextField {
        final Smooth f = new Smooth(0); final Pulse pulse;
        Field() {
            setOpaque(false); setFont(ui(Font.PLAIN, 14)); setForeground(INK); setCaretColor(INK); setSelectionColor(INK); setSelectedTextColor(SHEET);
            setBorder(BorderFactory.createEmptyBorder(6, 0, 8, 0)); pulse = new Pulse(this, () -> f.step(0.3));
            addFocusListener(new FocusAdapter() { public void focusGained(FocusEvent e) { f.t = 1; pulse.kick(); } public void focusLost(FocusEvent e) { f.t = 0; pulse.kick(); } });
        }
        protected void paintComponent(Graphics g0) {
            super.paintComponent(g0); Graphics2D g = (Graphics2D) g0.create(); int y = getHeight() - 1;
            g.setColor(FAINT); g.fillRect(0, y, getWidth(), 1); g.setColor(COBALT); g.fillRect(0, y - 1, (int) (getWidth() * f.v), 2); g.dispose();
        }
    }
    static class Stepper extends JPanel {
        int val; final int min, max; final JLabel lbl = new JLabel("", SwingConstants.CENTER); final List<Runnable> ls = new ArrayList<>();
        Stepper(int v, int min, int max) {
            super(new BorderLayout(4, 0)); setOpaque(false); this.val = v; this.min = min; this.max = max;
            Btn dn = new Btn("\u2212", Btn.LINE), up = new Btn("+", Btn.LINE);
            for (Btn b : new Btn[]{dn, up}) { b.setBorder(BorderFactory.createEmptyBorder(0, 0, 0, 0)); b.setPreferredSize(new Dimension(30, 30)); }
            dn.getAccessibleContext().setAccessibleName("Fewer workers"); up.getAccessibleContext().setAccessibleName("More workers");
            lbl.setFont(mono(Font.BOLD, 15)); lbl.setForeground(INK); lbl.setPreferredSize(new Dimension(44, 30)); lbl.setText(String.valueOf(val));
            dn.addActionListener(e -> set(val - 1)); up.addActionListener(e -> set(val + 1));
            add(dn, BorderLayout.WEST); add(lbl, BorderLayout.CENTER); add(up, BorderLayout.EAST);
        }
        int get() { return val; }
        void set(int v) { v = Math.max(min, Math.min(max, v)); if (v == val) return; val = v; lbl.setText(String.valueOf(val)); for (Runnable r : ls) r.run(); }
        void onChange(Runnable r) { ls.add(r); }
    }
    static class SlimScroll extends BasicScrollBarUI {
        protected void configureScrollBarColors() { thumbColor = alpha(INK, 70); trackColor = PAPER; }
        static JButton zero() { JButton b = new JButton(); Dimension d = new Dimension(0, 0); b.setPreferredSize(d); b.setMinimumSize(d); b.setMaximumSize(d); return b; }
        protected JButton createDecreaseButton(int o) { return zero(); }
        protected JButton createIncreaseButton(int o) { return zero(); }
        protected void paintTrack(Graphics g, JComponent c, Rectangle r) { }
        protected void paintThumb(Graphics g0, JComponent c, Rectangle r) {
            if (r.isEmpty() || !scrollbar.isEnabled()) return;
            g0.setColor(isDragging || isThumbRollover() ? alpha(INK, 150) : thumbColor); g0.fillRect(r.x + 2, r.y + 2, r.width - 4, r.height - 4);
        }
    }
    static JScrollPane slim(JScrollPane sp) {
        sp.setBorder(null); sp.setOpaque(false); sp.getViewport().setOpaque(false);
        sp.getVerticalScrollBar().setUI(new SlimScroll()); sp.getVerticalScrollBar().setPreferredSize(new Dimension(10, 0)); sp.getVerticalScrollBar().setOpaque(false); sp.getVerticalScrollBar().setUnitIncrement(18);
        sp.getHorizontalScrollBar().setUI(new SlimScroll()); sp.getHorizontalScrollBar().setPreferredSize(new Dimension(0, 10)); sp.getHorizontalScrollBar().setOpaque(false);
        return sp;
    }
    static JLabel cap(String t) { JLabel l = new JLabel(t.toUpperCase()); l.setFont(ui(Font.BOLD, 10)); l.setForeground(INK2); return l; }
    static String names(Collection<Module> c) { StringJoiner j = new StringJoiner(", "); for (Module m : c) j.add(m.name()); return j.toString(); }
    static String esc(String s) { return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;"); }

    /** Typeset notes (styled text) used for the change-impact column. */
    static class Notes extends JTextPane {
        Notes() { setEditable(false); setOpaque(false); setBorder(null); ((DefaultCaret) getCaret()).setUpdatePolicy(DefaultCaret.NEVER_UPDATE); getAccessibleContext().setAccessibleName("Impact notes"); }
        void clear() { setText(""); }
        void add(String s, Font f, Color c, int above) {
            SimpleAttributeSet a = new SimpleAttributeSet(); StyleConstants.setFontFamily(a, f.getFamily()); StyleConstants.setFontSize(a, f.getSize());
            StyleConstants.setBold(a, f.isBold()); StyleConstants.setForeground(a, c);
            SimpleAttributeSet pa = new SimpleAttributeSet(); StyleConstants.setSpaceAbove(pa, above); StyleConstants.setLineSpacing(pa, 0.12f);
            try { int off = getDocument().getLength(); getDocument().insertString(off, s + "\n", a); getStyledDocument().setParagraphAttributes(off, s.length(), pa, false); } catch (BadLocationException e) { }
        }
    }

    // ================= UI: GRAPH SHEET =================
    /** Interactive graph: click, hover, drag nodes, wheel zoom at the cursor, drag background to pan, arrow keys walk the build order. */
    static class GraphPanel extends JPanel {
        static final int W = 144, H = 50, GX = 172, GY = 104, LM = 56;
        static final Color EDGE = new Color(0x8F897A), EDGE_DIM = new Color(0xDDD7C7);
        /** Animated visual state of one node. */
        static final class Vis {
            Color fill = NODE, line = INK, ink = INK, sub = INK2, tf = NODE, tl = INK, ti = INK, ts = INK2; double bw = 1.2, tbw = 1.2, hov, thov;
            void snap() { fill = tf; line = tl; ink = ti; sub = ts; bw = tbw; hov = thov; }
            boolean step() {
                if (REDUCED) { snap(); return false; }
                fill = approach(fill, tf, .3); line = approach(line, tl, .3); ink = approach(ink, ti, .3); sub = approach(sub, ts, .3);
                bw += (tbw - bw) * .3; hov += (thov - hov) * .3; if (Math.abs(tbw - bw) < .02) bw = tbw; if (Math.abs(thov - hov) < .02) hov = thov;
                return !(fill.equals(tf) && line.equals(tl) && ink.equals(ti) && sub.equals(ts)) || bw != tbw || hov != thov;
            }
        }
        static final class EVis {
            Color c = EDGE, t = EDGE; double w = 1.2, tw = 1.2;
            boolean step() { if (REDUCED) { c = t; w = tw; return false; } c = approach(c, t, .3); w += (tw - w) * .3; if (Math.abs(tw - w) < .02) w = tw; return !c.equals(t) || w != tw; }
        }
        Graph graph; Plan plan; Set<String> cycle = Set.of(), deps = Set.of(); String sel, hover; Map<String, Integer> dist = Map.of();
        final Map<String, Point2D.Double> pos = new HashMap<>(); final Map<String, Vis> nv = new HashMap<>(); final Map<String, EVis> ev = new HashMap<>();
        final Map<String, Integer> lvl = new HashMap<>(), critIdx = new HashMap<>();
        double scale = 1, tx = LM, ty = 40, intro = 1, trace = 1; boolean needFit = true, moved; String drag; Point last; Consumer<String> onSelect;
        final Pulse pulse; Tween introT, traceT, camT;

        GraphPanel() {
            setOpaque(true); setFocusable(true); ToolTipManager.sharedInstance().registerComponent(this);
            getAccessibleContext().setAccessibleName("Dependency graph. Arrow keys step through the build order, Escape clears the selection.");
            pulse = new Pulse(this, () -> { boolean m = false; for (Vis v : nv.values()) m |= v.step(); for (EVis e : ev.values()) m |= e.step(); return m; });
            MouseAdapter ma = new MouseAdapter() {
                public void mousePressed(MouseEvent e) { requestFocusInWindow(); last = e.getPoint(); moved = false; drag = hit(last); if (drag != null && onSelect != null) onSelect.accept(drag); }
                public void mouseClicked(MouseEvent e) { if (hit(e.getPoint()) == null && !moved && onSelect != null) onSelect.accept(null); }
                public void mouseReleased(MouseEvent e) { drag = null; setCursor(hit(e.getPoint()) != null ? Cursor.getPredefinedCursor(Cursor.HAND_CURSOR) : Cursor.getDefaultCursor()); }
                public void mouseDragged(MouseEvent e) {
                    if (last == null) return; moved = true; double dx = e.getX() - last.x, dy = e.getY() - last.y;
                    if (drag != null) { Point2D.Double p = pos.get(drag); p.x += dx / scale; p.y += dy / scale; } else { tx += dx; ty += dy; setCursor(Cursor.getPredefinedCursor(Cursor.MOVE_CURSOR)); }
                    last = e.getPoint(); repaint();
                }
                public void mouseMoved(MouseEvent e) {
                    String k = hit(e.getPoint()); setToolTipText(k == null ? null : tip(k));
                    if (!Objects.equals(k, hover)) { setHover(k); setCursor(k != null ? Cursor.getPredefinedCursor(Cursor.HAND_CURSOR) : Cursor.getDefaultCursor()); }
                }
                public void mouseExited(MouseEvent e) { setHover(null); }
                public void mouseWheelMoved(MouseWheelEvent e) {
                    double ns = clamp(scale * (e.getWheelRotation() < 0 ? 1.12 : 1 / 1.12), 0.3, 2.5), wx = (e.getX() - tx) / scale, wy = (e.getY() - ty) / scale;
                    scale = ns; tx = e.getX() - wx * scale; ty = e.getY() - wy * scale; repaint();
                }
            };
            addMouseListener(ma); addMouseMotionListener(ma); addMouseWheelListener(ma);
            addFocusListener(new FocusAdapter() { public void focusGained(FocusEvent e) { repaint(); } public void focusLost(FocusEvent e) { repaint(); } });
            for (String k : new String[]{"RIGHT", "DOWN"}) key(k, () -> walk(1)); for (String k : new String[]{"LEFT", "UP"}) key(k, () -> walk(-1));
            key("ESCAPE", () -> { if (onSelect != null) onSelect.accept(null); });
        }
        void key(String k, Runnable r) { getInputMap(WHEN_FOCUSED).put(KeyStroke.getKeyStroke(k), k); getActionMap().put(k, new AbstractAction() { public void actionPerformed(ActionEvent e) { r.run(); } }); }
        void walk(int d) {
            if (plan == null || onSelect == null || plan.order.isEmpty()) return; int n = plan.order.size(), i = -1;
            for (int j = 0; j < n; j++) if (plan.order.get(j).key().equals(sel)) i = j;
            onSelect.accept(plan.order.get(i < 0 ? (d > 0 ? 0 : n - 1) : Math.floorMod(i + d, n)).key());
        }
        void setHover(String k) {
            if (hover != null && nv.containsKey(hover)) nv.get(hover).thov = 0; hover = k; if (k != null && nv.containsKey(k)) nv.get(k).thov = 1; pulse.kick();
        }
        String tip(String k) {
            Module m = graph.mods.get(k);
            return "<html><b>" + esc(m.name()) + "</b><br>build time: " + m.time() + "s<br>depends on: " + (m.deps().isEmpty() ? "nothing" : esc(String.join(", ", m.deps())))
                    + "<br>needed by: " + (graph.dependents(k).isEmpty() ? "nothing" : esc(names(graph.dependents(k)))) + "</html>";
        }
        String hit(Point s) {
            if (graph == null) return null; double x = (s.x - tx) / scale, y = (s.y - ty) / scale;
            for (Map.Entry<String, Point2D.Double> e : pos.entrySet()) { Point2D.Double p = e.getValue(); if (x >= p.x && x <= p.x + W && y >= p.y && y <= p.y + H) return e.getKey(); }
            return null;
        }
        void setData(Graph g, Plan p, Set<String> cyc) {
            if (introT != null) introT.stop(); if (traceT != null) traceT.stop(); intro = trace = 1;
            graph = g; plan = p; cycle = cyc; pos.clear(); lvl.clear(); critIdx.clear(); hover = null;
            if (p != null) {
                int rows = 0; for (List<Module> l : p.levels) rows = Math.max(rows, l.size());
                for (int i = 0; i < p.levels.size(); i++) for (int j = 0; j < p.levels.get(i).size(); j++) {
                    Module m = p.levels.get(i).get(j); lvl.put(m.key(), i + 1); pos.put(m.key(), new Point2D.Double(j * GX + (rows - p.levels.get(i).size()) * GX / 2.0, i * GY));
                }
                for (int i = 0; i + 1 < p.critical.size(); i++) critIdx.put(p.critical.get(i).key() + ">" + p.critical.get(i + 1).key(), i);
            } else { int i = 0; for (Module m : g.mods.values()) { pos.put(m.key(), new Point2D.Double((i % 3) * GX, (i / 3) * GY)); i++; } }
            nv.clear(); ev.clear(); retarget(true); needFit = true; repaint();
        }
        void setSelection(String k, Map<String, Integer> d) { sel = k; dist = d; if (graph != null) retarget(false); repaint(); }
        /** Computes the colour and weight each node and edge should settle on, then lets them glide there. */
        void retarget(boolean snap) {
            deps = sel != null && graph.mods.containsKey(sel) ? graph.mods.get(sel).depKeys() : Set.of();
            for (Module m : graph.mods.values()) {
                String k = m.key(); Vis v = nv.computeIfAbsent(k, x -> new Vis());
                Color f = NODE, l = mix(INK, SHEET, .2), i = INK, s = INK2; double bw = 1.2;
                boolean crit = plan != null && plan.critKeys.contains(k) && sel == null;
                if (crit) { l = RED; bw = 2.2; s = RED; }
                if (sel != null) {
                    Integer dd = dist.get(k);
                    if (k.equals(sel)) { f = INK; l = INK; i = SHEET; s = new Color(0xCFC9B9); }
                    else if (dd != null) { f = dd == 1 ? OCHRE : OCHRE_T; l = dd == 1 ? mix(OCHRE, INK, .45) : OCHRE; s = dd == 1 ? mix(OCHRE, INK, .7) : INK2; }
                    else if (deps.contains(k)) { f = COBALT_T; l = COBALT; i = COBALT; s = COBALT; bw = 1.8; }
                    else { f = mix(SHEET, PAPER2, .5); l = RULE; i = new Color(0x8A8473); s = new Color(0xA39D8B); bw = 1; }
                }
                if (cycle.contains(k)) { f = RED; l = RED; i = SHEET; s = new Color(0xF6C9BC); bw = 1.2; }
                v.tf = f; v.tl = l; v.ti = i; v.ts = s; v.tbw = bw; v.thov = k.equals(hover) ? 1 : 0; if (snap) v.snap();
            }
            for (Module m : graph.mods.values()) for (String d : m.deps()) {
                String dk = Module.key(d), ek = dk + ">" + m.key(); EVis e = ev.computeIfAbsent(ek, x -> new EVis()); Color c = EDGE; double w = 1.2;
                if (sel != null) {
                    if (dist.containsKey(dk) && dist.containsKey(m.key())) { c = mix(OCHRE, INK, .25); w = 2.4; } else if (m.key().equals(sel)) { c = COBALT; w = 2.2; } else { c = EDGE_DIM; w = 1; }
                } else if (critIdx.containsKey(ek)) { c = RED; w = 2.6; }
                if (cycle.contains(dk) && cycle.contains(m.key())) { c = RED; w = 2.4; }
                e.t = c; e.tw = w; if (snap) { e.c = c; e.w = w; }
            }
            pulse.kick();
        }
        /** Levels appear in build order, then the critical path traces itself once. */
        void playIntro() {
            if (plan == null) return; if (introT != null) introT.stop(); if (traceT != null) traceT.stop();
            traceT = new Tween(750, p -> { trace = p; repaint(); }); introT = new Tween(650, p -> { intro = p; repaint(); }).then(() -> traceT.play()); trace = 0; introT.play();
        }
        double[] fitTarget() {
            if (pos.isEmpty() || getWidth() <= 0) return new double[]{1, LM, 40};
            double x0 = 1e9, y0 = 1e9, x1 = -1e9, y1 = -1e9;
            for (Point2D.Double p : pos.values()) { x0 = Math.min(x0, p.x); y0 = Math.min(y0, p.y); x1 = Math.max(x1, p.x); y1 = Math.max(y1, p.y); }
            double bw = x1 - x0 + W, bh = y1 - y0 + H, aw = getWidth() - LM - 28, ah = getHeight() - 34 - 36 - 28, s = clamp(Math.min(aw / bw, ah / bh), 0.3, 1.15);
            return new double[]{s, LM + (aw - bw * s) / 2 - x0 * s, 36 + (ah - bh * s) / 2 - y0 * s};
        }
        void fit() {
            double[] f = fitTarget(); double s0 = scale, x0 = tx, y0 = ty; if (camT != null) camT.stop();
            camT = new Tween(320, p -> { scale = s0 + (f[0] - s0) * p; tx = x0 + (f[1] - x0) * p; ty = y0 + (f[2] - y0) * p; repaint(); }); camT.play();
        }
        double na(String k) { return intro >= 1 ? 1 : clamp(intro * ((plan == null ? 1 : plan.levels.size()) + 1.2) - lvl.getOrDefault(k, 1) + 1, 0, 1); }
        /** Draws (the first fraction p of) a dependency edge as a vertical-tangent curve. */
        void edge(Graphics2D h, double x1, double y1, double x2, double y2, double p, boolean arrow) {
            double dy = Math.max(30, Math.abs(y2 - y1) / 2); Path2D.Double path = new Path2D.Double(); int n = Math.max(2, (int) (32 * p));
            for (int i = 0; i <= n; i++) {
                double t = p * i / n, u = 1 - t;
                double x = u * u * u * x1 + 3 * u * u * t * x1 + 3 * u * t * t * x2 + t * t * t * x2, y = u * u * u * y1 + 3 * u * u * t * (y1 + dy) + 3 * u * t * t * (y2 - dy - 6) + t * t * t * (y2 - 7);
                if (i == 0) path.moveTo(x, y); else path.lineTo(x, y);
            }
            h.draw(path);
            if (arrow && p >= .999) { Path2D.Double ar = new Path2D.Double(); ar.moveTo(x2, y2); ar.lineTo(x2 - 4.5, y2 - 9); ar.lineTo(x2 + 4.5, y2 - 9); ar.closePath(); h.fill(ar); }
        }
        String badge(String k) {
            if (cycle.contains(k)) return "CYCLE";
            if (sel != null) { if (k.equals(sel)) return "SELECTED"; Integer d = dist.get(k); return d != null ? "STEP " + d : deps.contains(k) ? "NEEDS" : ""; }
            return plan != null ? "L" + lvl.getOrDefault(k, 0) : "";
        }
        protected void paintComponent(Graphics g0) {
            if (needFit && getWidth() > 0) { needFit = false; double[] f = fitTarget(); scale = f[0]; tx = f[1]; ty = f[2]; }
            Graphics2D g = (Graphics2D) g0.create(); aa(g); int w = getWidth(), hg = getHeight();
            g.setColor(SHEET); g.fillRect(0, 0, w, hg);
            double gs = 32 * scale;   // the drafting grid pans and zooms with the sheet, so movement is legible
            if (gs >= 12) { g.setColor(GRID); double ox = ((tx % gs) + gs) % gs, oy = ((ty % gs) + gs) % gs; for (double x = ox; x < w; x += gs) g.fillRect((int) x, 0, 1, hg); for (double y = oy; y < hg; y += gs) g.fillRect(0, (int) y, w, 1); }
            if (graph == null || graph.mods.isEmpty()) {
                Font f = serif(Font.BOLD, 28), f2 = ui(Font.PLAIN, 14); String a = "An empty sheet.", b = "Add a module on the left, or load the sample.";
                txt(g, a, f, INK, (w - sw(g, a, f)) / 2.0, hg / 2.0 - 6); txt(g, b, f2, INK2, (w - sw(g, b, f2)) / 2.0, hg / 2.0 + 20); g.dispose(); return;
            }
            if (plan != null) for (int i = 0; i < plan.levels.size(); i++) {   // level margin: which modules may build at the same time
                double y = ty + (i * GY + H / 2.0) * scale; int n = plan.levels.get(i).size(); Font lf = mono(Font.BOLD, 11); String lab = "L" + (i + 1);
                g.setColor(RULE); g.fillRect(14, (int) y, 8, 1); txt(g, lab, lf, INK2, 26, y + 4); if (n > 1) txt(g, "\u00D7" + n, mono(Font.PLAIN, 10), FAINT, 26 + sw(g, lab, lf) + 4, y + 4);
            }
            Graphics2D h = (Graphics2D) g.create(); h.translate(tx, ty); h.scale(scale, scale);
            for (int pass = 0; pass < 2; pass++) for (Module m : graph.mods.values()) for (String d : m.deps()) {
                String dk = Module.key(d), ek = dk + ">" + m.key(); EVis e = ev.get(ek); Point2D.Double a = pos.get(dk), b = pos.get(m.key()); if (e == null || a == null || b == null) continue;
                if ((e.tw >= 2) != (pass == 1)) continue; double al = na(m.key()); if (al <= 0) continue;
                h.setComposite(AlphaComposite.SrcOver.derive((float) al)); double x1 = a.x + W / 2.0, y1 = a.y + H, x2 = b.x + W / 2.0, y2 = b.y;
                Integer ci = sel == null ? critIdx.get(ek) : null;
                if (ci != null && trace < 1) {   // the critical path draws itself, edge by edge
                    h.setColor(EDGE); h.setStroke(new BasicStroke(1.2f)); edge(h, x1, y1, x2, y2, 1, true);
                    double p = clamp(trace * (plan.critical.size() - 1) - ci, 0, 1); if (p > 0) { h.setColor(RED); h.setStroke(new BasicStroke(2.6f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)); edge(h, x1, y1, x2, y2, p, false); }
                } else { h.setColor(e.c); h.setStroke(new BasicStroke((float) e.w, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)); edge(h, x1, y1, x2, y2, 1, true); }
            }
            h.setComposite(AlphaComposite.SrcOver);
            for (Module m : graph.mods.values()) {
                String k = m.key(); Point2D.Double p = pos.get(k); Vis v = nv.get(k); if (p == null || v == null) continue; double a = na(k); if (a <= 0) continue;
                double oy = (1 - a) * 8; h.setComposite(AlphaComposite.SrcOver.derive((float) a));
                RoundRectangle2D.Double rr = new RoundRectangle2D.Double(p.x, p.y + oy, W, H, 5, 5);
                h.setColor(mix(v.fill, INK, v.hov * .07)); h.fill(rr); h.setColor(v.line); h.setStroke(new BasicStroke((float) (v.bw + v.hov * .8))); h.draw(rr);
                Shape old = h.getClip(); h.clip(new Rectangle2D.Double(p.x + 4, p.y + oy, W - 8, H)); Font nf = ui(Font.BOLD, 13);
                txt(h, clip(h.getFontMetrics(nf), m.name(), W - 22), nf, v.ink, p.x + 11, p.y + oy + 21); txt(h, m.time() + "s", mono(Font.PLAIN, 11), v.sub, p.x + 11, p.y + oy + 39);
                String bd = badge(k); if (!bd.isEmpty()) { Font bf = mono(Font.BOLD, 9); txt(h, bd, bf, v.sub, p.x + W - 10 - sw(h, bd, bf), p.y + oy + 39); }
                h.setClip(old);
            }
            h.dispose();
            int ly = hg - 34; g.setColor(alpha(SHEET, 240)); g.fillRect(0, ly, w, 34); g.setColor(RULE); g.fillRect(0, ly, w, 1);
            List<Object[]> lg = new ArrayList<>();   // legend lists only what is currently meaningful
            if (sel == null) { if (plan != null) lg.add(new Object[]{"Critical path", NODE, RED}); } else { lg.add(new Object[]{"Selected", INK, INK}); lg.add(new Object[]{"Needs", COBALT_T, COBALT}); lg.add(new Object[]{"Direct impact", OCHRE, mix(OCHRE, INK, .45)}); lg.add(new Object[]{"Indirect impact", OCHRE_T, OCHRE}); }
            if (!cycle.isEmpty()) lg.add(new Object[]{"Cycle", RED, RED});
            int x = 16; Font lf = ui(Font.PLAIN, 12);
            for (Object[] l : lg) { g.setColor((Color) l[1]); g.fillRect(x, ly + 11, 12, 12); g.setColor((Color) l[2]); g.setStroke(new BasicStroke(l[2] == RED && l[1] == NODE ? 2f : 1f)); g.drawRect(x, ly + 11, 12, 12); txt(g, (String) l[0], lf, INK2, x + 19, ly + 21); x += 44 + sw(g, (String) l[0], lf); }
            if (isFocusOwner()) { g.setColor(COBALT); g.setStroke(new BasicStroke(2f)); g.drawRect(1, 1, w - 3, hg - 3); }
            g.dispose();
        }
    }

    // ================= UI: BUILD ORDER SHEET =================
    /** The build order typeset as a ledger, beside the parallel levels and the critical path. */
    static class OrderView extends JPanel {
        Plan plan; String strategy = "", sel; double reveal = 1; int hov = -1; Consumer<String> onPick; final List<Rectangle> rows = new ArrayList<>();
        final Tween tw = new Tween(700, p -> { reveal = p; repaint(); });
        OrderView() {
            setOpaque(false); setPreferredSize(new Dimension(300, 400)); getAccessibleContext().setAccessibleName("Build order");
            MouseAdapter ma = new MouseAdapter() {
                public void mouseMoved(MouseEvent e) { int r = rowAt(e.getPoint()); if (r != hov) { hov = r; setCursor(r >= 0 ? Cursor.getPredefinedCursor(Cursor.HAND_CURSOR) : Cursor.getDefaultCursor()); repaint(); } }
                public void mouseExited(MouseEvent e) { hov = -1; repaint(); }
                public void mouseClicked(MouseEvent e) { int r = rowAt(e.getPoint()); if (r >= 0 && onPick != null) onPick.accept(plan.order.get(r).key()); }
            };
            addMouseListener(ma); addMouseMotionListener(ma);
        }
        int rowAt(Point p) { for (int i = 0; i < rows.size(); i++) if (rows.get(i).contains(p)) return i; return -1; }
        void setPlan(Plan p, String strat) { plan = p; strategy = strat; hov = -1; repaint(); }
        void replay() { tw.play(); }
        /** Lays out (and, if draw is set, paints) both columns; returns the height needed. */
        int layout(Graphics2D g, int w, boolean draw) {
            rows.clear(); int pad = 28;
            if (plan == null) { if (draw) txt(g, "No valid plan yet. Add modules or fix the error shown on the left.", ui(Font.PLAIN, 14), INK2, pad, 44); return 120; }
            boolean two = w >= 860; int colW = two ? (int) ((w - pad * 2 - 48) * 0.52) : w - pad * 2, n = plan.order.size(), RH = 34, y = pad;
            if (draw) caps(g, "Build order  \u00B7  " + strategy, pad, y + 10, INK);
            y += 24; if (draw) { g.setColor(INK); g.fillRect(pad, y, colW, 1); } y += 1;
            double dl = Math.min(0.04, 0.55 / Math.max(1, n));
            for (int i = 0; i < n; i++) {
                Module m = plan.order.get(i); Rectangle r = new Rectangle(pad, y, colW, RH); rows.add(r);
                if (draw) {
                    double a = clamp((reveal - i * dl) / 0.4, 0, 1); Graphics2D q = (Graphics2D) g.create(); q.setComposite(AlphaComposite.SrcOver.derive((float) a)); q.translate((1 - a) * 10, 0);
                    boolean crit = plan.critKeys.contains(m.key()), isSel = m.key().equals(sel);
                    if (i == hov || isSel) { q.setColor(isSel ? PAPER2 : alpha(PAPER2, 120)); q.fillRect(r.x, r.y, r.width, RH); }
                    if (isSel) { q.setColor(INK); q.fillRect(r.x, r.y, 3, RH); }
                    int base = r.y + RH / 2 + 5; txt(q, String.format("%02d", i + 1), mono(Font.PLAIN, 12), FAINT, r.x + 12, base);
                    Font nf = ui(Font.BOLD, 14); txt(q, m.name(), nf, INK, r.x + 46, base);
                    if (crit) txt(q, "critical", mono(Font.PLAIN, 10), RED, r.x + r.width - 150, base);
                    Font mf = mono(Font.PLAIN, 12); String t = m.time() + "s"; txt(q, t, mf, INK, r.x + r.width - 62 - sw(q, t, mf) + 24, base);
                    String l = "L" + (levelOf(m)); txt(q, l, mf, INK2, r.x + r.width - 10 - sw(q, l, mf), base);
                    q.setColor(RULE); q.fillRect(r.x, r.y + RH - 1, r.width, 1); q.dispose();
                }
                y += RH;
            }
            int leftEnd = y, rx = two ? pad + colW + 48 : pad, ry = two ? pad : leftEnd + 36, rw = two ? w - rx - pad : colW;
            if (draw) caps(g, "Parallel levels", rx, ry + 10, INK); ry += 24; if (draw) { g.setColor(INK); g.fillRect(rx, ry, rw, 1); } ry += 12;
            Font tf = ui(Font.PLAIN, 12), lf = mono(Font.BOLD, 12);
            for (int l = 0; l < plan.levels.size(); l++) {
                int tx0 = rx + 40, cx = tx0, cy = ry; if (draw) txt(g, "L" + (l + 1), lf, INK2, rx, cy + 16);
                for (Module m : plan.levels.get(l)) { int tw0 = sw(g, m.name(), tf) + 16; if (cx + tw0 > rx + rw && cx > tx0) { cx = tx0; cy += 28; } if (draw) tag(g, m.name(), cx, cy, tw0, INK2, INK); cx += tw0 + 6; }
                ry = cy + 34;
            }
            ry += 14; if (draw) caps(g, "Critical path", rx, ry + 10, RED); ry += 24; if (draw) { g.setColor(RED); g.fillRect(rx, ry, rw, 1); } ry += 12;
            int cx = rx, cy = ry; Font sep = ui(Font.BOLD, 14);
            for (int i = 0; i < plan.critical.size(); i++) {
                Module m = plan.critical.get(i); int tw0 = sw(g, m.name(), tf) + 16, need = tw0 + (i > 0 ? 24 : 0); boolean wrapped = false;
                if (cx + need > rx + rw && cx > rx) { cx = rx; cy += 32; wrapped = true; }
                if (i > 0 && !wrapped) { if (draw) txt(g, "\u203A", sep, RED, cx + 6, cy + 17); cx += 24; }
                if (draw) tag(g, m.name(), cx, cy, tw0, RED, INK); cx += tw0;
            }
            ry = cy + 64;
            if (draw) { txt(g, plan.parallel + "s", mono(Font.BOLD, 22), INK, rx, ry); txt(g, "in parallel, against " + plan.sequential + "s one after another", ui(Font.PLAIN, 13), INK2, rx + sw(g, plan.parallel + "s", mono(Font.BOLD, 22)) + 10, ry); }
            return Math.max(leftEnd, ry + 8) + pad;
        }
        int levelOf(Module m) { for (int i = 0; i < plan.levels.size(); i++) if (plan.levels.get(i).contains(m)) return i + 1; return 0; }
        static void tag(Graphics2D g, String s, int x, int y, int w, Color line, Color ink) {
            g.setColor(NODE); g.fillRoundRect(x, y, w, 24, 4, 4); g.setColor(line); g.setStroke(new BasicStroke(1f)); g.drawRoundRect(x, y, w, 24, 4, 4); txt(g, s, ui(Font.PLAIN, 12), ink, x + 8, y + 16);
        }
        protected void paintComponent(Graphics g0) {
            Graphics2D g = (Graphics2D) g0.create(); aa(g); int hgt = layout(g, getWidth(), true); g.dispose();
            if (hgt != getPreferredSize().height) { setPreferredSize(new Dimension(300, hgt)); revalidate(); }
        }
    }

    // ================= UI: SCHEDULE =================
    /** Sequential vs parallel, and a Gantt timeline for a chosen number of workers. Bars glide when the worker count changes. */
    static class OptPanel extends JPanel {
        Plan plan; final Stepper workers = new Stepper(2, 1, 50); final Chart chart = new Chart();
        OptPanel() {
            super(new BorderLayout()); setOpaque(false);
            JPanel top = new JPanel(new FlowLayout(FlowLayout.LEFT, 14, 12)); top.setOpaque(false); top.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createMatteBorder(0, 0, 1, 0, RULE), BorderFactory.createEmptyBorder(0, 14, 0, 0)));
            top.add(cap("Workers (parallel lanes)")); top.add(workers); workers.onChange(chart::retarget);
            add(top, BorderLayout.NORTH); add(slim(new JScrollPane(chart, ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED, ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER)));
        }
        void setPlan(Plan p) { plan = p; chart.retarget(); }
        void replay() { chart.bars.clear(); chart.fw.v = chart.fp.v = chart.mk.v = 0; chart.retarget(); }

        class Chart extends JPanel {
            final Map<String, Smooth[]> bars = new LinkedHashMap<>(); final Smooth fw = new Smooth(1), fp = new Smooth(1), mk = new Smooth(1); Schedule sch; final Pulse pulse;
            int gx0, gw, gy0 = 236; static final int LH = 28;
            Chart() {
                setOpaque(false); setPreferredSize(new Dimension(300, 600)); ToolTipManager.sharedInstance().registerComponent(this); getAccessibleContext().setAccessibleName("Schedule timeline");
                pulse = new Pulse(this, () -> {
                    boolean m = false; for (Smooth[] b : bars.values()) { m |= b[0].step(.22, .0004); m |= b[1].step(.22, .0004); m |= b[2].step(.22, .004); }
                    m |= fw.step(.22, .0004); m |= fp.step(.22, .0004); m |= mk.step(.22, .0004); return m;
                });
                addMouseMotionListener(new MouseMotionAdapter() { public void mouseMoved(MouseEvent e) { setToolTipText(tipAt(e.getPoint())); } });
            }
            void retarget() {
                if (plan == null) { bars.clear(); sch = null; repaint(); return; }
                int wk = workers.get(); sch = new Schedule(plan, wk); double seq = plan.sequential; Set<String> keep = new HashSet<>();
                for (Module m : plan.order) {
                    int[] s = sch.slot.get(m.key()); keep.add(m.key()); Smooth[] b = bars.get(m.key());
                    if (b == null) { b = new Smooth[]{new Smooth(s[1] / seq), new Smooth(0), new Smooth(s[0])}; bars.put(m.key(), b); }
                    b[0].t = s[1] / seq; b[1].t = (s[2] - s[1]) / seq; b[2].t = s[0];
                }
                bars.keySet().retainAll(keep); fw.t = mk.t = (double) sch.makespan / seq; fp.t = (double) plan.parallel / seq;
                setPreferredSize(new Dimension(300, 330 + Math.min(wk, plan.order.size()) * (LH + 6))); revalidate(); pulse.kick();
            }
            String tipAt(Point p) {
                if (plan == null || sch == null) return null;
                for (Module m : plan.order) {
                    Smooth[] b = bars.get(m.key()); if (b == null) continue; double x = gx0 + gw * b[0].v, wd = Math.max(3, gw * b[1].v), y = gy0 + b[2].v * (LH + 6) + 3;
                    if (p.x >= x && p.x <= x + wd && p.y >= y && p.y <= y + LH - 6) { int[] s = sch.slot.get(m.key()); return "<html><b>" + esc(m.name()) + "</b><br>runs " + s[1] + "s to " + s[2] + "s on worker " + (s[0] + 1) + "<br>after: " + (m.deps().isEmpty() ? "nothing" : esc(String.join(", ", m.deps()))) + "</html>"; }
                }
                return null;
            }
            static int niceStep(int seq, int gw) { double raw = Math.max(1, seq / Math.max(1.0, gw / 70.0)); for (int p = 1; ; p *= 10) for (int x : new int[]{1, 2, 5}) if (x * p >= raw) return x * p; }
            protected void paintComponent(Graphics g0) { super.paintComponent(g0); Graphics2D g = (Graphics2D) g0.create(); aa(g); draw(g, getWidth()); g.dispose(); }
            void draw(Graphics2D g, int w) {
                if (plan == null || sch == null) { txt(g, "No valid plan yet. Add modules or fix the error shown on the left.", ui(Font.PLAIN, 14), INK2, 28, 44); return; }
                int pad = 28, wk = workers.get(), seq = plan.sequential, par = plan.parallel; String wl = wk + (wk > 1 ? " workers" : " worker");
                txt(g, "With " + wl + " the build finishes in " + sch.makespan + "s", serif(Font.BOLD, 22), INK, pad, 50);
                txt(g, "Sequential " + seq + "s   \u00B7   unlimited workers " + par + "s, which is the critical path", ui(Font.PLAIN, 13), INK2, pad, 72);
                int bx = pad + 150, bw = Math.max(60, w - bx - pad - 64); String[] nm = {"Sequential", wl, "Unlimited"}, vl = {seq + "s", sch.makespan + "s", par + "s"}; double[] fr = {1, fw.v, fp.v}; Color[] cl = {new Color(0xB5AE9C), INK, RED};
                for (int i = 0; i < 3; i++) {
                    int y = 102 + i * 24; txt(g, nm[i], ui(Font.PLAIN, 13), INK, pad, y + 9); g.setColor(new Color(0xE6E0D0)); g.fillRect(bx, y, bw, 8);
                    g.setColor(cl[i]); g.fillRect(bx, y, Math.max(2, (int) (bw * fr[i])), 8); txt(g, vl[i], mono(Font.BOLD, 12), INK, bx + bw + 10, y + 9);
                }
                caps(g, "Timeline", pad, 204, INK); gx0 = pad + 40; gw = Math.max(80, w - gx0 - pad); int lanes = Math.min(wk, plan.order.size()), step = niceStep(seq, gw), end = gy0 + lanes * (LH + 6);
                for (int t = 0; t <= seq; t += step) { int x = gx0 + gw * t / seq; g.setColor(GRID); g.fillRect(x, gy0 - 6, 1, end - gy0 + 6); txt(g, t + "s", mono(Font.PLAIN, 10), FAINT, x - 4, gy0 - 12); }
                for (int i = 0; i < lanes; i++) { int y = gy0 + i * (LH + 6); g.setColor(alpha(PAPER2, 110)); g.fillRect(gx0, y, gw, LH); txt(g, "W" + (i + 1), mono(Font.BOLD, 11), INK2, pad, y + LH / 2 + 4); }
                for (Module m : plan.order) {
                    Smooth[] b = bars.get(m.key()); if (b == null) continue; boolean cr = plan.critKeys.contains(m.key());
                    double x = gx0 + gw * b[0].v, wd = Math.max(3, gw * b[1].v), y = gy0 + b[2].v * (LH + 6) + 3; Rectangle2D.Double r = new Rectangle2D.Double(x, y, wd, LH - 6);
                    g.setColor(cr ? RED : NODE); g.fill(r); g.setColor(cr ? RED : INK2); g.setStroke(new BasicStroke(1f)); g.draw(r);
                    if (wd >= 30) { Font bf = ui(Font.BOLD, 11); txt(g, clip(g.getFontMetrics(bf), m.name(), (int) wd - 10), bf, cr ? SHEET : INK, x + 6, y + (LH - 6) / 2 + 4); }
                }
                int mx = gx0 + (int) (gw * mk.v); g.setColor(INK); g.setStroke(new BasicStroke(1f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 10, new float[]{4, 3}, 0)); g.drawLine(mx, gy0 - 6, mx, end);
                String done = sch.makespan + "s"; Font df = mono(Font.BOLD, 11); txt(g, done, df, INK, Math.min(mx - sw(g, done, df) / 2, w - pad - sw(g, done, df)), end + 16);
                int yb = end + 52; caps(g, "Bottleneck", pad, yb, INK); txt(g, names(plan.critical).replace(", ", "  \u203A  "), ui(Font.BOLD, 14), INK, pad, yb + 22);
                txt(g, "Speed up only these modules to cut the total. Everything else waits for them anyway.", ui(Font.PLAIN, 13), INK2, pad, yb + 42);
            }
        }
    }

    // ================= UI: TITLE BLOCK =================
    /** The totals, set like the title block of an engineering drawing. Figures count up when they change. */
    static class TitleBlock extends JPanel {
        static final String[] L = {"Sequential", "Parallel", "Time saved", "Speedup", "Critical path"}; static final double[] WT = {1, 1, 1.25, 1, 3.4};
        final double[] cur = new double[4]; final boolean[] has = new boolean[4]; final List<DoubleFunction<String>> fmt = new ArrayList<>(Collections.nCopies(4, (DoubleFunction<String>) null)); final Tween[] tw = new Tween[4]; String crit = "";
        TitleBlock() { setOpaque(false); setPreferredSize(new Dimension(10, 64)); setBorder(BorderFactory.createMatteBorder(1, 0, 0, 0, INK)); getAccessibleContext().setAccessibleName("Build totals"); }
        void set(int i, double to, DoubleFunction<String> f) {
            fmt.set(i, f); double from = has[i] ? cur[i] : 0; has[i] = true; if (tw[i] != null) tw[i].stop();
            tw[i] = new Tween(450, p -> { cur[i] = from + (to - from) * p; repaint(); }); tw[i].play();
        }
        void setCrit(String s) { crit = s; setToolTipText(s.isEmpty() ? null : "Critical path: " + s); repaint(); }
        void clear() { Arrays.fill(has, false); for (Tween t : tw) if (t != null) t.stop(); setCrit(""); }
        protected void paintComponent(Graphics g0) {
            Graphics2D g = (Graphics2D) g0.create(); aa(g); int w = getWidth(), top = 1; double sum = 0; for (double v : WT) sum += v; double x = 0;
            Color[] col = {INK, INK, MOSS, INK, RED};
            for (int i = 0; i < 5; i++) {
                double cw = w * WT[i] / sum; int cx = (int) x; if (i > 0) { g.setColor(RULE); g.fillRect(cx, top + 10, 1, getHeight() - top - 20); }
                caps(g, L[i], cx + 18, top + 24, INK2);
                String s = i < 4 ? (has[i] ? fmt.get(i).apply(cur[i]) : "\u2013") : (crit.isEmpty() ? "\u2013" : crit); Font f = i < 4 ? mono(Font.BOLD, w < 1200 ? 17 : 20) : mono(Font.BOLD, 13);
                txt(g, clip(g.getFontMetrics(f), s, (int) cw - 32), f, col[i], cx + 18, top + 50); x += cw;
            }
            g.dispose();
        }
    }

    /** Holds the three sheets; a brief fade from paper signals that the sheet has changed. */
    static class Stage extends JPanel {
        final CardLayout cl = new CardLayout(); double fade = 0; Consumer<String> onShow;
        final Tween tw = new Tween(200, p -> { fade = 1 - p; repaint(); });
        Stage() { setLayout(cl); setOpaque(true); setBackground(SHEET); }
        void show(String n) { cl.show(this, n); tw.play(); if (onShow != null) onShow.accept(n); }
        protected void paintChildren(Graphics g0) {
            super.paintChildren(g0);
            if (fade > 0.01) { g0.setColor(alpha(SHEET, (int) (fade * 215))); g0.fillRect(0, 0, getWidth(), getHeight()); }
        }
    }

    // ================= APP =================
    static class Planner extends JPanel {
        Graph graph = new Graph(); final BuildPlannerService svc = new BuildPlannerService(); Plan plan; String sel; boolean adjusting; int hoverRow = -1;
        final DefaultTableModel model = new DefaultTableModel(new String[]{"Module", "Time", "Depends on"}, 0) { public boolean isCellEditable(int r, int c) { return false; } };
        final JTable table = new JTable(model); final List<String> rowKeys = new ArrayList<>();
        final Field fName = new Field(), fTime = new Field(), fDeps = new Field();
        final GraphPanel gp = new GraphPanel(); final OptPanel opt = new OptPanel(); final OrderView ord = new OrderView(); final Notes notes = new Notes();
        final JLabel status = new JLabel(); final TitleBlock tb = new TitleBlock(); final Heading ledgerHead = new Heading("Ledger"); final Stage stage = new Stage();
        final JPanel notesPane = new JPanel(new BorderLayout()); final Btn notesBtn = new Btn("Hide notes", Btn.TEXT); Nav nav;

        Planner() {
            super(new BorderLayout()); setBackground(PAPER); setOpaque(true);
            // ---- header: wordmark | sheets | file actions
            JPanel head = new JPanel(new GridBagLayout()); head.setOpaque(false); head.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createMatteBorder(0, 0, 1, 0, INK), BorderFactory.createEmptyBorder(0, 24, 0, 12)));
            nav = new Nav(new String[]{"Graph", "Build order", "Schedule"}, true, i -> stage.show(new String[]{"graph", "order", "sched"}[i]));
            JPanel files = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0)); files.setOpaque(false);
            Btn open = new Btn("Open CSV", Btn.TEXT), save = new Btn("Save CSV", Btn.TEXT), smp = new Btn("Load sample", Btn.LINE); files.add(open); files.add(save); files.add(smp); files.setMinimumSize(files.getPreferredSize());
            GridBagConstraints c = new GridBagConstraints(); c.gridy = 0; c.fill = GridBagConstraints.VERTICAL; c.weighty = 1; head.add(new Brand(), c);
            c.insets = new Insets(0, 16, 0, 0); head.add(nav, c); c.fill = GridBagConstraints.HORIZONTAL; c.weightx = 1; c.weighty = 0; c.insets = new Insets(0, 0, 0, 0); head.add(files, c);
            add(head, BorderLayout.NORTH); add(tb, BorderLayout.SOUTH);

            // ---- ledger (left): modules, entry form, sort strategy, status
            JPanel left = new JPanel(new GridBagLayout()); left.setOpaque(false); left.setPreferredSize(new Dimension(340, 0)); left.setBorder(BorderFactory.createMatteBorder(0, 0, 0, 1, INK));
            table.setRowHeight(32); table.setShowGrid(false); table.setIntercellSpacing(new Dimension(0, 0)); table.setBackground(PAPER); table.setFillsViewportHeight(true); table.setSelectionBackground(PAPER2);
            table.getAccessibleContext().setAccessibleName("Module ledger");
            table.setDefaultRenderer(Object.class, new DefaultTableCellRenderer() {
                boolean bar;
                public Component getTableCellRendererComponent(JTable t, Object v, boolean s, boolean f, int r, int cc) {
                    super.getTableCellRendererComponent(t, v, false, false, r, cc); bar = s && cc == 0; setOpaque(true);
                    setBackground(s ? PAPER2 : r == hoverRow ? mix(PAPER, PAPER2, .5) : PAPER); setForeground(cc == 2 ? INK2 : INK);
                    setFont(cc == 1 ? mono(Font.PLAIN, 12) : cc == 0 ? ui(Font.BOLD, 13) : ui(Font.PLAIN, 12)); setHorizontalAlignment(cc == 1 ? RIGHT : LEFT);
                    setBorder(BorderFactory.createCompoundBorder(BorderFactory.createMatteBorder(0, 0, 1, 0, GRID), BorderFactory.createEmptyBorder(0, cc == 0 ? 20 : 8, 0, 8))); return this;
                }
                protected void paintComponent(Graphics g) { super.paintComponent(g); if (bar) { g.setColor(INK); g.fillRect(0, 0, 3, getHeight() - 1); } }
            });
            table.getTableHeader().setDefaultRenderer(new DefaultTableCellRenderer() {
                public Component getTableCellRendererComponent(JTable t, Object v, boolean s, boolean f, int r, int cc) {
                    super.getTableCellRendererComponent(t, v == null ? "" : v.toString().toUpperCase(), false, false, r, cc); setOpaque(true); setBackground(PAPER); setForeground(INK2); setFont(ui(Font.BOLD, 10));
                    setBorder(BorderFactory.createCompoundBorder(BorderFactory.createMatteBorder(0, 0, 1, 0, INK), BorderFactory.createEmptyBorder(0, cc == 0 ? 20 : 8, 0, 8))); setHorizontalAlignment(cc == 1 ? RIGHT : LEFT); return this;
                }
            });
            table.getTableHeader().setPreferredSize(new Dimension(0, 28)); table.getTableHeader().setReorderingAllowed(false);
            table.getColumnModel().getColumn(0).setPreferredWidth(142); table.getColumnModel().getColumn(1).setPreferredWidth(40); table.getColumnModel().getColumn(2).setPreferredWidth(130);
            table.getSelectionModel().addListSelectionListener(e -> { int r = table.getSelectedRow(); if (!adjusting && !e.getValueIsAdjusting() && r >= 0) select(rowKeys.get(r)); });
            table.addMouseMotionListener(new MouseMotionAdapter() { public void mouseMoved(MouseEvent e) { int r = table.rowAtPoint(e.getPoint()); if (r != hoverRow) { hoverRow = r; table.repaint(); } } });
            table.addMouseListener(new MouseAdapter() { public void mouseExited(MouseEvent e) { hoverRow = -1; table.repaint(); } });
            JScrollPane ts = slim(new JScrollPane(table)); ts.getViewport().setBackground(PAPER); ts.getViewport().setOpaque(true); ts.setMinimumSize(new Dimension(100, 110));

            JPanel form = new JPanel(new GridBagLayout()); form.setOpaque(false); form.setBorder(BorderFactory.createEmptyBorder(14, 20, 16, 20));
            GridBagConstraints e = new GridBagConstraints(); e.fill = GridBagConstraints.HORIZONTAL; e.anchor = GridBagConstraints.WEST;
            e.gridx = 0; e.gridy = 0; e.weightx = 1; e.insets = new Insets(0, 0, 0, 14); form.add(cap("Module"), e); e.gridx = 1; e.weightx = 0; e.insets = new Insets(0, 0, 0, 0); form.add(cap("Time (s)"), e);
            e.gridx = 0; e.gridy = 1; e.weightx = 1; e.insets = new Insets(0, 0, 12, 14); form.add(fName, e); e.gridx = 1; e.weightx = 0; e.insets = new Insets(0, 0, 12, 0); fTime.setText("1"); fTime.setColumns(5); fTime.setFont(mono(Font.PLAIN, 14)); form.add(fTime, e);
            e.gridx = 0; e.gridy = 2; e.gridwidth = 2; e.weightx = 1; e.insets = new Insets(0, 0, 0, 0); form.add(cap("Depends on (comma separated)"), e); e.gridy = 3; e.insets = new Insets(0, 0, 16, 0); form.add(fDeps, e);
            fName.getAccessibleContext().setAccessibleName("Module name"); fTime.getAccessibleContext().setAccessibleName("Build time in seconds"); fDeps.getAccessibleContext().setAccessibleName("Dependencies, comma separated");
            fName.setToolTipText("Module name (case-insensitive)"); fTime.setToolTipText("Build time in seconds"); fDeps.setToolTipText("Dependencies, comma separated");
            Btn addB = new Btn("Add", Btn.SOLID), updB = new Btn("Update", Btn.LINE), delB = new Btn("Delete", Btn.DANGER), clrB = new Btn("Clear", Btn.LINE);
            JPanel r1 = new JPanel(new GridLayout(1, 4, 6, 0)); r1.setOpaque(false); r1.add(addB); r1.add(updB); r1.add(delB); r1.add(clrB); e.gridy = 4; e.insets = new Insets(0, 0, 0, 0); form.add(r1, e);
            for (Field f : new Field[]{fName, fTime, fDeps}) f.addActionListener(ev -> addB.doClick());

            JPanel sortWrap = new JPanel(new BorderLayout()); sortWrap.setOpaque(false); sortWrap.setBorder(BorderFactory.createEmptyBorder(8, 20, 8, 20));
            Nav sort = new Nav(new String[]{"Kahn (BFS)", "DFS post-order"}, false, i -> { svc.strategy = i == 0 ? new KahnSorter() : new DfsSorter(); refresh(); }); sortWrap.add(sort);
            status.setFont(ui(Font.PLAIN, 12)); status.setVerticalAlignment(SwingConstants.TOP); status.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createMatteBorder(1, 0, 0, 0, RULE), BorderFactory.createEmptyBorder(10, 20, 12, 20)));
            status.getAccessibleContext().setAccessibleName("Plan status"); status.setPreferredSize(new Dimension(10, 64));
            GridBagConstraints gc = new GridBagConstraints(); gc.gridx = 0; gc.weightx = 1; gc.fill = GridBagConstraints.HORIZONTAL;
            gc.gridy = 0; left.add(ledgerHead, gc); gc.gridy = 1; gc.weighty = 1; gc.fill = GridBagConstraints.BOTH; left.add(ts, gc); gc.weighty = 0; gc.fill = GridBagConstraints.HORIZONTAL;
            gc.gridy = 2; left.add(new Heading("Entry"), gc); gc.gridy = 3; left.add(form, gc); gc.gridy = 4; left.add(new Heading("Sort strategy"), gc); gc.gridy = 5; left.add(sortWrap, gc); gc.gridy = 6; left.add(status, gc);

            // ---- sheets (centre)
            JPanel gv = new JPanel(new BorderLayout()); gv.setOpaque(false);
            JPanel bar = new JPanel(new BorderLayout()); bar.setOpaque(false); bar.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createMatteBorder(0, 0, 1, 0, RULE), BorderFactory.createEmptyBorder(4, 20, 4, 10)));
            JLabel hint = new JLabel("Click a module to see what it affects  \u00B7  drag to move  \u00B7  scroll to zoom  \u00B7  drag the sheet to pan"); hint.setFont(ui(Font.PLAIN, 12)); hint.setForeground(INK2);
            Btn fit = new Btn("Fit view", Btn.TEXT); fit.addActionListener(ev -> gp.fit()); notesBtn.addActionListener(ev -> setNotesVisible(!notesPane.isVisible()));
            JPanel tools = new JPanel(new FlowLayout(FlowLayout.RIGHT, 4, 0)); tools.setOpaque(false); tools.add(fit); tools.add(notesBtn); bar.add(hint); bar.add(tools, BorderLayout.EAST); hint.setMinimumSize(new Dimension(0, 0));
            notesPane.setOpaque(false); notesPane.setPreferredSize(new Dimension(300, 0)); notesPane.setBorder(BorderFactory.createMatteBorder(0, 1, 0, 0, RULE));
            JPanel npad = new JPanel(new BorderLayout()); npad.setOpaque(false); npad.setBorder(BorderFactory.createEmptyBorder(16, 20, 14, 10)); npad.add(slim(new JScrollPane(notes)));
            notesPane.add(new Heading("Impact notes"), BorderLayout.NORTH); notesPane.add(npad);
            gv.add(bar, BorderLayout.NORTH); gv.add(gp); gv.add(notesPane, BorderLayout.EAST);
            stage.add(gv, "graph"); stage.add(slim(new JScrollPane(ord)), "order"); stage.add(opt, "sched");
            stage.onShow = n -> { if (n.equals("order")) ord.replay(); else if (n.equals("sched")) opt.replay(); };
            JPanel body = new JPanel(new BorderLayout()); body.setOpaque(false); body.add(left, BorderLayout.WEST); body.add(stage); add(body);

            // ---- actions
            gp.onSelect = this::select; ord.onPick = this::select;
            addB.addActionListener(ev -> act(() -> { graph.add(readForm()); refresh(); }));
            updB.addActionListener(ev -> act(() -> {
                if (sel == null) throw new InvalidInputException("Select a module first"); Module m = readForm();
                if (!m.key().equals(sel) && graph.mods.containsKey(m.key())) throw new DuplicateModuleException(m.name(), graph.mods.get(m.key()).name());
                LinkedHashMap<String, Module> n = new LinkedHashMap<>(); for (Map.Entry<String, Module> en : graph.mods.entrySet()) if (en.getKey().equals(sel)) n.put(m.key(), m); else n.put(en.getKey(), en.getValue());
                graph.mods.clear(); graph.mods.putAll(n); sel = m.key(); refresh();
            }));
            delB.addActionListener(ev -> act(() -> { if (sel == null) throw new InvalidInputException("Select a module first"); graph.mods.remove(sel); sel = null; refresh(); }));
            clrB.addActionListener(ev -> act(() -> { graph.mods.clear(); sel = null; refresh(); }));
            smp.addActionListener(ev -> act(() -> { graph = parseCsv(new BufferedReader(new StringReader(SAMPLE))); sel = null; refresh(); gp.playIntro(); }));
            open.addActionListener(ev -> act(() -> {
                JFileChooser fc = new JFileChooser(); if (fc.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) return;
                try (BufferedReader br = new BufferedReader(new FileReader(fc.getSelectedFile()))) { graph = parseCsv(br); } sel = null; refresh(); gp.playIntro();
            }));
            save.addActionListener(ev -> act(() -> {
                JFileChooser fc = new JFileChooser(); if (fc.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) return;
                try (BufferedWriter w = new BufferedWriter(new FileWriter(fc.getSelectedFile()))) {
                    w.write("# name,buildTime,dependencies\n");
                    for (Module m : graph.mods.values()) w.write(m.name() + "," + m.time() + "," + String.join(";", m.deps()) + "\n");
                }
            }));
            table.getInputMap().put(KeyStroke.getKeyStroke("DELETE"), "del"); table.getActionMap().put("del", new AbstractAction() { public void actionPerformed(ActionEvent ev) { delB.doClick(); } });
            int mask = System.getProperty("os.name", "").toLowerCase().contains("mac") ? InputEvent.META_DOWN_MASK : InputEvent.CTRL_DOWN_MASK;
            for (int i = 0; i < 3; i++) { final int idx = i; KeyStroke ks = KeyStroke.getKeyStroke(KeyEvent.VK_1 + i, mask); getInputMap(WHEN_IN_FOCUSED_WINDOW).put(ks, "sheet" + i); getActionMap().put("sheet" + i, new AbstractAction() { public void actionPerformed(ActionEvent ev) { nav.select(idx); } }); }
            refresh();
        }
        void setNotesVisible(boolean v) { notesPane.setVisible(v); notesBtn.setText(v ? "Hide notes" : "Show notes"); revalidate(); repaint(); }
        interface Act { void run() throws Exception; }
        void act(Act a) { try { a.run(); } catch (BuildPlannerException e) { say(e.getMessage(), true); } catch (Exception e) { say("File error: " + e.getMessage(), true); } }
        Module readForm() {
            int t; try { t = Integer.parseInt(fTime.getText().trim()); } catch (NumberFormatException ex) { throw new InvalidInputException("Build time must be a whole number"); }
            return new Module(fName.getText(), t, Arrays.asList(fDeps.getText().split(",")));
        }
        void say(String m, boolean err) {
            status.setForeground(err ? RED : MOSS);
            status.setText("<html><body style='width:268px'>" + (err ? "\u25B2 " : "\u25CF ") + esc(m) + "</body></html>");
        }
        void stats() {
            if (plan == null) { tb.clear(); return; }
            int saved = plan.sequential - plan.parallel; String pct = String.format(Locale.ROOT, "%.1f%%", 100.0 * saved / plan.sequential);
            tb.set(0, plan.sequential, v -> Math.round(v) + "s"); tb.set(1, plan.parallel, v -> Math.round(v) + "s"); tb.set(2, saved, v -> Math.round(v) + "s (" + pct + ")");
            tb.set(3, (double) plan.sequential / plan.parallel, v -> String.format(Locale.ROOT, "%.2fx", v)); tb.setCrit(names(plan.critical).replace(", ", " \u203A "));
        }
        void refresh() {
            adjusting = true; model.setRowCount(0); rowKeys.clear();
            for (Module m : graph.mods.values()) { model.addRow(new Object[]{m.name(), m.time() + "s", String.join(", ", m.deps())}); rowKeys.add(m.key()); }
            adjusting = false; plan = null; Set<String> cyc = new HashSet<>(); String msg = graph.mods.isEmpty() ? "No modules yet. Add one or load the sample." : "Plan OK. " + graph.mods.size() + " modules.", err = null;
            try { if (!graph.mods.isEmpty()) plan = svc.plan(graph); }
            catch (CircularDependencyException e) { for (String n : e.cycle) cyc.add(Module.key(n)); err = e.getMessage(); }
            catch (BuildPlannerException e) { err = e.getMessage(); }
            say(err != null ? err : msg, err != null); ledgerHead.right = graph.mods.size() + (graph.mods.size() == 1 ? " module" : " modules"); ledgerHead.repaint();
            gp.setData(graph, plan, cyc); opt.setPlan(plan); ord.setPlan(plan, svc.strategy.label()); stats(); select(sel);
        }
        void select(String key) {
            if (key != null && !graph.mods.containsKey(key)) key = null;
            sel = key; ord.sel = key; ord.repaint(); adjusting = true; int row = key == null ? -1 : rowKeys.indexOf(key);
            if (row >= 0) { table.setRowSelectionInterval(row, row); Module m = graph.mods.get(key); fName.setText(m.name()); fTime.setText(String.valueOf(m.time())); fDeps.setText(String.join(", ", m.deps())); } else table.clearSelection();
            adjusting = false;
            ImpactResult r = key != null && plan != null ? new ImpactResult(graph, plan, key) : null;
            gp.setSelection(key, r == null ? Map.of() : r.dist); notesFor(key, r);
        }
        void notesFor(String key, ImpactResult r) {
            notes.clear();
            if (r == null) { notes.add("Nothing selected", serif(Font.BOLD, 20), INK, 0); notes.add("Click a module in the graph or the ledger. Every module that must be rebuilt is marked on the sheet.", ui(Font.PLAIN, 13), INK2, 6); notes.setCaretPosition(0); return; }
            int others = graph.mods.size() - 1, aff = r.dist.size() - 1;
            notes.add("CHANGED", ui(Font.BOLD, 10), INK2, 0); notes.add(graph.mods.get(key).name(), serif(Font.BOLD, 24), INK, 2);
            notes.add("Affects " + aff + " of " + others + " modules" + (others > 0 ? String.format(Locale.ROOT, " (%.0f%%)", 100.0 * aff / others) : ""), ui(Font.PLAIN, 13), INK, 4);
            TreeMap<Integer, List<String>> by = new TreeMap<>(); String far = key;
            for (Map.Entry<String, Integer> en : r.dist.entrySet()) {
                if (en.getValue() == 0) continue; by.computeIfAbsent(en.getValue(), x -> new ArrayList<>()).add(graph.mods.get(en.getKey()).name()); if (en.getValue() > r.dist.get(far)) far = en.getKey();
            }
            for (Map.Entry<Integer, List<String>> en : by.entrySet()) { notes.add((en.getKey() + " STEP" + (en.getKey() > 1 ? "S" : "") + " AWAY"), ui(Font.BOLD, 10), INK2, 16); notes.add(String.join(", ", en.getValue()), ui(Font.PLAIN, 13), INK, 2); }
            if (aff == 0) notes.add("Nothing depends on this module.", ui(Font.PLAIN, 13), INK2, 14);
            else {
                LinkedList<String> chain = new LinkedList<>(); for (String c = far; c != null; c = r.parent.get(c)) chain.addFirst(graph.mods.get(c).name());
                notes.add("WHY " + graph.mods.get(far).name().toUpperCase() + "?", ui(Font.BOLD, 10), INK2, 16); notes.add(String.join(" \u203A ", chain), mono(Font.PLAIN, 12), INK, 2);
            }
            notes.add("REBUILD", ui(Font.BOLD, 10), INK2, 16);
            notes.add(String.format(Locale.ROOT, "%d modules%nsequential   %ds%nparallel     %ds%nfull build   %ds (parallel)", aff + 1, r.seq, r.par, plan.parallel), mono(Font.PLAIN, 12), INK, 2);
            notes.setCaretPosition(0);
        }
    }

    static class App extends JFrame {
        App() {
            super("Dependency Resolution & Build Order Planning System");
            setDefaultCloseOperation(EXIT_ON_CLOSE); Dimension sc = Toolkit.getDefaultToolkit().getScreenSize();
            setSize(Math.min(1440, sc.width - 40), Math.min(880, sc.height - 60)); setMinimumSize(new Dimension(1000, 640)); setLocationRelativeTo(null);
            Planner p = new Planner(); setContentPane(p); p.setNotesVisible(getWidth() >= 1240);
        }
    }

    public static void main(String[] args) {
        System.setProperty("awt.useSystemAAFontSettings", "on"); System.setProperty("swing.aatext", "true");
        UIManager.put("ToolTip.background", INK); UIManager.put("ToolTip.foreground", SHEET); UIManager.put("ToolTip.font", ui(Font.PLAIN, 12));
        UIManager.put("ToolTip.border", BorderFactory.createEmptyBorder(5, 9, 5, 9));
        SwingUtilities.invokeLater(() -> new App().setVisible(true));
    }
}
