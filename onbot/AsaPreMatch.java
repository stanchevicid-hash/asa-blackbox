// ASA Black Box library file. "Remove ASA" in the ASA Black Box program deletes it; keep your own code in other files.
package org.firstinspires.ftc.teamcode;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The pure-Java half of the "Pre-match" mode (no FTC SDK, so it is tested on a laptop):
 *
 * 1. Code vs configuration: finds every hardware lookup in the team's OnBot Java code
 *    ({@code hardwareMap.get(DcMotor.class, "left")}, {@code hardwareMap.dcMotor.get("left")}...) so the robot can say
 *    "your code asks for 'left', the configuration has no such device" before INIT crashes with
 *    "Unable to find a hardware device with name...".
 * 2. Last match: turns a recording's events (WARNING / CRITICAL rules) into a short list of problems.
 */
public final class AsaPreMatch {

    private AsaPreMatch() {}

    // ------------------------------------------------------------------ 1. code vs configuration

    /** One hardware lookup in the team's code. */
    public static final class Use {
        /** File name and 1-based line. */
        public final String file;
        public final int line;
        /** The class asked for as written ("DcMotorEx", "com.x.Foo"), or "" when any type will do. */
        public final String type;
        /** The device name, or null when it is computed (a variable we cannot follow): then it is not checked. */
        public final String name;
        /** The name argument as written, for "not checked" lines. */
        public final String arg;
        /** The file's imports, to resolve {@link #type} to a class on the robot. */
        public final List<String> imports;
        /** The file is an @Disabled OpMode: it cannot crash a match by itself. */
        public final boolean disabled;

        Use(String file, int line, String type, String name, String arg, List<String> imports, boolean disabled) {
            this.file = file; this.line = line; this.type = type; this.name = name; this.arg = arg;
            this.imports = imports; this.disabled = disabled;
        }
    }

    /** What the robot's active configuration has (implemented on the robot over HardwareMap.getAllNames()). */
    public interface Config {
        /** Every device name in the active configuration. */
        Collection<String> names();
        /**
         * Whether a device with this name has a type the code can use: TRUE / FALSE, or null when the type cannot be
         * resolved on the robot (then only the name is checked).
         */
        Boolean fits(Use use);
        /** The configured type of a device, for "it is a Servo" (or "" if unknown). */
        String typeOf(String name);
    }

    public enum Status { OK, MISSING, WRONG_TYPE, UNCHECKED }

    public static final class Finding {
        public final Use use;
        public final Status status;
        /** A configured name that looks like the one asked for ("leftLift" for "LeftLift"), or null. */
        public final String similar;
        /** For WRONG_TYPE: the configured type. */
        public final String actual;
        Finding(Use use, Status status, String similar, String actual) {
            this.use = use; this.status = status; this.similar = similar; this.actual = actual;
        }
    }

    // a receiver that is a HardwareMap by its usual names: hardwareMap, hwMap, ahwMap (FTC samples), map, hw
    private static final String MAP = "(?:\\b\\w*[Mm]ap|\\bhw)\\s*\\.\\s*";
    private static final Pattern GET_CLASS = Pattern.compile(MAP + "get\\s*\\(\\s*([A-Za-z_][\\w.]*)\\s*\\.\\s*class\\s*,\\s*([^()]+?|[^()]*\\([^()]*\\)[^()]*)\\s*\\)");
    // get("name") alone: only on a receiver named like a HardwareMap (a team's own colorMap.get("red") is a plain Map)
    private static final Pattern GET_NAME = Pattern.compile("\\b(?:hardwareMap|hwMap|ahwMap|hwmap)\\s*\\.\\s*get\\s*\\(\\s*(\"(?:\\\\.|[^\"\\\\])*\")\\s*\\)");
    private static final Pattern GET_LEGACY = Pattern.compile(MAP + "(dcMotor|servo|crservo|crServo|digitalChannel|analogInput|touchSensor|colorSensor|voltageSensor|"
            + "opticalDistanceSensor|led|servoController|dcMotorController|i2cDevice|i2cDeviceSynch|lightSensor|irSeekerSensor|"
            + "ultrasonicSensor|gyroSensor|compassSensor|accelerationSensor)\\s*\\.\\s*get\\s*\\(\\s*([^()]+?)\\s*\\)");
    private static final Pattern CONST = Pattern.compile("\\bString\\s+([A-Za-z_]\\w*)\\s*=\\s*(\"(?:\\\\.|[^\"\\\\])*\")\\s*;");
    private static final Pattern IMPORT = Pattern.compile("^\\s*import\\s+(?:static\\s+)?([\\w.]+(?:\\.\\*)?)\\s*;", Pattern.MULTILINE);
    private static final Map<String, String> LEGACY = new HashMap<String, String>();
    static {
        String[][] t = {{"dcMotor", "DcMotor"}, {"servo", "Servo"}, {"crservo", "CRServo"}, {"crServo", "CRServo"},
                {"digitalChannel", "DigitalChannel"}, {"analogInput", "AnalogInput"}, {"touchSensor", "TouchSensor"},
                {"colorSensor", "ColorSensor"}, {"voltageSensor", "VoltageSensor"}, {"led", "LED"},
                {"opticalDistanceSensor", "OpticalDistanceSensor"}};
        for (String[] p : t) LEGACY.put(p[0], p[1]);
    }

