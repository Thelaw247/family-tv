"""Check that Shorts are recognised: what the TV reports during a Short, then during an ordinary video."""
import os, subprocess, sys, time

HERE = os.path.dirname(os.path.abspath(__file__))
TV = os.path.join(os.path.expanduser("~"), "Documents", "cleanyourtv", "tools", "tv.py")
OUT = os.path.join(HERE, "shorts-test")
os.makedirs(OUT, exist_ok=True)
env = dict(os.environ, TV_HOST=sys.argv[1])
env.pop("TV_PORT", None)

def tv(args, timeout=60):
    try:
        r = subprocess.run([sys.executable, "-I", TV, *args], env=env, stdin=subprocess.DEVNULL,
                           stdout=subprocess.PIPE, stderr=subprocess.STDOUT, timeout=timeout)
        return r.stdout.decode("utf-8", "replace")
    except subprocess.TimeoutExpired:
        return "timed out"

for name, say in (("short", "Play a YouTube Short on the TV"), ("video", "Now play an ordinary YouTube video, longer than 3 minutes")):
    input("\n%s, then press Enter here ... " % say)
    tv(["logcat -c"])
    print("Watching for 50 seconds. Leave it playing (swipe to a next Short if you like).", flush=True)
    time.sleep(50)
    tv(["--screenshot", os.path.join(OUT, name + ".png")])
    with open(os.path.join(OUT, name + ".txt"), "w", encoding="utf-8") as f:
        f.write(tv(["logcat -d -v time -s HouseRules:V; dumpsys media_session | grep -A14 -i youtube | head -40"]))
print("\nDone. ")
