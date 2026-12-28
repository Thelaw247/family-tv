"""Restart the TV and bring everything back: the home screen, the phone remote and its buttons."""
import os, subprocess, sys, time

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))   # python -I leaves this folder out
from shared import helpers

HERE = os.path.dirname(os.path.abspath(__file__))
TV = os.path.join(os.path.expanduser("~"), "Documents", "cleanyourtv", "tools", "tv.py")
env = {k: v for k, v in os.environ.items() if k not in ("TV_PORT", "TV_ADB_BINARY")}
env["TV_HOST"] = sys.argv[1]


def tv(args, timeout=60):
    try:
        r = subprocess.run([sys.executable, "-I", TV, *args], env=env, stdin=subprocess.DEVNULL,
                           stdout=subprocess.PIPE, stderr=subprocess.STDOUT, timeout=timeout)
        return r.returncode, r.stdout.decode("utf-8", "replace")
    except subprocess.TimeoutExpired:
        return 124, "timed out"


print("Restarting the TV ...", flush=True)
code, text = tv(["--reboot"])
if code:
    sys.exit(text + "\nThe TV didn't answer. Is it plugged in and on the Wi-Fi?")
time.sleep(35)
for _ in range(30):
    if tv(["getprop sys.boot_completed"], 20)[1].strip().endswith("1"):
        break
    time.sleep(5)
else:
    sys.exit("The TV hasn't come back yet. Give it a minute, then run this again.")
print("It's back. Switching everything on ...", flush=True)
time.sleep(12)
log = helpers(tv) + tv(["input keyevent WAKEUP; am start -n com.gathin.tvhome/.MainActivity"])[1]
with open(os.path.join(HERE, "fresh-log.txt"), "w", encoding="utf-8") as f:
    f.write(log)
print("\nAll fresh. The remote works again, arrows included." if "tvremote-keys" in log.split("helper for")[-1]
      else "\nThe TV is back, but the arrow helper didn't start.t work'.")
