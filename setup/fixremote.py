"""The phone remote doesn't load: start its service again, and write down why if it won't."""
import os, subprocess, sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))   # python -I leaves this folder out
from shared import APP, helpers, serving

HERE = os.path.dirname(os.path.abspath(__file__))
TV = os.path.join(os.path.expanduser("~"), "Documents", "cleanyourtv", "tools", "tv.py")
env = {k: v for k, v in os.environ.items() if k not in ("TV_PORT", "TV_ADB_BINARY")}
env["TV_HOST"] = sys.argv[1]


def tv(args, timeout=90):
    try:
        r = subprocess.run([sys.executable, "-I", TV, *args], env=env, stdin=subprocess.DEVNULL,
                           stdout=subprocess.PIPE, stderr=subprocess.STDOUT, timeout=timeout)
        return r.returncode, r.stdout.decode("utf-8", "replace")
    except subprocess.TimeoutExpired:
        return 124, "timed out"


print("Connecting to the TV ...", flush=True)
code, text = tv(["--probe"], 150)
if code:
    sys.exit("\nThe TV didn't answer. Is it on, and is this laptop on the home Wi-Fi?")
WHY = ("dumpsys accessibility | grep -iE 'service\\[|bound|binding|crash|enabled' | cut -c1-400 | head -40; "
       "settings get secure enabled_accessibility_services; ps -A | grep tvremote; "
       "logcat -d -b crash | tail -60; logcat -d -v time | grep -iE 'webmote|tvremote|AccessibilityManager|AndroidRuntime' | tail -120")
log = "BEFORE, served %s\n" % serving(tv) + tv([WHY])[1]
print("Starting the remote again ...", flush=True)
log += "\n\nHELPERS\n" + helpers(tv)
up = serving(tv)
address = tv(["ip -f inet addr show | grep -oE 'inet (192|10|172)[0-9.]+'"])[1].replace("inet ", "").split()
log += "\n\nAFTER, served %s, address %s\n" % (up, address) + tv([WHY])[1]
with open(os.path.join(HERE, "remote-fix-log.txt"), "w", encoding="utf-8", newline="\n") as f:
    f.write(log)
if up:
    print("\nThe remote is up. On your phone, open:\n\n    http://%s:8080\n\nIf the page was already open, reload it."
          % (address[0] if address else sys.argv[1]))
else:
    print("\nIt still won't start. The reason is saved, so go back to the chat and say 'still broken'.")