    /** Java code with comments blanked out (strings kept, every newline kept so line numbers stay right). */
    static String stripComments(String s) {
        StringBuilder o = new StringBuilder(s.length());
        int n = s.length();
        for (int i = 0; i < n; i++) {
            char c = s.charAt(i);
            if (c == '"' || c == '\'') {                       // string or char literal: copy as is
                o.append(c);
                for (i++; i < n; i++) {
                    char d = s.charAt(i);
                    o.append(d);
                    if (d == '\\' && i + 1 < n) { o.append(s.charAt(++i)); continue; }
                    if (d == c || d == '\n') break;
                }
            } else if (c == '/' && i + 1 < n && s.charAt(i + 1) == '/') {
                while (i < n && s.charAt(i) != '\n') { o.append(' '); i++; }
                if (i < n) o.append('\n');
            } else if (c == '/' && i + 1 < n && s.charAt(i + 1) == '*') {
                o.append("  ");
                for (i += 2; i < n && !(s.charAt(i) == '*' && i + 1 < n && s.charAt(i + 1) == '/'); i++) o.append(s.charAt(i) == '\n' ? '\n' : ' ');
                if (i < n) { o.append("  "); i++; }
            } else o.append(c);
        }
        return o.toString();
    }

    /** String constants of one file ("String LEFT = \"left\";"), for names passed as a constant. */
    static Map<String, String> constants(String code) {
        Map<String, String> m = new HashMap<String, String>();
        Matcher c = CONST.matcher(code);
        while (c.find()) m.put(c.group(1), unquote(c.group(2)));
        return m;
    }

    /** All hardware lookups of one file. {@code shared}: constants from every team file (Constants.LEFT). */
    public static List<Use> scan(String file, String source, Map<String, String> shared) {
        String code = stripComments(source);
        List<String> imports = new ArrayList<String>();
        Matcher im = IMPORT.matcher(code);
        while (im.find()) imports.add(im.group(1));
        boolean disabled = code.contains("@Disabled");
        Map<String, String> own = constants(code);
        List<Use> out = new ArrayList<Use>();
        Matcher m = GET_CLASS.matcher(code);
        while (m.find()) out.add(use(file, code, m.start(), m.group(1), m.group(2), imports, disabled, own, shared));
        m = GET_NAME.matcher(code);
        while (m.find()) out.add(use(file, code, m.start(), "", m.group(1), imports, disabled, own, shared));
        m = GET_LEGACY.matcher(code);
        while (m.find()) {
            String t = LEGACY.get(m.group(1));
            out.add(use(file, code, m.start(), t == null ? "" : t, m.group(2), imports, disabled, own, shared));
        }
        java.util.Collections.sort(out, new java.util.Comparator<Use>() {
            public int compare(Use a, Use b) { return a.line - b.line; }
        });
        return out;
    }

