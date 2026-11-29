// ASA Black Box library file. "Remove ASA" in the ASA Black Box program deletes it; keep your own code in other files.
package org.firstinspires.ftc.teamcode;

import com.qualcomm.hardware.lynx.LynxModule;
import com.qualcomm.robotcore.eventloop.opmode.LinearOpMode;
import com.qualcomm.robotcore.hardware.DcMotor;
import com.qualcomm.robotcore.hardware.DcMotorEx;
import com.qualcomm.robotcore.hardware.HardwareDevice;
import com.qualcomm.robotcore.hardware.HardwareMap;
import com.qualcomm.robotcore.hardware.IMU;

import org.firstinspires.ftc.robotcore.external.Telemetry;
import org.firstinspires.ftc.robotcore.external.navigation.AngleUnit;
import org.firstinspires.ftc.robotcore.external.navigation.CurrentUnit;
import org.firstinspires.ftc.robotcore.external.navigation.VoltageUnit;

import java.io.File;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * "Pre-match" mode of the ASA Black Box program: everything a team can check in the pits in about 20 seconds, shown
 * only on the Driver Hub (no Wi-Fi, so it is allowed at events: FTC rule R704 D).
 *
 * INIT (nothing moves): the team's code against the robot's configuration (every hardwareMap name), battery, hubs,
 * IMU, and the problems of the last recorded match. START, then hold A: each motor turns briefly (0.3 power,
 * 0.6 s), one after another; releasing A stops at once. The motors' modes are put back afterwards.
 */
final class AsaPreMatchCheck {

    private static final class H extends AsaBlackBoxOpMode.Html {}
    static String tr(String en, String ru, String ro) { return AsaBlackBoxOpMode.tr(en, ru, ro); }

    static final double PULSE_POWER = 0.3, PULSE_SECONDS = 0.6;
    /** OnBot Java's sources on the Control Hub. */
    static final File JAVA_SRC = new File("/sdcard/FIRST/java/src");

    private final LinearOpMode op;
    private final HardwareMap hw;
    private final List<String> checks = new ArrayList<String>();   // INIT results, Driver Hub lines
    private char worst = 'g';

    AsaPreMatchCheck(LinearOpMode op) {
        this.op = op;
        this.hw = op.hardwareMap;
    }

    // ------------------------------------------------------------------ INIT: the checks that move nothing

    /** One pass of the INIT screen: the checks run once, then stay on screen. */
    void initLoop() {
        if (checks.isEmpty()) runChecks();
        Telemetry t = op.telemetry;
        t.addLine(H.lv(worst, worst == 'g' ? tr("Ready: nothing found", "Готов: ничего не найдено", "Gata: nimic găsit")
                : worst == 'y' ? tr("Check the yellow lines", "Проверьте жёлтые строки", "Verificați rândurile galbene")
                : tr("Fix the red lines before the match", "Исправьте красные строки до матча", "Reparați rândurile roșii înainte de meci")));
        for (String l : checks) t.addLine(l);
        t.addLine("");
        t.addLine(H.dim(tr("START, then hold A: each motor turns briefly. Robot on a stand or clear space.",
                "START, потом держите A: каждый мотор чуть провернётся. Робот на подставке или вокруг свободно.",
                "START, apoi țineți A: fiecare motor se rotește puțin. Robotul pe suport sau cu loc liber.")));
    }

    private void lv(char level, String text) {
        checks.add(H.lv(level, text));
        if (level == 'r' || (level == 'y' && worst == 'g')) worst = level;
    }

    private void runChecks() {
        checks.add(H.title(tr("Code vs configuration", "Код и конфигурация", "Cod și configurație")));
        codeVsConfig();
        checks.add(H.title(tr("Robot", "Робот", "Robot")));
        battery();
        hubs();
        imus();
        List<String> last = lastMatch(5);
        if (!last.isEmpty()) {
            checks.add(H.title(tr("Last match", "Последний матч", "Ultimul meci")));
            checks.addAll(last);
        }
    }

