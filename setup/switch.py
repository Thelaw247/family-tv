"""One switch: our TV look off (Google's home and every app back) or on again. Nothing is removed either way."""
import os, re, subprocess, sys, time

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))   # python -I leaves this folder out
from shared import helpers

HERE = os.path.dirname(os.path.abspath(__file__))
TV = os.path.join(os.path.expanduser("~"), "Documents", "cleanyourtv", "tools", "tv.py")
HOME, REMOTE, STOCK = "com.gathin.tvhome", "com.dewetluus.tvremote", "com.google.android.apps.tv.launcherx"
KEYS = HOME + "/.HomeKeyService"
ASK = "am broadcast -a com.dewetluus.tvremote.TEST"
EARS = REMOTE + "/io.github.maxhayim.webmote.Ears"
env = {k: v for k, v in os.environ.items() if k not in ("TV_PORT", "TV_ADB_BINARY")}
env["TV_HOST"] = sys.argv[1]
log = []


def tv(args, timeout=90):
    try:
        r = subprocess.run([sys.executable, "-I", TV, *args], env=env, stdin=subprocess.DEVNULL,
                           stdout=subprocess.PIPE, stderr=subprocess.STDOUT, timeout=timeout)
        out = r.returncode, r.stdout.decode("utf-8", "replace")
    except subprocess.TimeoutExpired:
        out = 124, "timed out"
    log.append("$ %s\n%s" % (" ".join(args)[:300], out[1]))
    return out


def finish(text):
    with open(os.path.join(HERE, "switch-log.txt"), "w", encoding="utf-8", newline="\n") as f:
        f.write(time.strftime("%H:%M:%S") + " " + text + "\n\n" + "\n".join(log))
    sys.exit("\n" + text)


def packages(which):
    return {l.strip()[8:] for l in tv(["pm list packages %s --user 0" % which])[1].splitlines() if l.strip().startswith("package:")}


print("Connecting to the TV ...", flush=True)
code, text = tv(["--probe"], 150)
if code or "marina" not in text:
    finish("The TV didn't answer, so nothing changed. Is it on, and is this laptop on the home Wi-Fi?")
on, off = packages("-e"), packages("-d")
if HOME not in on | off:
    finish("Our home screen isn't on this TV. Run 3-BUILD, then 4-INSTALL.")
with open(os.path.join(HERE, "debloat.txt"), encoding="utf-8") as f:
    extras = [l.strip() for l in f if l.strip() and not l.startswith("#")]
extras = [p for p in extras if p in on | off]

# 7 on, 8 off; an older remote app doesn't answer, and then the home screen itself is switched off.
answer = re.search(r"result=([78])\b", tv([ASK])[1]) if REMOTE in on else None

if HOME in on and not (answer and answer[1] == "8"):
    print("Our look is ON. Turning it OFF ...", flush=True)
    if STOCK not in on:
        tv(["pm enable " + STOCK])
        if STOCK not in packages("-e"):
            finish("Google's home screen wouldn't come on, so I changed nothing else.")
    tv(["; ".join("pm enable " + p for p in extras)])
    if answer:
        still = "result=8" not in tv([ASK + " --ez jarvis false"])[1]
    else:
        # Without its listener the Shorts limit has nothing to count.
        tv(["cmd notification disallow_listener " + EARS])
        tv(["pm disable-user --user 0 " + HOME])
        still = HOME not in packages("-d")
    time.sleep(2)
    tv(["input keyevent WAKEUP; input keyevent HOME"])
    now = packages("-d")
    left = [HOME] * still + [p for p in extras if p in now]
    done = "The TV is back to normal: Google's home screen, and DAZN, Pluto and the rest are back.\n" \
           "The phone remote still works. Run this again any time to turn our look back on."
else:
    print("Our look is OFF. Turning it ON ...", flush=True)
    tv(["pm enable " + HOME])
    tv(["s=$(settings get secure enabled_accessibility_services); case \":$s:\" in *:" + KEYS + ":*) ;; "
        ":null:|::) settings put secure enabled_accessibility_services " + KEYS + " ;; "
        "*) settings put secure enabled_accessibility_services \"$s:" + KEYS + "\" ;; esac"])
    if REMOTE in on:
        helpers(tv)
    tv(["; ".join("pm disable-user --user 0 " + p for p in extras)])
    tv([ASK + " --ez jarvis true; "
        "input keyevent WAKEUP; am start -n " + HOME + "/.MainActivity"])
    now = packages("-d")
    left = [p for p in [HOME] if p in now] + [p for p in extras if p not in now]
    done = "Our look is back on. Run this again any time to turn it off."
time.sleep(10)     # Android writes these down a few seconds after a change
finish(done if not left else "Almost: the TV didn't take the change for " + ", ".join(left) + ". Run this again.")
