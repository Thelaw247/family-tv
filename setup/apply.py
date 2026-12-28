"""Turn off everything in debloat.txt with the repo's own script, restart the TV, then check the result."""
import os, subprocess, sys, time

HERE = os.path.dirname(os.path.abspath(__file__))
REPO = os.path.join(os.path.expanduser("~"), "Documents", "cleanyourtv")
TV = os.path.join(REPO, "tools", "tv.py")
LIST = os.path.join(HERE, "debloat.txt")
OUT = os.path.join(HERE, "after")
HOST = sys.argv[1]
os.makedirs(OUT, exist_ok=True)
env = {k: v for k, v in os.environ.items() if k not in
       ("TV_PORT", "TV_ADB_BINARY", "FORCE_HOME", "FORCE_SETUPWRAITH", "TVINPUT_ALLOW", "HANDLERS_ALLOW")}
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

def snapshot(tag):
    for name, cmd in (("disabled", "pm list packages -d --user 0"), ("enabled", "pm list packages -e --user 0"),
                      ("memory", "cat /proc/meminfo | head -3; uptime"),
                      ("home", "cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.HOME"),
                      ("wifi", "dumpsys connectivity | grep -o 'Transports: [A-Z]*' | sort | uniq -c")):
        code, text = tv([cmd])
        save("%s-%s.txt" % (tag, name), text if not code else "exit %s\n%s" % (code, text))
    code, text = tv(["--screenshot", os.path.join(OUT, tag + "-home.png"), "HOME", "--wait", "5"])
    if code:
        save(tag + "-screenshot-error.txt", text)

print("Connecting to the TV ...", flush=True)
code, text = tv(["--probe"], 150)
if code or "marina" not in text:
    save("RESULT.txt", "connect failed\n" + text)
    sys.exit(text + "\nNothing was changed on the TV.")

print("Turning things off. This takes a minute or two.\n", flush=True)
p = subprocess.Popen(["powershell", "-NoProfile", "-ExecutionPolicy", "Bypass", "-File",
                      os.path.join(REPO, "tools", "disable.ps1"), "-TvHost", HOST, LIST],
                     env=env, stdin=subprocess.DEVNULL, stdout=subprocess.PIPE, stderr=subprocess.STDOUT)
log = []
for raw in p.stdout:
    line = raw.decode("utf-8", "replace").rstrip()
    log.append(line)
    print("  " + line, flush=True)
code = p.wait()
save("disable-log.txt", "\n".join(log) + "\nexit %s\n" % code)
print("\nTaking a look at the TV ...", flush=True)
snapshot("1-before-restart")
if code:
    save("RESULT.txt", "disable.ps1 exit %s, not restarted\n" % code)
    sys.exit("\nIt stopped with a warning, so I did not restart the TV. The reason is saved.")

print("Restarting the TV (it needs one restart to prove the changes stick) ...", flush=True)
time.sleep(20)                       # Android writes package state to disk about 10 s after a change
code, text = tv(["--reboot"])
if code:
    save("RESULT.txt", "applied; reboot request failed\n" + text)
    sys.exit("\nThe cleanup worked, but the TV did not take the restart.")
time.sleep(50)
end = time.time() + 240
while time.time() < end:
    code, text = tv(["getprop sys.boot_completed"], 20)
    if code == 0 and text.strip().endswith("1"):
        break
    time.sleep(8)
else:
    save("RESULT.txt", "applied; TV not back at %s after restart\n%s" % (HOST, text))
    sys.exit("\nThe cleanup worked, but I can't see the TV at %s after the restart.\n"
             "Check that it's on, and look at its IP under Settings > Network. " % HOST)
print("TV is back. Giving it 45 seconds to settle ...", flush=True)
time.sleep(45)
snapshot("2-after-restart")
save("RESULT.txt", "applied, restarted, checked " + time.strftime("%H:%M:%S") + "\n")
print("\nDone. ")
