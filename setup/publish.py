"""Put the newest build on De Wet's GitHub page, where the TV looks for it once an hour. Works from any network."""
import base64, hashlib, json, os, shutil, subprocess, sys, tempfile, time, urllib.request

OWNER, REPO = "Thelaw247", "family-tv"
SLUG = OWNER + "/" + REPO
HERE = os.path.dirname(os.path.abspath(__file__))
DOCS = os.path.join(os.path.expanduser("~"), "Documents")
APPS = [("com.gathin.tvhome", "home-screen.apk", os.path.join(DOCS, "cleanyourtv", "launcher")),
        ("com.dewetluus.tvremote", "phone-remote.apk", os.path.join(DOCS, "tv-remote"))]
README = """# Family TV

A home screen and a phone remote for our TV, designed, directed and built by De Wet Luus, using AI-assisted development tools.

The TV checks this page for new versions. They only install over versions signed with the same key.

Built on two open source projects, both under the MIT License:

- [Clean Your TV](https://github.com/Gathin23/cleanyourtv), Copyright (c) 2026 Gathin (the home screen)
- [Webmote](https://github.com/maxhayim/webmote), Copyright (c) 2026 maxhayim (the phone remote)

MIT_TEXT
Not made by or connected to Google, Microsoft, or any streaming service.
"""


def stop(text):
    sys.exit("\n" + text + "\nNothing was published.")


def find_gh():
    return shutil.which("gh") or next((p for p in (r"C:\Program Files\GitHub CLI\gh.exe",) if os.path.exists(p)), None)


gh = find_gh()
if not gh:
    print("Installing GitHub's own command line tool ...", flush=True)
    subprocess.run(["winget", "install", "--id", "GitHub.cli", "-e", "--source", "winget"])
    gh = find_gh()
    if not gh:
        stop("GitHub's tool didn't install.")


def run(*args, check=True, **more):
    r = subprocess.run([gh, *args], stdout=subprocess.PIPE, stderr=subprocess.STDOUT, **more)
    text = r.stdout.decode("utf-8", "replace").strip()
    if check and r.returncode:
        stop(text)
    return r.returncode, text


# ---- the builds
with open(os.path.join(HERE, "build-result.txt"), encoding="utf-8", errors="replace") as f:
    if "\nOK" not in f.read():
        stop("The last build didn't finish. Run 3-BUILD first.")
apps, files = [], tempfile.mkdtemp(prefix="family-tv-")
for pkg, name, folder in APPS:
    out = os.path.join(folder, "app", "build", "outputs", "apk", "release")
    with open(os.path.join(out, "output-metadata.json"), encoding="utf-8") as f:
        meta = json.load(f)
    if meta["applicationId"] != pkg:
        stop("That isn't the app it should be: " + meta["applicationId"])
    with open(os.path.join(out, "app-release.apk"), "rb") as f:
        data = f.read()
    with open(os.path.join(files, name), "wb") as f:
        f.write(data)
    apps.append({"pkg": pkg, "code": meta["elements"][0]["versionCode"], "file": name, "sha256": hashlib.sha256(data).hexdigest()})
newest = max(a["code"] for a in apps)
if min(a["code"] for a in apps) < 1000:
    stop("These builds are from before updates existed. Run 3-BUILD first.")
tag = "v%d" % newest
with open(os.path.join(files, "update.json"), "w", encoding="utf-8", newline="\n") as f:
    json.dump({"tag": tag, "apps": apps}, f, indent=1)

# ---- the account
if run("auth", "status", "--hostname", "github.com", check=False)[0]:
    print("\nSign in to GitHub as %s in the browser that opens ..." % OWNER, flush=True)
    subprocess.run([gh, "auth", "login", "--hostname", "github.com", "--git-protocol", "https", "--web"])
who = run("api", "user", "-q", ".login")[1]
if who.lower() != OWNER.lower():
    stop("GitHub says you're %s, but the TV only trusts %s. Run: gh auth switch" % (who, OWNER))

code, text = run("api", "repos/" + SLUG, "-q", ".private", check=False)
if code:
    if "404" not in text and "Not Found" not in text:
        stop(text)
    print("\nFirst time: this makes a PUBLIC page, github.com/%s.\nAnyone can see it and download the two TV apps. "
          "It holds no passwords, no PIN and\nnothing about your Wi-Fi. The Xbox picture stays off it too." % SLUG)
    if input("Type yes to make it: ").strip().lower() != "yes":
        stop("OK.")
    run("repo", "create", SLUG, "--public", "--description", "Home screen and phone remote for our TV")
    time.sleep(3)
elif text.strip() == "true":
    stop("github.com/%s is private, so the TV can't read it." % SLUG)
if run("api", "repos/%s/contents/README.md" % SLUG, "-q", ".sha", check=False)[0]:
    with open(os.path.join(DOCS, "cleanyourtv", "LICENSE"), encoding="utf-8") as f:
        mit = f.read()
    mit = mit[mit.index("Permission is hereby"):].strip() + "\n"
    run("api", "--method", "PUT", "repos/%s/contents/README.md" % SLUG, "-f", "message=Add README",
        "-f", "content=" + base64.b64encode(README.replace("MIT_TEXT", mit).encode()).decode())
    time.sleep(2)

if not run("release", "view", tag, "--repo", SLUG, check=False)[0]:
    stop("This build is already published. Change something and run 3-BUILD first.")
what = input("\nWhat's new, in a few words? (Enter to skip) ").strip() or "Fixes"
print("Publishing ...", flush=True)
run("release", "create", tag, *[os.path.join(files, n) for n in os.listdir(files)], "--repo", SLUG,
    "--title", what[:80], "--notes", what, "--latest")

# ---- what the TV will see
for _ in range(10):
    try:
        with urllib.request.urlopen("https://github.com/%s/releases/latest/download/update.json" % SLUG, timeout=20) as r:
            if json.load(r)["tag"] == tag:
                break
    except (OSError, ValueError, KeyError):
        pass
    time.sleep(3)
else:
    sys.exit("\nIt's published, but the TV's address for it doesn't show it yet. Give it a few minutes.")
print("\nPublished. The TV looks once an hour and puts it in while its screen is off.\n"
      "To get it right away, someone at home taps the round arrow on the remote, then Update the TV.")