    private void codeVsConfig() {
        List<AsaPreMatch.Use> uses = AsaPreMatch.scanFolder(JAVA_SRC, AsaRemover.MARK);
        if (uses.isEmpty()) {
            checks.add(H.dim(tr("No OnBot Java code with hardwareMap names on this robot (Android Studio code is not on the robot): not checked.",
                    "На роботе нет кода OnBot Java с именами hardwareMap (код из Android Studio на роботе не хранится): не проверено.",
                    "Pe robot nu e cod OnBot Java cu nume hardwareMap (codul din Android Studio nu e pe robot): neverificat.")));
            return;
        }
        List<AsaPreMatch.Finding> fs = AsaPreMatch.check(uses, new RobotConfig(hw));
        Map<String, Integer> other = AsaPreMatch.otherConfigFiles(fs);
        for (Map.Entry<String, Integer> e : other.entrySet())
            lv('y', String.format(tr("%s: none of its %d names is in this configuration (a program for another robot or configuration?)",
                    "%s: ни одного из %d имён нет в этой конфигурации (программа для другого робота или конфигурации?)",
                    "%s: niciunul din cele %d nume nu e în această configurație (program pentru alt robot sau configurație?)"), e.getKey(), e.getValue()));
        int ok = 0, unchecked = 0, shown = 0;
        for (AsaPreMatch.Finding f : fs) {
            if (other.containsKey(f.use.file)) continue;
            if (f.status == AsaPreMatch.Status.OK) { ok++; continue; }
            if (f.status == AsaPreMatch.Status.UNCHECKED) { unchecked++; continue; }
            if (++shown > 8) continue;
            String where = f.use.file + ":" + f.use.line + " ";
            String off = f.use.disabled ? tr(" (in a @Disabled OpMode)", " (в отключённом @Disabled OpMode)", " (într-un OpMode @Disabled)") : "";
            if (f.status == AsaPreMatch.Status.MISSING)
                lv(f.use.disabled ? 'y' : 'r', where + String.format(tr("\"%s\" is not in the configuration", "«%s» нет в конфигурации", "„%s” nu e în configurație"), f.use.name)
                        + (f.similar == null ? "" : String.format(tr(": did you mean \"%s\"?", ": может, «%s»?", ": poate „%s”?"), f.similar)) + off);
            else
                lv(f.use.disabled ? 'y' : 'r', where + String.format(tr("\"%s\" is a %s in the configuration, the code asks for %s",
                        "«%s» в конфигурации — это %s, а код просит %s", "„%s” e %s în configurație, codul cere %s"), f.use.name, f.actual, simple(f.use.type)) + off);
        }
        if (shown > 8) checks.add(H.dim(String.format(tr("... and %d more", "... и ещё %d", "... și încă %d"), shown - 8)));
        if (shown == 0 && ok > 0) lv('g', String.format(tr("all %d names in your code are in the configuration", "все %d имён в коде есть в конфигурации",
                "toate cele %d nume din cod sunt în configurație"), ok));
        if (unchecked > 0) checks.add(H.dim(String.format(tr("%d names are built while the program runs: not checked", "%d имён собираются во время работы программы: не проверены",
                "%d nume se formează în timpul programului: neverificate"), unchecked)));
    }

    private static String simple(String type) { return type.substring(type.lastIndexOf('.') + 1); }

    private void battery() {
        double v;
        try { v = AsaFtc.battery(hw).get(); } catch (Exception e) { v = Double.NaN; }
        String text = String.format(java.util.Locale.US, tr("Battery %.1f V", "Батарея %.1f В", "Baterie %.1f V"), v);
        if (Double.isNaN(v)) lv('y', tr("Battery: no reading", "Батарея: нет данных", "Baterie: fără citire"));
        else if (v >= 12.5) lv('g', text);
        else if (v >= 12.0) lv('y', text + tr(": charge or swap before the match", ": зарядите или замените до матча", ": încărcați sau schimbați înainte de meci"));
        else lv('r', text + tr(": too low, swap it", ": слишком низко, замените", ": prea puțin, schimbați-o"));
    }

