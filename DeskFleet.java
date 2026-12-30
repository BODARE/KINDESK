package app.kindesk;

import java.awt.Point;
import java.nio.charset.StandardCharsets;

/**
 * Kindesk Fleet on Windows and Mac: helpers for a computer inside a Fleet. "Tap the button named X" uses
 * Windows UI Automation (the same names screen readers use), so it works on computers whose screens differ.
 */
final class DeskFleet {

    private DeskFleet() {
    }

    private static final String FIND = ""
            + "Add-Type -AssemblyName UIAutomationClient,UIAutomationTypes;"
            + "Add-Type -MemberDefinition '[DllImport(\"user32.dll\")] public static extern IntPtr GetForegroundWindow();'"
            + " -Name W -Namespace Kd;"
            + "$t=$env:KD_LABEL.Trim().ToLower();"
            + "$A=[System.Windows.Automation.AutomationElement];"
            + "$root=$A::FromHandle([Kd.W]::GetForegroundWindow());"
            + "$all=$root.FindAll([System.Windows.Automation.TreeScope]::Descendants,"
            + "[System.Windows.Automation.Condition]::TrueCondition);"
            + "$best=$null;foreach($e in $all){$n=$e.Current.Name;if(-not $n){continue};$n=$n.Trim().ToLower();"
            + "if($e.Current.IsOffscreen -or $e.Current.BoundingRectangle.IsEmpty){continue};"
            + "if($n -eq $t){$best=$e;break};if(-not $best -and $n.Contains($t)){$best=$e}};"
            + "if($best){$r=$best.Current.BoundingRectangle;"
            + "Write-Output ('{0} {1}' -f [int]($r.X+$r.Width/2),[int]($r.Y+$r.Height/2))}else{Write-Output 'none'}";

    /** Centre of the visible button, link or item with this name in the front window, in screen points. */
    static Point findByName(String label) {
        if (!DeskPc.windows() || label == null || label.trim().isEmpty()) return null;
        try {
            ProcessBuilder pb = new ProcessBuilder("powershell.exe", "-NoProfile", "-NonInteractive", "-Command", FIND);
            pb.environment().put("KD_LABEL", label.length() > 80 ? label.substring(0, 80) : label);
            pb.redirectErrorStream(true);
            Process p = pb.start();
            if (!p.waitFor(8, java.util.concurrent.TimeUnit.SECONDS)) {
                p.destroyForcibly();
                return null;
            }
            String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8).trim();
            String[] lines = out.split("\\R");
            String[] xy = lines[lines.length - 1].trim().split(" ");
            if (xy.length != 2) return null;
            double scale = DeskPc.scalePercent() / 100.0; // UI Automation gives pixels; the mouse uses points
            return new Point((int) Math.round(Integer.parseInt(xy[0]) / scale),
                    (int) Math.round(Integer.parseInt(xy[1]) / scale));
        } catch (Exception e) {
            return null;
        }
    }

    /** Opens a program by name ("chrome", "notepad", "Microsoft Word" on Windows; "Safari" on Mac). */
    static boolean openApp(String name) {
        String n = name == null ? "" : name.trim();
        if (n.isEmpty() || n.length() > 80 || !n.matches("[\\p{L}\\p{N} ._+-]+")) return false;
        try {
            Process p = DeskPc.mac() ? new ProcessBuilder("open", "-a", n).start()
                    : new ProcessBuilder("cmd", "/c", "start", "", n).start();
            return !p.waitFor(6, java.util.concurrent.TimeUnit.SECONDS) || p.exitValue() == 0;
        } catch (Exception e) {
            return false;
        }
    }
}