    private static Use use(String file, String code, int at, String type, String arg, List<String> imports, boolean disabled,
                           Map<String, String> own, Map<String, String> shared) {
        int line = 1;
        for (int i = 0; i < at; i++) if (code.charAt(i) == '\n') line++;
        arg = arg.trim();
        String name = null;
        if (arg.matches("\"(?:\\\\.|[^\"\\\\])*\"")) name = unquote(arg);
        else if (arg.matches("[A-Za-z_][\\w.]*")) {               // a constant: LEFT, Constants.LEFT, RobotConfig.Names.LEFT
            String last = arg.substring(arg.lastIndexOf('.') + 1);
            name = own.containsKey(last) ? own.get(last) : shared.get(last);
        }
        return new Use(file, line, type, name, arg, imports, disabled);
    }

    private static String unquote(String q) {
        return q.substring(1, q.length() - 1).replace("\\\"", "\"").replace("\\\\", "\\");
    }

    /**
     * Every hardware lookup in the team's OnBot Java code under {@code javaSrc} (/sdcard/FIRST/java/src on the robot).
     * ASA's own files (the org/asa folders, or a first line with {@code mark}) are skipped.
     */
    public static List<Use> scanFolder(File javaSrc, String mark) {
        List<File> files = new ArrayList<File>();
        collect(javaSrc, files);
        Map<String, String> texts = new LinkedHashMap<String, String>(), shared = new HashMap<String, String>();
        for (File f : files) {
            String text = read(f);
            if (text == null || (mark != null && text.startsWith(mark))) continue;
            texts.put(f.getName(), text);
            shared.putAll(constants(stripComments(text)));
        }
        List<Use> out = new ArrayList<Use>();
        for (Map.Entry<String, String> e : texts.entrySet()) out.addAll(scan(e.getKey(), e.getValue(), shared));
        return out;
    }

    private static void collect(File dir, List<File> out) {
        File[] fs = dir.listFiles();
        if (fs == null) return;
        for (File f : fs) {
            if (f.isDirectory()) { if (!f.getPath().replace('\\', '/').endsWith("org/asa")) collect(f, out); }
            else if (f.getName().endsWith(".java")) out.add(f);
        }
    }

    private static String read(File f) {
        if (f.length() > 1000000) return null;                     // not hand-written code
        try {
            BufferedReader r = new BufferedReader(new InputStreamReader(new FileInputStream(f), "UTF-8"));
            try {
                StringBuilder b = new StringBuilder();
                for (String l; (l = r.readLine()) != null; ) b.append(l).append('\n');
                return b.toString();
            } finally { r.close(); }
        } catch (Exception e) { return null; }
    }

    /** Checks each lookup against the configuration. */
    public static List<Finding> check(List<Use> uses, Config cfg) {
        Collection<String> names = cfg.names();
        List<Finding> out = new ArrayList<Finding>();
        for (Use u : uses) {
            if (u.name == null) { out.add(new Finding(u, Status.UNCHECKED, null, null)); continue; }
            if (!names.contains(u.name)) { out.add(new Finding(u, Status.MISSING, similar(u.name, names), null)); continue; }
            Boolean fits = u.type.isEmpty() ? Boolean.TRUE : cfg.fits(u);
            out.add(fits != null && !fits ? new Finding(u, Status.WRONG_TYPE, null, cfg.typeOf(u.name)) : new Finding(u, Status.OK, null, null));
        }
        return out;
    }

    /**
     * Files of which no checkable name is in the configuration (at least 2 names): most likely a program written for
     * another configuration or robot, so one line for the file instead of a red line per name. File -> how many names.
     */
    public static Map<String, Integer> otherConfigFiles(List<Finding> fs) {
        Map<String, int[]> n = new LinkedHashMap<String, int[]>();   // [checkable, missing]
        for (Finding f : fs) {
            if (f.status == Status.UNCHECKED) continue;
            int[] c = n.get(f.use.file);
            if (c == null) n.put(f.use.file, c = new int[2]);
            c[0]++;
            if (f.status == Status.MISSING) c[1]++;
        }
        Map<String, Integer> out = new LinkedHashMap<String, Integer>();
        for (Map.Entry<String, int[]> e : n.entrySet()) if (e.getValue()[0] >= 2 && e.getValue()[1] == e.getValue()[0]) out.put(e.getKey(), e.getValue()[0]);
        return out;
    }