    private void hubs() {
        List<LynxModule> hubs;
        try { hubs = hw.getAll(LynxModule.class); } catch (Exception e) { hubs = new ArrayList<LynxModule>(); }
        if (hubs.isEmpty()) { lv('r', tr("No hub in the configuration", "В конфигурации нет хаба", "Niciun hub în configurație")); return; }
        for (LynxModule h : hubs) {
            String name = h.isParent() ? "Control Hub" : "Expansion Hub";
            try { name = hw.getNamesOf(h).iterator().next(); } catch (Exception ignored) {}
            boolean answers;
            double v = Double.NaN;
            try { v = h.getInputVoltage(VoltageUnit.VOLTS); answers = !h.isNotResponding() && v > 1; } catch (Exception e) { answers = false; }
            if (answers) lv('g', String.format(java.util.Locale.US, "%s: %s, %.1f V", name, tr("answers", "отвечает", "răspunde"), v));
            else lv('r', name + ": " + tr("does not answer: check its power and the cable between the hubs",
                    "не отвечает: проверьте его питание и кабель между хабами", "nu răspunde: verificați alimentarea și cablul dintre huburi"));
        }
    }

    private void imus() {
        Collection<String> names;
        try { names = hw.getAllNames(IMU.class); } catch (Throwable e) { return; }   // getAllNames does not start the IMU
        for (String n : names) {
            try {
                IMU imu = hw.get(IMU.class, n);
                org.firstinspires.ftc.robotcore.external.navigation.YawPitchRollAngles a = imu.getRobotYawPitchRollAngles();
                double p = a.getPitch(AngleUnit.DEGREES), r = a.getRoll(AngleUnit.DEGREES);
                if (Double.isNaN(p) || Double.isNaN(r)) lv('y', n + ": " + tr("IMU gives no angles", "IMU не выдаёт углы", "IMU nu dă unghiuri"));
                else lv('g', n + ": " + tr("IMU answers", "IMU отвечает", "IMU răspunde"));
            } catch (Throwable e) {
                lv('r', n + ": " + tr("IMU does not answer", "IMU не отвечает", "IMU nu răspunde"));
            }
        }
    }

    // ------------------------------------------------------------------ last match

    /** Driver Hub lines about the newest recorded match: its name, length and up to {@code max} problems. */
    static List<String> lastMatch(int max) {
        List<String> out = new ArrayList<String>();
        File dir = AsaRecorder.defaultDir();
        String[] all = dir.list();
        String best = null;
        if (all != null) for (String f : all)
            if (f.matches("\\d{8}_\\d{6}_.+\\.events\\.csv") && !f.contains("_healthcheck") && (best == null || f.compareTo(best) > 0)) best = f;
        if (best == null) return out;
        String tag = best.substring(16, best.length() - ".events.csv".length()).replace('_', ' ');
        String when = best.substring(6, 8) + "." + best.substring(4, 6) + " " + best.substring(9, 11) + ":" + best.substring(11, 13);
        List<AsaPreMatch.Problem> ps = AsaPreMatch.summarize(new File(dir, best));
        out.add(H.dim(tag + ", " + when));
        if (ps.isEmpty()) { out.add(H.lv('g', tr("no problems recorded", "проблем не записано", "nicio problemă înregistrată"))); return out; }
        for (int i = 0; i < ps.size() && i < max; i++) {
            AsaPreMatch.Problem p = ps.get(i);
            String at = String.format(java.util.Locale.US, " (%d:%02d%s)", (int) p.first / 60, (int) p.first % 60,
                    p.count > 1 ? ", " + p.count + "×" : "");
            out.add(H.lv(p.critical ? 'r' : 'y', (p.subject.isEmpty() ? "" : p.subject.replace('_', ' ') + ": ") + phrase(p.kind) + at));
        }
        if (ps.size() > max) out.add(H.dim(String.format(tr("... and %d more on the results page", "... и ещё %d на странице результатов",
                "... și încă %d pe pagina cu rezultate"), ps.size() - max)));
        return out;
    }

