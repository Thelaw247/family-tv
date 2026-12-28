"""Put the home screen (beside Google's, which stays on) and the phone remote on the TV, set up the Xbox, and check."""
import re
import os, subprocess, sys, time

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))   # python -I leaves this folder out
from shared import APP, PKG, helpers

HERE = os.path.dirname(os.path.abspath(__file__))
REPO = os.path.join(os.path.expanduser("~"), "Documents", "cleanyourtv")
TV = os.path.join(REPO, "tools", "tv.py")
OUT = os.path.join(HERE, "home-screen")
HOST = sys.argv[1]
os.makedirs(OUT, exist_ok=True)
env = {k: v for k, v in os.environ.items() if k not in
       ("TV_PORT", "TV_ADB_BINARY", "LAUNCHER_PACKAGE", "LAUNCHER_APPLICATION_ID", "BOOT_LISTING")}
env["TV_HOST"] = HOST

def tv(args, timeout=90):
    try:
        r = subprocess.run([sys.executable, "-I", TV, *args], env=env, stdin=subprocess.DEVNULL,
                           stdout=subprocess.PIPE, stderr=subprocess.STDOUT, timeout=timeout)
        return r.returncode, r.stdout.decode("utf-8", "replace")
    except subprocess.TimeoutExpired:
        return 124, "timed out"

def save(name, text):
    with open(os.path.join(OUT, name), "w", encoding="utf-8", newline="\n") as f:
        f.write(text)

def powershell(log, script, *args, **more):
    p = subprocess.Popen(["powershell", "-NoProfile", "-ExecutionPolicy", "Bypass", "-File", script, *args],
                         env=dict(env, **more), stdin=subprocess.DEVNULL, stdout=subprocess.PIPE, stderr=subprocess.STDOUT)
    lines = []
    for raw in p.stdout:
        lines.append(raw.decode("utf-8", "replace").rstrip())
        print("  " + lines[-1], flush=True)
    code = p.wait()
    save(log, "\n".join(lines) + "\nexit %s\n" % code)
    return code

def stop(result, say):
    save("RESULT.txt", result + "\n")
    sys.exit("\n" + say)

built = os.path.join(HERE, "build-result.txt")
if not (os.path.exists(built) and "\nOK" in open(built, encoding="utf-8", errors="replace").read()):
    stop("not built", "The apps aren't built yet. Run 3-BUILD first. Nothing changed.")
print("Connecting to the TV ...", flush=True)
code, text = tv(["--probe"], 150)
if code or "marina" not in text:
    stop("connect failed\n" + text, text + "\nNothing changed.")



def wake():
    """The screen on, or Android keeps the new home screen waiting. True once it is."""
    for _ in range(5):
        tv(["input keyevent WAKEUP"], 30)
        time.sleep(2)
        if "mWakefulness=Awake" in tv(["dumpsys power | grep mWakefulness="], 30)[1]:
            return True
    return False


if not wake():
    stop("asleep", "The TV's screen won't turn on. Turn the TV on, then run this again. Nothing changed.")
print("\nInstalling the home screen (Google's stays on behind it) ...", flush=True)
for attempt in (1, 2):
    if not powershell("install-log.txt", os.path.join(REPO, "launcher", "build-and-install.ps1"), "-TvHost", HOST,
                      "-StockLauncher", "none", "-HomeKeyService", SKIP_BUILD="1"):
        break
    # Why, to read later.
    save("failed-%d.txt" % attempt, tv(["dumpsys power | grep -E 'mWakefulness=|Display Power'; "
         "dumpsys activity activities | grep -iE 'ResumedActivity|mFocusedApp'; dumpsys window | grep -E 'mCurrentFocus'; "
         "logcat -d -b crash | tail -60; echo; logcat -d -v time | grep -E 'tvhome|ANR|TvOrb' | tail -120"], 60)[1])
    tv(["--screenshot", os.path.join(OUT, "failed-%d.png" % attempt)], 60)
    if attempt == 2 or not wake():
        stop("install failed", "The install stopped. The reason is saved.")
    print("\nThat didn't take. Trying once more ...", flush=True)
print("\nSending the Jarvis look ...", flush=True)
if powershell("theme-log.txt", os.path.join(REPO, "tools", "theme.ps1"), "-TvHost", HOST, os.path.join(HERE, "jarvis-theme")):
    stop("theme failed", "The look didn't go over.")

