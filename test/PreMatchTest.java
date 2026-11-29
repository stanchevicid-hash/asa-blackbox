import org.asa.tools.blackbox.AsaPreMatch;
import org.asa.tools.blackbox.AsaPreMatch.Finding;
import org.asa.tools.blackbox.AsaPreMatch.Status;
import org.asa.tools.blackbox.AsaPreMatch.Use;

import java.io.File;
import java.io.FileWriter;
import java.nio.file.Files;
import java.util.*;

/** Pre-match: code vs configuration, and the last match's problems. Pure Java: java -cp out PreMatchTest */
public class PreMatchTest {
    static int failed = 0;
    static void check(boolean ok, String what) { System.out.println((ok ? "  ok   " : "  FAIL ") + what); if (!ok) failed++; }

    /** A configuration: name -> type; a type "fits" when the code's simple class name equals it or is its family. */
    static AsaPreMatch.Config config(final Map<String, String> cfg) {
        return new AsaPreMatch.Config() {
            public Collection<String> names() { return cfg.keySet(); }
            public Boolean fits(Use u) {
                String t = u.type.substring(u.type.lastIndexOf('.') + 1), have = cfg.get(u.name);
                if (t.equals("Unknown")) return null;
                return have.equals(t) || (t.startsWith("DcMotor") && have.startsWith("DcMotor")) || t.equals("HardwareDevice");
            }
            public String typeOf(String name) { return cfg.get(name); }
        };
    }

    static Finding find(List<Finding> fs, String arg) {
        for (Finding f : fs) if (f.use.arg.equals(arg)) return f;
        return null;
    }