    static String phrase(String kind) {
        if (kind.equals("stall")) return tr("stalled (jammed or pushing against something)", "заклинило (застрял или упёрся)", "s-a blocat (înțepenit sau împinge în ceva)");
        if (kind.equals("encoder-lost")) return tr("encoder stopped counting (cable)", "энкодер перестал считать (кабель)", "encoderul nu mai numără (cablu)");
        if (kind.equals("not-responding")) return tr("hub stopped answering (power or cable)", "хаб перестал отвечать (питание или кабель)", "hub-ul nu a mai răspuns (alimentare sau cablu)");
        if (kind.equals("disconnected")) return tr("gamepad dropped out", "геймпад отключался", "gamepad-ul s-a deconectat");
        if (kind.equals("frozen")) return tr("sensor froze", "датчик завис", "senzorul a înghețat");
        if (kind.equals("drags")) return tr("turns hard (friction)", "крутится туго (трение)", "se rotește greu (frecare)");
        if (kind.equals("hot")) return tr("motor got hot", "мотор перегрелся", "motorul s-a încălzit");
        if (kind.equals("brownout")) return tr("battery voltage dropped: hubs may have rebooted", "напряжение просело: хабы могли перезагрузиться", "tensiunea a scăzut: huburile puteau reporni");
        if (kind.equals("slow-loop")) return tr("program ran slow", "программа тормозила", "programul a mers lent");
        if (kind.equals("loop-pause")) return tr("program paused", "программа зависала", "programul s-a oprit o clipă");
        if (kind.equals("battery-low-at-start")) return tr("battery was low at the start", "батарея была разряжена на старте", "bateria era descărcată la start");
        if (kind.equals("zeroed")) return tr("encoders jumped to 0", "энкодеры сбросились в 0", "encoderele au sărit la 0");
        if (kind.equals("crash")) return tr("program crashed", "программа упала", "programul a căzut");
        return kind;
    }

    // ------------------------------------------------------------------ START: motors, while A is held

    void run() {
        if (checks.isEmpty()) runChecks();   // START pressed before the first INIT pass finished
        Telemetry t = op.telemetry;
        List<DcMotorEx> motors = new ArrayList<DcMotorEx>();
        List<String> names = new ArrayList<String>();
        for (DcMotor m : hw.getAll(DcMotor.class))
            if (m instanceof DcMotorEx) { motors.add((DcMotorEx) m); names.add(hw.getNamesOf(m).iterator().next()); }
        Map<DcMotorEx, DcMotor.RunMode> modes = new LinkedHashMap<DcMotorEx, DcMotor.RunMode>();
        Map<DcMotorEx, DcMotor.ZeroPowerBehavior> brakes = new LinkedHashMap<DcMotorEx, DcMotor.ZeroPowerBehavior>();
        for (DcMotorEx m : motors) {   // raw power, like the Health check; put back afterwards
            try { modes.put(m, m.getMode()); brakes.put(m, m.getZeroPowerBehavior()); } catch (Exception ignored) {}
            m.setMode(DcMotor.RunMode.RUN_WITHOUT_ENCODER);
            m.setZeroPowerBehavior(DcMotor.ZeroPowerBehavior.BRAKE);
        }
        Map<String, String> verdict = new LinkedHashMap<String, String>();
        int i = 0, startTicks = 0;
        double t0 = -1, maxVel = 0, maxAmps = 0;
        try {
            while (op.opModeIsActive()) {
                boolean held = op.gamepad1.a;
                if (i < motors.size()) {
                    DcMotorEx m = motors.get(i);
                    double now = op.getRuntime();
                    if (!held) { stopAll(motors); t0 = -1; }                       // released: stop at once, this motor again next time
                    else if (t0 < 0) { t0 = now; startTicks = m.getCurrentPosition(); maxVel = 0; maxAmps = 0; m.setPower(PULSE_POWER); }
                    else if (now - t0 < PULSE_SECONDS) {
                        if (now - t0 > 0.3) {                                     // after the spin-up spike
                            maxVel = Math.max(maxVel, Math.abs(m.getVelocity()));
                            maxAmps = Math.max(maxAmps, m.getCurrent(CurrentUnit.AMPS));
                        }
                    } else {
                        m.setPower(0);
                        verdict.put(names.get(i), AsaHealthCheck.judge(m.getCurrentPosition() - startTicks, PULSE_POWER, maxVel, maxAmps));
                        t0 = -1;
                        i++;
                    }
                }
                t.addLine(H.title(tr("Pre-match: motors", "Перед матчем: моторы", "Înainte de meci: motoare")));
                if (motors.isEmpty()) t.addLine(H.dim(tr("No motors in the configuration", "В конфигурации нет моторов", "Niciun motor în configurație")));
                else if (i < motors.size()) t.addLine(held ? H.c(H.YELLOW, "▶ " + names.get(i) + "  (" + (i + 1) + "/" + motors.size() + ")")
                        : H.dim(tr("hold A to turn each motor briefly", "держите A, чтобы чуть провернуть каждый мотор", "țineți A ca să rotiți puțin fiecare motor")));
                else t.addLine(H.lv('g', tr("all motors done", "все моторы проверены", "toate motoarele verificate")));
                for (Map.Entry<String, String> e : verdict.entrySet())
                    t.addLine(H.lv(e.getValue().charAt(0), e.getKey() + ": " + e.getValue().substring(1)));
                t.addLine("");
                for (String l : checks) t.addLine(l);
                t.update();
                op.idle();
            }
        } finally {
            stopAll(motors);
            for (Map.Entry<DcMotorEx, DcMotor.RunMode> e : modes.entrySet()) { try { e.getKey().setMode(e.getValue()); } catch (Exception ignored) {} }
            for (Map.Entry<DcMotorEx, DcMotor.ZeroPowerBehavior> e : brakes.entrySet()) { try { e.getKey().setZeroPowerBehavior(e.getValue()); } catch (Exception ignored) {} }
        }
    }