first = "package:" not in tv(["pm path " + APP])[1]
print("\nInstalling the phone remote ...", flush=True)
APK = os.path.join(os.path.expanduser("~"), "Documents", "tv-remote", "app", "build", "outputs", "apk", "release", "app-release.apk")
p = subprocess.run([sys.executable, "-I", os.path.join(REPO, "tools", "b64push.py"), APK, "/data/local/tmp/remote.apk"],
                   env=env, stdin=subprocess.DEVNULL, stdout=subprocess.PIPE, stderr=subprocess.STDOUT)
code, text = tv(["pm install -r /data/local/tmp/remote.apk; rm -f /data/local/tmp/remote.apk"], 180)
save("remote-install.txt", p.stdout.decode("utf-8", "replace")[-3000:] + "\n" + text)
if p.returncode or "Success" not in text:
    stop("remote install failed", "The home screen is on, but the remote didn't install.")
save("remote-setup.txt", helpers(tv))


def ask(text):
    try:
        return input(text)
    except EOFError:
        return ""


def pick_logo():
    """The Xbox picture: xbox.png in this folder, else one chosen now, made into a PNG the TV can use."""
    logo = os.path.join(HERE, "xbox.png")
    if os.path.exists(logo):
        return logo
    print("\nPick your Xbox picture in the window that opens (Cancel keeps the controller) ...", flush=True)
    script = r"""
Add-Type -AssemblyName System.Windows.Forms, System.Drawing
$top = New-Object System.Windows.Forms.Form -Property @{TopMost=$true}
$d = New-Object System.Windows.Forms.OpenFileDialog
$d.Title = 'Pick the Xbox picture for the TV'
$d.Filter = 'Pictures|*.png;*.jpg;*.jpeg;*.bmp;*.gif'
$d.InitialDirectory = Join-Path $env:USERPROFILE 'Downloads'
if ($d.ShowDialog($top) -ne 'OK') { exit 3 }
$i = [System.Drawing.Image]::FromFile($d.FileName)
$z = [Math]::Min(1.0, 1040 / [Math]::Max($i.Width, $i.Height))
$b = New-Object System.Drawing.Bitmap ([int]($i.Width*$z)), ([int]($i.Height*$z))
$g = [System.Drawing.Graphics]::FromImage($b)
$g.InterpolationMode = 'HighQualityBicubic'; $g.PixelOffsetMode = 'HighQuality'
$g.DrawImage($i, 0, 0, $b.Width, $b.Height)
$b.Save($env:LOGO_OUT, [System.Drawing.Imaging.ImageFormat]::Png)
Write-Output "$($i.Width) x $($i.Height)"
"""
    try:
        r = subprocess.run(["powershell", "-NoProfile", "-STA", "-Command", script], env=dict(env, LOGO_OUT=logo),
                           stdout=subprocess.PIPE, stderr=subprocess.STDOUT, timeout=600)
        size = r.stdout.decode("utf-8", "replace").strip()
    except (OSError, subprocess.TimeoutExpired) as e:
        size, r = str(e), None
    save("logo.txt", size)
    if r is None or r.returncode or not os.path.exists(logo):
        print("  No picture, so the orb shows a controller.")
        return None
    big = max([int(n) for n in re.findall(r"\d+", size)] or [0])
    print("  Got it: " + size + (" - small, so it may look soft." if big < 400 else " - nice and sharp."))
    return logo


logo = pick_logo()
if logo:
    p = subprocess.run([sys.executable, "-I", os.path.join(REPO, "tools", "b64push.py"), logo,
                        "/sdcard/Android/data/com.gathin.tvhome/files/console.png"],
                       env=env, stdin=subprocess.DEVNULL, stdout=subprocess.PIPE, stderr=subprocess.STDOUT)
    save("logo-push.txt", p.stdout.decode("utf-8", "replace")[-1500:])


if first:
    tv(["am start -n " + PKG + "MainActivity"])
    print("\nScan the square code on the TV with your phone, then type the PIN.")
tv(["am start -n com.gathin.tvhome/.MainActivity"])
save("crashes.txt", tv(["logcat -d -b crash | tail -80"])[1])
save("RESULT.txt", "installed " + time.strftime("%H:%M:%S") + "\n")
print("\nInstalled. Now a quick check of the new things.")
sys.exit(subprocess.call([sys.executable, "-I", os.path.join(HERE, "check.py"), HOST]))
