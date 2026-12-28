"""Read-only scan and backup of the TV. Changes nothing on it."""
import glob, os, shutil, subprocess, sys, time

HERE = os.path.dirname(os.path.abspath(__file__))
TV = os.path.join(os.path.expanduser("~"), "Documents", "cleanyourtv", "tools", "tv.py")
OUT = os.path.join(HERE, "scan")
HOST = sys.argv[1]
os.makedirs(OUT, exist_ok=True)
env = dict(os.environ, TV_HOST=HOST)
env.pop("TV_PORT", None)
env.pop("TV_ADB_BINARY", None)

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

# What this laptop has for building the launcher later.
sdk = os.environ.get("ANDROID_HOME") or os.path.join(os.environ.get("LOCALAPPDATA", ""), "Android", "Sdk")
pc = ["python " + sys.version.split()[0], "JAVA_HOME=" + os.environ.get("JAVA_HOME", ""), "sdk=" + sdk]
pc += [t + "=" + str(shutil.which(t)) for t in ("java", "docker", "winget", "adb", "git")]
pc += ["platforms=" + str([os.path.basename(p) for p in glob.glob(os.path.join(sdk, "platforms", "*"))]),
       "build-tools=" + str([os.path.basename(p) for p in glob.glob(os.path.join(sdk, "build-tools", "*"))])]
for pat in (r"C:\Program Files\Android\*\jbr", r"C:\Program Files\Java\*", r"C:\Program Files\Eclipse Adoptium\*",
            r"C:\Program Files\Microsoft\jdk*"):
    pc += ["found " + p for p in glob.glob(pat)]
save("laptop.txt", "\n".join(pc) + "\n")

print("\nConnecting to the TV at %s ..." % HOST)
print(">>> LOOK AT THE TV: if it asks 'Allow USB debugging?', tick 'Always allow' and press OK.\n", flush=True)
code, text = tv(["--probe"], 150)
save("00-probe.txt", "exit %s\n%s" % (code, text))
print(text)
if code:
    print("Could not connect. Nothing was changed. The reason is saved.")
    sys.exit(1)

HOME = "-a android.intent.action.MAIN -c android.intent.category.HOME"
commands = [
    ("packages.txt", "pm list packages -f"),
    ("packages-disabled.txt", "pm list packages -d"),
    ("packages-user.txt", "pm list packages -3"),
    ("packages-system.txt", "pm list packages -s"),
    ("getprop.txt", "getprop"),
    ("settings-global.txt", "settings list global"),
    ("settings-secure.txt", "settings list secure"),
    ("settings-system.txt", "settings list system"),
    ("users.txt", "pm list users"),
    ("home-now.txt", "cmd package resolve-activity --brief " + HOME),
    ("home-all.txt", "cmd package query-activities --brief " + HOME),
    ("apps-on-home.txt", "cmd package query-activities --brief -a android.intent.action.MAIN -c android.intent.category.LEANBACK_LAUNCHER"),
    ("input-handlers.txt", "cmd package query-activities --brief -a android.intent.action.VIEW -t vnd.android.cursor.item/channel"),
    ("wifi-owner.txt", "dumpsys wifi | grep -o 'cname=[^ ]*' | sort | uniq -c"),
    ("network.txt", "dumpsys connectivity | grep -o 'Transports: [A-Z]*' | sort | uniq -c"),
    ("focus.txt", "dumpsys activity activities | grep -iE 'mFocusedApp|ResumedActivity'"),
    ("tv-inputs.txt", "dumpsys tv_input | head -80"),
    ("memory.txt", "cat /proc/meminfo; df -h /data; wm size; wm density"),
    ("memory-apps.txt", "dumpsys meminfo | head -120"),
]
bad = []
for i, (name, cmd) in enumerate(commands, 1):
    print("  [%2d/%d] %s" % (i, len(commands), name[:-4]), flush=True)
    code, text = tv([cmd])
    save(name, text)
    if code:
        bad.append("%s: exit %s" % (name, code))
print("  screenshot", flush=True)
code, text = tv(["--screenshot", os.path.join(OUT, "home-before.png")])
if code:
    bad.append("screenshot: " + text.strip()[-300:])
save("DONE.txt", time.strftime("%Y-%m-%d %H:%M:%S") + "\n" + ("\n".join(bad) or "all ok") + "\n")
print("\nDone. Nothing was changed on the TV. ")