    private static void stopAll(List<DcMotorEx> motors) {
        for (DcMotorEx m : motors) { try { m.setPower(0); } catch (Exception ignored) {} }
    }

    // ------------------------------------------------------------------ the robot's configuration

    /** The active configuration through HardwareMap.getAllNames(): names only, no device is started by it. */
    static final class RobotConfig implements AsaPreMatch.Config {
        private final HardwareMap hw;
        private final Collection<String> names;
        // packages the code's simple class names usually come from (besides the file's own imports)
        private static final String[] PKGS = {"com.qualcomm.robotcore.hardware.", "com.qualcomm.hardware.rev.", "com.qualcomm.hardware.lynx.",
                "com.qualcomm.hardware.bosch.", "com.qualcomm.hardware.gobilda.", "com.qualcomm.hardware.sparkfun.",
                "com.qualcomm.hardware.digitalchickenlabs.", "com.qualcomm.hardware.dfrobot.",
                "org.firstinspires.ftc.robotcore.external.hardware.camera.", "org.firstinspires.ftc.teamcode."};
        private static final String[] TYPES = {"com.qualcomm.robotcore.hardware.DcMotor", "com.qualcomm.robotcore.hardware.CRServo",
                "com.qualcomm.robotcore.hardware.Servo", "com.qualcomm.robotcore.hardware.IMU", "com.qualcomm.robotcore.hardware.DistanceSensor",
                "com.qualcomm.robotcore.hardware.ColorSensor", "com.qualcomm.robotcore.hardware.TouchSensor",
                "com.qualcomm.robotcore.hardware.DigitalChannel", "com.qualcomm.robotcore.hardware.AnalogInput",
                "org.firstinspires.ftc.robotcore.external.hardware.camera.WebcamName", "com.qualcomm.hardware.lynx.LynxModule"};

        RobotConfig(HardwareMap hw) {
            this.hw = hw;
            Collection<String> n;
            try { n = hw.getAllNames(HardwareDevice.class); } catch (Throwable e) { n = new ArrayList<String>(); }
            names = n;
        }

        public Collection<String> names() { return names; }

        @SuppressWarnings("unchecked")
        public Boolean fits(AsaPreMatch.Use use) {
            Class<?> c = resolve(use.type, use.imports);
            if (c == null || !HardwareDevice.class.isAssignableFrom(c)) return null;   // a type we cannot see: name only
            try { return hw.getAllNames((Class<? extends HardwareDevice>) c).contains(use.name); } catch (Throwable e) { return null; }
        }

        @SuppressWarnings("unchecked")
        public String typeOf(String name) {
            for (String t : TYPES) {
                try {
                    Class<?> c = Class.forName(t);
                    if (hw.getAllNames((Class<? extends HardwareDevice>) c).contains(name)) return t.substring(t.lastIndexOf('.') + 1);
                } catch (Throwable ignored) {}
            }
            return "?";
        }

        static Class<?> resolve(String type, List<String> imports) {
            List<String> tries = new ArrayList<String>();
            if (type.contains(".")) tries.add(type);
            for (String im : imports) {
                if (im.endsWith("." + type)) tries.add(im);
                else if (im.endsWith(".*")) tries.add(im.substring(0, im.length() - 1) + type);
            }
            for (String p : PKGS) tries.add(p + type);
            for (String t : tries) { try { return Class.forName(t); } catch (Throwable ignored) {} }
            return null;
        }
    }
}
