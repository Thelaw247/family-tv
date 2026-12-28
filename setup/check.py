"""Plays the Xbox show, tries the real Xbox and the Talk button, and writes down what the TV says about each."""
import os, re, subprocess, sys, time

HERE = os.path.dirname(os.path.abspath(__file__))
REPO = os.path.join(os.path.expanduser("~"), "Documents", "cleanyourtv")
TV = os.path.join(REPO, "tools", "tv.py")
OUT = os.path.join(HERE, "tv-check")
os.makedirs(OUT, exist_ok=True)
env = {k: v for k, v in os.environ.items() if k not in
       ("TV_PORT", "TV_ADB_BINARY", "LAUNCHER_PACKAGE", "LAUNCHER_APPLICATION_ID", "BOOT_LISTING")}
env["TV_HOST"] = sys.argv[1]
if os.path.exists(os.path.join(OUT, "RESULT.txt")):
    os.replace(os.path.join(OUT, "RESULT.txt"), os.path.join(OUT, "RESULT-before.txt"))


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



def ask(text):
    try:
        return input(text)
    except EOFError:
        return ""


def orb():
    return tv(["logcat -d -v time -s TvOrb:V AndroidRuntime:E"])[1]


def until(what, start, seconds):
    """Waits for a line from the home screen after the first `start` characters of its log."""
    end = time.time() + seconds
    while time.time() < end:
        if what in orb()[start:]:
            return True
        time.sleep(2)
    return False


HOME = "input keyevent WAKEUP; am start -n com.gathin.tvhome/.MainActivity"
SHOW = "am broadcast -a com.gathin.tvhome.CONSOLE_TEST"
pictures = []


def shots(name, count):
    """Taken on the TV itself, so the pictures are a moment apart and not a transfer apart."""
    tv(["for i in $(seq 1 %d); do screencap -p /data/local/tmp/%s-$i.png; done" % (count, name)], 90)
    pictures.extend("%s-%d.png" % (name, i) for i in range(1, count + 1))


if tv(["--probe"])[0]:
    sys.exit("\nThe TV didn't answer. Turn it on, check this laptop is on the home Wi-Fi, and run this again.")
save("versions.txt", tv(["for p in com.gathin.tvhome com.dewetluus.tvremote; do echo $p; dumpsys package $p | grep -E 'versionCode|lastUpdate'; done; "
                         "ps -A | grep -E 'tvhome|tvremote|launcherx|katniss'; cat /proc/meminfo | head -4"])[1])

print("\nWatch the TV, the Xbox show plays twice. Don't touch anything for a minute ...", flush=True)
tv(["logcat -G 4M; logcat -c"])
tv([SHOW + " --ez on false; " + HOME])
time.sleep(12)
tv([SHOW + " --ez on true"])
time.sleep(18)     # and the veins for a while
tv([SHOW + " --ez on false"])
time.sleep(7)
tv(["dumpsys gfxinfo com.gathin.tvhome reset >/dev/null"])
tv([SHOW + " --ez on true"])
shots("show-on", 6)
time.sleep(5)
tv(["am start -a android.settings.SETTINGS"])      # away and back: the veins must sit where they were
time.sleep(3)
tv([HOME])
time.sleep(5)
shots("show-back", 1)
tv([SHOW + " --ez on false"])
shots("show-off", 6)
save("frames.txt", tv(["dumpsys gfxinfo com.gathin.tvhome | grep -E 'frames|Janky|percentile|Number'"])[1])

print("\n" + "=" * 66 + "\nTHE REAL XBOX")
ask("  1. Make sure the Xbox is OFF, then press Enter ... ")
tv([SHOW + "; " + HOME])
time.sleep(12)
print("  2. Turn the Xbox ON now, and count how long the TV takes ...", flush=True)
mark = len(orb())
if until("console on", mark, 75):
    print("     The TV saw it.", flush=True)
    time.sleep(12)
    print("  3. Turn the Xbox OFF now ...", flush=True)
    mark = len(orb())
    print("     The TV saw that too." if until("console off", mark, 90) else "     The TV didn't notice.", flush=True)
    time.sleep(6)
else:
    print("     The TV didn't notice.", flush=True)

print("\n" + "=" * 66 + "\nTHE TALK BUTTON  (watch the TV, it asks Google for Shrek)", flush=True)
tv(["am broadcast -a com.dewetluus.tvremote.TEST --es ask Shrek"])
for i, wait in enumerate((4, 5, 8)):
    time.sleep(wait)
    shots("talk%d" % (i + 1), 1)
save("talk.txt", tv(["cmd package query-activities --brief -a android.search.action.GLOBAL_SEARCH; "
                     "cmd package query-activities --brief -a com.google.android.intent.action.CONNECT_INPUT; "
                     "logcat -d -v time | grep -iE 'TvOrb|START u0|katniss|LauncherDeepLink|SearchActivity' | tail -150; dumpsys window | grep mCurrentFocus"])[1])
said = ask("  Did results for Shrek come up and stay? (y or n, or what happened) ")
tv([HOME])

for name in pictures:
    tv(["--pull", "/data/local/tmp/" + name, os.path.join(OUT, name)], 60)
tv(["rm -f /data/local/tmp/show-*.png /data/local/tmp/talk*.png"])
save("log.txt", orb())
save("signal.txt", tv(["logcat -d -v time | grep -E 'TvOrb|EVENT_SIGNAL|Updater' | tail -200"])[1])
save("cec.txt", tv(["dumpsys hdmi_control | head -60; dumpsys bluetooth_manager | grep -iE 'name|bond' | head -30"])[1])
save("crashes.txt", tv(["logcat -d -b crash | tail -80"])[1])
save("RESULT.txt", "checked %s\nshrek: %s\n" % (time.strftime("%H:%M:%S"), said))
print("\nDone. ")