    public static void main(String[] a) throws Exception {
        Map<String, String> cfg = new LinkedHashMap<String, String>();
        cfg.put("leftFront", "DcMotor"); cfg.put("rightFront", "DcMotor"); cfg.put("leftLift", "DcMotor");
        cfg.put("claw", "Servo"); cfg.put("imu", "IMU"); cfg.put("frontLeft ", "DcMotor");

        System.out.println("CODE VS CONFIGURATION");
        String teleop = "package org.firstinspires.ftc.teamcode;\n"
                + "import com.qualcomm.robotcore.hardware.*;\n"
                + "/* a block comment\n   over two lines */\n"
                + "@TeleOp public class Drive extends LinearOpMode {\n"
                + "  static final String LIFT = \"leftLift\";\n"
                + "  public void runOpMode() {\n"
                + "    DcMotor lf = hardwareMap.get(DcMotor.class, \"leftFront\");\n"         // line 8: ok
                + "    DcMotorEx rf = hardwareMap.get(DcMotorEx.class, \"rightfront\");\n"    // 9: missing, similar rightFront
                + "    DcMotor lift = hardwareMap.get(DcMotor.class, LIFT);\n"               // 10: constant -> ok
                + "    DcMotor claw = hardwareMap.get(DcMotor.class, \"claw\");\n"            // 11: wrong type (Servo)
                + "    Servo s = hardwareMap.servo.get(\"wrist\");\n"                         // 12: legacy, missing
                + "    // DcMotor old = hardwareMap.get(DcMotor.class, \"oldMotor\");\n"      // 13: comment: ignored
                + "    String n = \"arm\" + 1; DcMotor arm = hardwareMap.get(DcMotor.class, n);\n"   // 14: unchecked
                + "    Integer red = colorMap.get(\"red\");\n"                                // 15: a plain Map: ignored
                + "    DcMotor fl = hwMap.get(DcMotor.class, Names.FRONT_LEFT);\n"            // 16: shared constant, trailing space in config
                + "    IMU imu = hardwareMap.get(IMU.class, \"imu\");\n"                      // 17: ok
                + "    Object x = hardwareMap.get(Unknown.class, \"claw\");\n"                // 18: unknown type -> name only: ok
                + "  }\n}\n";
        String names = "package org.firstinspires.ftc.teamcode;\npublic class Names { public static final String FRONT_LEFT = \"frontLeft\"; }\n";
        Map<String, String> shared = new HashMap<String, String>();
        shared.put("FRONT_LEFT", "frontLeft");
        List<Use> uses = AsaPreMatch.scan("Drive.java", teleop, shared);
        check(uses.size() == 9, "9 lookups found, the commented one and colorMap.get skipped (found " + uses.size() + ")");
        List<Finding> fs = AsaPreMatch.check(uses, config(cfg));
        Finding f;
        f = find(fs, "\"leftFront\""); check(f.status == Status.OK && f.use.line == 8, "leftFront: ok, line 8 (block comment kept the line count)");
        f = find(fs, "\"rightfront\""); check(f.status == Status.MISSING && "rightFront".equals(f.similar), "rightfront: missing, did you mean rightFront");
        f = find(fs, "LIFT"); check(f.status == Status.OK && "leftLift".equals(f.use.name), "a constant in the same file is followed");
        f = find(fs, "\"claw\""); check(f != null && f.status == Status.WRONG_TYPE && "Servo".equals(f.actual), "claw asked as DcMotor but configured as Servo");
        f = find(fs, "\"wrist\""); check(f.status == Status.MISSING && f.use.type.equals("Servo"), "hardwareMap.servo.get(\"wrist\"): legacy form, missing");
        f = find(fs, "n"); check(f.status == Status.UNCHECKED, "a name built at runtime is reported as not checked");
        f = find(fs, "Names.FRONT_LEFT"); check(f.status == Status.MISSING && "frontLeft ".equals(f.similar), "a constant from another file; config has 'frontLeft ' with a space: found as similar");
        f = find(fs, "\"imu\""); check(f.status == Status.OK, "imu: ok");
        int unknownOk = 0;
        for (Finding x : fs) if (x.use.type.equals("Unknown") && x.status == Status.OK) unknownOk++;
        check(unknownOk == 1, "a class the robot cannot resolve: only the name is checked");

        System.out.println("FOLDER SCAN: team files only, @Disabled flagged");
        File src = Files.createTempDirectory("pm").toFile();
        File team = new File(src, "org/firstinspires/ftc/teamcode");
        team.mkdirs();
        write(new File(team, "Drive.java"), teleop);
        write(new File(team, "Names.java"), names);
        write(new File(team, "Old.java"), "@Disabled @TeleOp class Old { void x() { hardwareMap.get(DcMotor.class, \"gone\"); } }");
        write(new File(team, "BlackBox.java"), "// ASA MARK\nclass BlackBox { void x() { hardwareMap.get(DcMotor.class, \"asaOnly\"); } }");
        write(new File(src, "org/asa/tools/ftc/Ftc.java"), "class Ftc { void x() { hardwareMap.get(DcMotor.class, \"asaPkg\"); } }");
        List<Use> all = AsaPreMatch.scanFolder(src, "// ASA MARK");
        boolean gone = false, asa = false, sharedOk = false;
        for (Use u : all) {
            if ("gone".equals(u.name)) gone = u.disabled;
            if ("asaOnly".equals(u.name) || "asaPkg".equals(u.name)) asa = true;
            if (u.arg.equals("Names.FRONT_LEFT")) sharedOk = "frontLeft".equals(u.name);
        }
        check(gone, "a lookup in an @Disabled OpMode is marked disabled");
        check(!asa, "ASA's own files (marked, or in org/asa) are not scanned");
        check(sharedOk, "a constant defined in another team file is followed");

        System.out.println("A PROGRAM FOR ANOTHER CONFIGURATION: one line, not a red line per name");
        // as on our robot: config "stefan" has leftFront..rightBack; op_01.java was written for MotorFL..MotorBR
        Map<String, String> stefan = new LinkedHashMap<String, String>();
        for (String n : new String[]{"leftFront", "rightFront", "leftBack", "rightBack"}) stefan.put(n, "DcMotor");
        stefan.put("Webcam 1", "WebcamName");
        List<Use> robot = new ArrayList<Use>();
        robot.addAll(AsaPreMatch.scan("BallTrackerAuto.java", "class B { void x() { hardwareMap.get(DcMotor.class, \"leftFront\"); hardwareMap.get(DcMotor.class, \"rightBack\"); hardwareMap.get(WebcamName.class, \"Webcam 1\"); } }", shared));
        robot.addAll(AsaPreMatch.scan("op_01.java", "class O { void x() { hardwareMap.get(DcMotor.class, \"MotorFL\"); hardwareMap.get(DcMotor.class, \"MotorFR\"); hardwareMap.get(Servo.class, \"ServoSpindexer\"); } }", shared));
        robot.addAll(AsaPreMatch.scan("Typo.java", "class T { void x() { hardwareMap.get(DcMotor.class, \"leftFront\"); hardwareMap.get(DcMotor.class, \"rigthBack\"); } }", shared));
        Map<String, Integer> other = AsaPreMatch.otherConfigFiles(AsaPreMatch.check(robot, config(stefan)));
        check(other.size() == 1 && other.get("op_01.java") == 3, "op_01.java: none of 3 names here -> another robot's program");
        check(!other.containsKey("Typo.java"), "Typo.java: leftFront found, rigthBack not -> a real mistake, stays red");

        System.out.println("SIMILAR NAMES: helpful, never wild");
        Set<String> cfgNames = new HashSet<String>(Arrays.asList("leftLift", "intake", "arm"));
        check("leftLift".equals(similarOf("leftlift", cfgNames)), "other letter case");
        check("intake".equals(similarOf("intak", cfgNames)), "one letter missing");
        check("arm".equals(similarOf("arms", cfgNames)), "one extra letter: 'arms' -> did you mean 'arm'");
        check(similarOf("ar", cfgNames) == null && similarOf("imv", new HashSet<String>(Arrays.asList("imu"))) == null, "names under 4 letters: no guessing");
        check(similarOf("shooter", cfgNames) == null, "nothing alike: no guess");

        System.out.println("LAST MATCH SUMMARY");
        File ev = new File(src, "20261130_101500_TeleOp.events.csv");
        write(ev, "t,type,detail\n0.0,SESSION_START,TeleOp\n12.5,WARNING,leftLift-stall (520 ms) leftLift.amps=6.1\n"
                + "40.2,WARNING,leftLift-stall (510 ms) leftLift.amps=6.0\n61.0,CRITICAL,frontLeft-encoder-lost (500 ms) frontLeft.vel=0\n"
                + "70.0,WARNING,brownout (60 ms) battery=7.6\n88.0,CRITICAL,Expansion_Hub_2-not-responding (10 ms) x=0\n"
                + "90.0,CRASH,java.lang.NullPointerException at Drive.java:44\n95.0,INFO,something\n120.0,SESSION_END,\n");
        List<AsaPreMatch.Problem> ps = AsaPreMatch.summarize(ev);
        check(ps.size() == 5, "5 kinds of problems (stall counted once, INFO ignored): " + ps.size());
        check(ps.get(0).critical && ps.get(0).kind.equals("encoder-lost") && ps.get(0).subject.equals("frontLeft"), "critical first: frontLeft encoder lost");
        AsaPreMatch.Problem stall = null, hub = null;
        for (AsaPreMatch.Problem p : ps) { if (p.kind.equals("stall")) stall = p; if (p.kind.equals("not-responding")) hub = p; }
        check(stall != null && stall.count == 2 && stall.subject.equals("leftLift") && stall.first == 12.5, "leftLift stalled 2 times, first at 12.5 s");
        check(hub != null && hub.subject.equals("Expansion_Hub_2"), "the hub that stopped answering is named");
        check(AsaPreMatch.summarize(new File(src, "missing.events.csv")).isEmpty(), "no events file: no problems, no crash");

        System.out.println(failed == 0 ? "\nALL PASSED" : "\n" + failed + " FAILED");
        if (failed > 0) System.exit(1);
    }

    static String similarOf(String name, Collection<String> names) {
        Map<String, String> cfg = new HashMap<String, String>();
        for (String n : names) cfg.put(n, "DcMotor");
        Use u = AsaPreMatch.scan("X.java", "class X { void x() { hardwareMap.get(DcMotor.class, \"" + name + "\"); } }", new HashMap<String, String>()).get(0);
        return AsaPreMatch.check(Collections.singletonList(u), config(cfg)).get(0).similar;
    }

    static void write(File f, String s) throws Exception {
        f.getParentFile().mkdirs();
        FileWriter w = new FileWriter(f);
        w.write(s);
        w.close();
    }
}
