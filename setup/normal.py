"""Everything we did to the TV, taken back: our two apps, the settings they needed and the apps that were turned off."""
import os, subprocess, sys, time

HERE = os.path.dirname(os.path.abspath(__file__))
REPO = os.path.join(os.path.expanduser("~"), "Documents", "cleanyourtv")
TV = os.path.join(REPO, "tools", "tv.py")
OUT = os.path.join(HERE, "back-to-normal")
HOST = sys.argv[1]
OURS = ("com.gathin.tvhome", "com.dewetluus.tvremote")
STOCK = "com.google.android.apps.tv.launcherx"
os.makedirs(OUT, exist_ok=True)
env = {k: v for k, v in os.environ.items() if k not in ("TV_PORT", "TV_ADB_BINARY", "FORCE_HOME")}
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


def ask(text):
    try:
        return input(text).strip().lower()
    except EOFError:
        return ""


def stop(text):
    save("RESULT.txt", "stopped: " + text + "\n")
    sys.exit("\n" + text)


print("This puts the TV back the way it was: Google's home screen, and DAZN, Pluto and the rest back on.\n"
      "The phone remote stops working when it's done, so you need another way to control the TV first:\n"
      "Google's own Google TV app on a phone (its remote button), or a real remote.\n")
if ask("Can you control the TV with something else? Type yes to go on: ") != "yes":
    stop("Nothing was changed.")

print("\nConnecting to the TV ...", flush=True)
code, text = tv(["--probe"], 150)
if code or "marina" not in text:
    stop("The TV didn't answer, so nothing was changed. Is it on, and is this laptop on the home Wi-Fi?")
tv(["input keyevent WAKEUP"])

# Google's home has to be there before ours goes.
if "package:" + STOCK not in tv(["pm list packages -e --user 0"])[1]:
    tv(["pm enable " + STOCK])
    if "package:" + STOCK not in tv(["pm list packages -e --user 0"])[1]:
        stop("Google's home screen wouldn't come back on, so I left ours in place.")

print("Taking off our apps ...", flush=True)
log = tv(["pkill -f 'tvremote-key[s]'"])[1]
for pkg in OURS:
    log += tv(["dumpsys deviceidle whitelist -" + pkg])[1]
    log += pkg + " " + tv(["pm uninstall " + pkg])[1]
left = [p for p in OURS if "package:" + p in tv(["pm list packages --user 0"])[1]]
log += tv(["settings delete global jarvis_console_input; "
           "rm -f /data/local/tmp/tvremote-keys.log /data/local/tmp/show-*.png /data/local/tmp/talk*.png; "
           "s=$(settings get secure enabled_accessibility_services); "
           "case \"$s\" in *tvhome*|*tvremote*|null|'') settings delete secure enabled_accessibility_services; "
           "settings put secure accessibility_enabled 0;; esac"])[1]
save("apps.txt", log)
if left:
    stop("These didn't come off: " + ", ".join(left))

print("Turning the other apps back on ...\n", flush=True)
p = subprocess.run(["powershell", "-NoProfile", "-ExecutionPolicy", "Bypass", "-File", os.path.join(REPO, "tools", "restore.ps1"),
                    "-TvHost", HOST, "-Stock", STOCK, os.path.join(HERE, "debloat.txt")],
                   env=env, stdin=subprocess.DEVNULL, stdout=subprocess.PIPE, stderr=subprocess.STDOUT)
said = p.stdout.decode("utf-8", "replace")
save("apps-on.txt", said + "\nexit %s\n" % p.returncode)
if p.returncode:
    print(said[-1500:])

print("Restarting the TV ...", flush=True)
time.sleep(20)     # Android writes these things down about 10 s after a change
tv(["--reboot"])
time.sleep(50)
end = time.time() + 240
while time.time() < end:
    code, text = tv(["getprop sys.boot_completed"], 20)
    if code == 0 and text.strip().endswith("1"):
        break
    time.sleep(8)
else:
    stop("Our apps are off, but I can't see the TV after the restart. Check that it's on and showing Google's home screen.")
time.sleep(40)

# ---- is it really as it was?
have = tv(["pm list packages --user 0"])[1]
off = tv(["pm list packages -d --user 0"])[1]
home = tv(["cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.HOME"])[1]
wrong = [p + " is still there" for p in OURS if "package:" + p in have]
if STOCK not in home:
    wrong.append("Home opens " + home.strip().splitlines()[-1])
before = os.path.join(HERE, "scan", "packages-disabled.txt")
if os.path.exists(before):
    with open(before, encoding="utf-8", errors="replace") as f:
        was = set(f.read().split())
    wrong += [p[8:] + " is still turned off" for p in off.split() if p.startswith("package:") and p not in was]
changes = []
for kind in ("global", "secure", "system"):
    path = os.path.join(HERE, "scan", "settings-%s.txt" % kind)
    if not os.path.exists(path):
        continue
    with open(path, encoding="utf-8", errors="replace") as f:
        old = set(f.read().splitlines())
    new = set(tv(["settings list " + kind])[1].splitlines())
    changes += ["%s was %s" % (kind, l) for l in sorted(old - new)] + ["%s now %s" % (kind, l) for l in sorted(new - old)]
save("settings-changed.txt", "\n".join(changes) + "\n")
tv(["--screenshot", os.path.join(OUT, "home.png")])
save("RESULT.txt", "back to normal %s\n%s\n" % (time.strftime("%H:%M:%S"), "\n".join(wrong) or "all checks passed"))
if wrong:
    print("\nAlmost. Still different from before:\n  " + "\n  ".join(wrong))
else:
    print("\nDone. The TV is back to how it was, checked after a restart.")

print("\nLast thing: the TV still allows this laptop to connect to it (debugging), which we don't need any more.")
if not wrong and ask("Turn that off too? Type yes, or just Enter to leave it on: ") == "yes":
    tv(["settings put global adb_enabled 0; settings put global development_settings_enabled 0"], 30)
    time.sleep(5)
    r = subprocess.run([sys.executable, "-I", os.path.join(REPO, "tools", "adb-closed.py"), HOST], stdin=subprocess.DEVNULL,
                       stdout=subprocess.PIPE, stderr=subprocess.STDOUT)
    save("debugging.txt", r.stdout.decode("utf-8", "replace"))
    print("Off." if r.returncode == 0 else "I couldn't turn it off from here. On the TV: Settings, System, Developer options, off.")