    /** A configured name close to the one asked for: other case, spaces, or 1-2 letters off. Null if none. */
    static String similar(String name, Collection<String> names) {
        String best = null;
        int bestD = Integer.MAX_VALUE;
        for (String n : names) {
            int d = n.equalsIgnoreCase(name) || n.trim().equals(name.trim()) ? 0 : distance(n.toLowerCase(), name.toLowerCase());
            if (d < bestD) { bestD = d; best = n; }
        }
        int limit = name.length() >= 8 ? 2 : name.length() >= 4 ? 1 : 0;
        return bestD <= limit || (best != null && bestD == 0) ? best : null;
    }

    private static int distance(String a, String b) {
        int[] prev = new int[b.length() + 1], cur = new int[b.length() + 1];
        for (int j = 0; j <= b.length(); j++) prev[j] = j;
        for (int i = 1; i <= a.length(); i++) {
            cur[0] = i;
            for (int j = 1; j <= b.length(); j++)
                cur[j] = Math.min(Math.min(cur[j - 1] + 1, prev[j] + 1), prev[j - 1] + (a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1));
            int[] t = prev; prev = cur; cur = t;
        }
        return prev[b.length()];
    }

    // ------------------------------------------------------------------ 2. last match

    /** One kind of problem in a recording: a rule, how often it fired and when first. */
    public static final class Problem {
        /** The rule's kind: "stall", "encoder-lost", "not-responding", "brownout", "crash"... */
        public final String kind;
        /** What it is about: a motor, hub or gamepad name ("" for robot-wide ones like brownout). */
        public final String subject;
        public final boolean critical;
        public int count;
        /** Seconds from the start of the recording. */
        public final double first;
        Problem(String kind, String subject, boolean critical, double first) {
            this.kind = kind; this.subject = subject; this.critical = critical; this.first = first; this.count = 1;
        }
    }

    // rule names end with one of these (BlackBox and FtcBlackBox): "<motor>-stall", "<hub>-not-responding"...
    static final String[] KINDS = {"encoder-lost", "not-responding", "disconnected", "frozen", "stall", "drags", "hot",
            "brownout", "slow-loop", "loop-pause", "battery-low-at-start", "zeroed"};

    /** The problems of one recording, from its "<session>.events.csv"; critical ones first, then by time. */
    public static List<Problem> summarize(File eventsCsv) {
        List<Problem> out = new ArrayList<Problem>();
        Map<String, Problem> byKey = new HashMap<String, Problem>();
        try {
            BufferedReader r = new BufferedReader(new InputStreamReader(new FileInputStream(eventsCsv), "UTF-8"));
            try {
                for (String l; (l = r.readLine()) != null; ) {
                    String[] p = l.split(",", 3);
                    if (p.length < 3) continue;
                    boolean crit = p[1].equals("CRITICAL"), crash = p[1].equals("CRASH");
                    if (!crit && !p[1].equals("WARNING") && !crash) continue;
                    double t;
                    try { t = Double.parseDouble(p[0]); } catch (NumberFormatException e) { continue; }
                    String rule = crash ? "crash" : p[2].trim().split(" ", 2)[0];
                    String kind = rule, subject = "";
                    for (String k : KINDS)
                        if (rule.equals(k) || rule.endsWith("-" + k)) {
                            kind = k;
                            subject = rule.length() > k.length() ? rule.substring(0, rule.length() - k.length() - 1) : "";
                            break;
                        }
                    String key = kind + "|" + subject;
                    Problem e = byKey.get(key);
                    if (e != null) { e.count++; continue; }
                    e = new Problem(kind, subject, crit || crash, t);
                    byKey.put(key, e);
                    out.add(e);
                }
            } finally { r.close(); }
        } catch (Exception ignored) {}
        java.util.Collections.sort(out, new java.util.Comparator<Problem>() {
            public int compare(Problem a, Problem b) {
                if (a.critical != b.critical) return a.critical ? -1 : 1;
                return Double.compare(a.first, b.first);
            }
        });
        return out;
    }
}
