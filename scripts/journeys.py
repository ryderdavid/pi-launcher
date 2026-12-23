#!/usr/bin/env python3
"""Does the everyday things in docs/JOURNEYS.md on a phone, through the real screens, and counts the taps.
It also checks the release itself: a fresh install, an update that keeps everything, and the way back.

  scripts/journeys.py emulator|a35 [--only=words] [--release [--from=0.8.0]]

--release first installs dist/pi-launcher-<version>.apk fresh, tries the way back, and updates from an older one.
It removes this app's data on that phone, and leaves the new app there as the home app.

Only this project's emulator and the A35 test phone are ever touched. The Mac is a demo with invented data.
Results: .tmp/device/journeys-<phone>.xml, counted by scripts/scenarios.mjs.
"""
import hashlib, os, re, subprocess, sys, threading, time
import xml.etree.ElementTree as ET
from xml.sax.saxutils import quoteattr

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
os.chdir(ROOT)
ADB = os.environ.get("ANDROID_HOME", "/Volumes/WorkStore/Development/Android/sdk") + "/platform-tools/adb"
args = [a for a in sys.argv[1:] if not a.startswith("--")]
flags = [a for a in sys.argv[1:] if a.startswith("--")]
VERSION = re.search(r"^pi.version=(.*)", open("gradle.properties").read(), re.M)[1]
APK = f"dist/pi-launcher-{VERSION}.apk"
OLD = "dist/pi-launcher-" + next((a.split("=", 1)[1] for a in flags if a.startswith("--from=")), "0.8.0") + ".apk"
only = next((a.split("=", 1)[1] for a in flags if a.startswith("--only=")), None)
WHO = args[0] if args else "emulator"
SERIAL, MODEL = {"emulator": ("emulator-5580", None), "a35": ("RFCX40K712T", "SM-A356U")}[WHO]
APP = "com.ryderdavid.pilauncher"
PORT = {"emulator": 4499, "a35": 4495}[WHO]

def sh(*command, check=False, binary=False, quiet=True, wait=60):
    done = subprocess.run([ADB, "-s", SERIAL, *command], stdin=subprocess.DEVNULL, capture_output=True, timeout=wait)
    if check and done.returncode: raise Failed(f"{' '.join(command)[:80]}: {(done.stdout + done.stderr).decode(errors='replace')[-300:]}")
    return done.stdout if binary else done.stdout.decode(errors="replace").replace("\r", "")
def shell(line, **more): return sh("shell", line, **more)
class Failed(Exception): pass

# Never another phone.
if WHO == "emulator": assert sh("emu", "avd", "name").splitlines()[0] == "PiLauncher_Fold", "not this project's emulator"
else: assert shell("getprop ro.product.model").strip() == MODEL, "not the A35"

# ---- The Mac ----

class Demo:
    def __init__(self):
        self.lines = []
        self.run = subprocess.Popen(["node", "--disable-warning=ExperimentalWarning", "test/demo.ts", str(PORT), "--push"], cwd="service", stdin=subprocess.PIPE, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True)
        threading.Thread(target=lambda: [self.lines.append(l.rstrip("\n")) for l in self.run.stdout], daemon=True).start()
        self.wait("pilauncher://")
    def wait(self, words, since=0, seconds=20):
        end = time.time() + seconds
        while time.time() < end:
            for line in self.lines[since:]:
                if words in line: return line
            time.sleep(.05)
        raise Failed(f"the demo never said {words!r}; last: {self.lines[-2:]}")
    def say(self, command, answer=""):
        since = len(self.lines)
        self.run.stdin.write(command + "\n"); self.run.stdin.flush()
        return self.wait(answer, since)
    def link(self): return re.search(r"pilauncher://\S+", self.say("link", "pilauncher://"))[0]
    def stop(self):
        try: self.run.stdin.write("quit\n"); self.run.stdin.flush(); self.run.wait(10)
        except Exception: self.run.kill()

# ---- The phone ----

taps = 0
nameless = set()
def screen():
    """What a screen reader gets, in its order: (bounds, words, clickable, package, checked, class).
    Everything of ours that can be tapped and has no name, itself or inside it, is remembered in `nameless`."""
    for _ in range(4):
        shell("uiautomator dump /data/local/tmp/ui.xml >/dev/null 2>&1")
        try: root = ET.fromstring(sh("exec-out", "cat", "/data/local/tmp/ui.xml"))
        except ET.ParseError: time.sleep(.3); continue
        found = []
        name = lambda n: " ".join(dict.fromkeys(w for w in (n.get("text"), n.get("content-desc")) if w))
        cut = {}
        def edges(node, within):
            box = tuple(map(int, re.findall(r"-?\d+", node.get("bounds"))))
            cut[node] = within is not None and (box[1] <= within[1] or box[3] >= within[3] or box[0] <= within[0] or box[2] >= within[2])
            for child in node: edges(child, box if node.get("scrollable") == "true" else within)
        for top in root: edges(top, None)
        for node in root.iter("node"):
            box = tuple(map(int, re.findall(r"-?\d+", node.get("bounds")))); kind = node.get("class")
            found.append((box, name(node), node.get("clickable") == "true", node.get("package"), node.get("checked") == "true", kind))
            if node.get("clickable") == "true" and node.get("package") == APP and "EditText" not in kind and box[2] > box[0] and box[3] > box[1] and not cut.get(node) and not any(name(n) for n in node.iter("node")):
                nameless.add(f"{kind} at {box}, near {[n[1][:30] for n in found if n[1]][-3:]}")
        if found: return found
    return []
def find(words, seen=None):
    return [n for n in (seen or screen()) if n[1] and re.search(words, n[1], re.S)]
def see(words, seconds=12):
    end = time.time() + seconds; last = []
    while time.time() < end:
        last = screen(); hit = find(words, last)
        if hit: return hit[0]
    raise Failed(f"never saw {words!r}. On the screen: {[n[1][:40] for n in last if n[1]][:25]}")
def gone(words, seconds=12):
    end = time.time() + seconds
    while time.time() < end:
        if not find(words): return
    raise Failed(f"{words!r} is still there")
def touch(x, y, hold=0):
    global taps; taps += 1
    shell(f"input swipe {x} {y} {x} {y} {hold}" if hold else f"input tap {x} {y}")
def tap(words, nth=0, hold=0, seconds=12, scroll=True):
    see_first = time.time() + seconds
    while True:
        hit = find(words)
        if len(hit) > max(nth, 0): break
        if time.time() > see_first: raise Failed(f"nothing to tap called {words!r}. On the screen: {[n[1][:40] for n in screen() if n[1]][:25]}")
        if scroll and time.time() > see_first - seconds + 3: free_scroll()
    # Android's own Back and Home lie over the bottom of the screen. What is under them is scrolled clear first, as a person would.
    for _ in range(3 if scroll else 0):
        if (hit[nth][0][1] + hit[nth][0][3]) // 2 < buttons_from(): break
        free_scroll(); again = find(words)
        if len(again) <= max(nth, 0): break
        hit = again
    (a, b, c, d) = hit[nth][0]
    touch((a + c) // 2, (b + d) // 2, hold); time.sleep(.5)
def buttons_from():
    """How far down Android's own buttons begin."""
    tops = [int(m[1]) for m in re.finditer(r"Window\{\S+ u0 (?:Taskbar|NavigationBar\d*)\}:.*?\sframe=\[\d+,(\d+)\]", shell("dumpsys window windows"), re.S)]
    return min([t for t in tops if t > 0], default=10 ** 6)
def fields(): return [n for n in screen() if "EditText" in n[5]]
def free_scroll():
    """Moving down to find something is part of looking, not a tap."""
    seen = screen(); w = max(n[0][2] for n in seen); h = max(n[0][3] for n in seen)
    x = w * 3 // 4 if w > h else w // 2
    shell(f"input swipe {x} {h * 6 // 10} {x} {h * 3 // 10} 350"); time.sleep(.6)
def write(text): shell("input text " + "'" + text.replace("'", "").replace(" ", "%s") + "'"); time.sleep(.5)
def enter():
    global taps; taps += 1
    shell("input keyevent 66"); time.sleep(.5)
def front(): return (re.search(r"topResumedActivity=.*?([\w.]+)/", shell("dumpsys activity activities")) or ["", ""])[1]
def home(): shell("input keyevent 3"); time.sleep(.8)
def start_home():
    home()
    see(r"^Ask or open anything$")
def until(what, check, seconds=12):
    end = time.time() + seconds
    while time.time() < end:
        if check(): return
        time.sleep(.3)
    raise Failed(f"waited too long for {what}")
def finger():
    if WHO != "emulator": raise Skip("the A35 needs a real finger")
    time.sleep(1.5); sh("emu", "finger", "touch", "1"); time.sleep(.3); sh("emu", "finger", "remove", "1")
class Skip(Exception): pass

# ---- The journeys ----

def app_often(m): tap(r"^Camera$"); until("the camera", lambda: APP not in front())
def app_typed(m): tap("^Ask or open anything$"); write("setti"); see("^Settings$"); enter(); until("Settings", lambda: "settings" in front())
def posted(m): return m.say("outbox", "[").count("Thursday 9 pm")
SAY_YES = "^Send$|^Add it$|^Post$|^Write it$|^Do it$|^Add$"
def yes(m): was = posted(m); m.say("card", "card"); see("Thursday 9 pm works"); start(); tap(SAY_YES); until("the outbox", lambda: posted(m) > was)
def correct(m): m.say("card", "card"); see("Thursday 9 pm works"); was = m.say("outbox", "[").count("Friday it is"); start(); tap("^Edit$"); until("a field to write in", lambda: any("Thursday 9 pm" in n[1] for n in fields())); box = next(n[0] for n in fields() if "Thursday 9 pm" in n[1]); touch((box[0] + box[2]) // 2, (box[1] + box[3]) // 2); write("Friday it is. "); tap(SAY_YES, nth=-1); until("the outbox", lambda: m.say("outbox", "[").count("Friday it is") > was)
def no(m): m.say("card", "card"); see("Thursday 9 pm works"); start(); tap("^Not now$"); gone("^Not now$")
def undo(m): m.say("direct", "run done"); see("oat milk"); start(); tap("^Undo$"); gone("^Undo$")
def notified(m):
    if WHO == "emulator": raise Skip("this emulator has no Google services, so no push can reach it")
    was = posted(m)
    shell("am start -a android.settings.SETTINGS"); m.say("card", "card"); time.sleep(3); start()
    shell("input swipe 540 5 540 1500 250"); global taps; taps += 1; time.sleep(1.5)   # as a finger does it: Android's own command for this sometimes does nothing here
    if not find("(?i)" + SAY_YES):
        # Samsung shows every notification folded.
        card = see("Thursday 9 pm works")[0]; box = next((n[0] for n in screen() if n[1].startswith("Expand") and n[0][1] < card[3] and n[0][3] > card[1] - 80), None) or fail(f"no arrow next to {card}: {[(n[0], n[1][:20]) for n in screen() if n[1]]}"); touch((box[0] + box[2]) // 2, (box[1] + box[3]) // 2); time.sleep(1)
    tap("(?i)"+SAY_YES, scroll=False); until("the outbox", lambda: posted(m) > was); shell("cmd statusbar collapse")
def ask(m): m.say("plan", "next"); tap("^Ask or open anything$"); write("Is tonight worth setting up for?"); tap("^Ask Pi$", nth=-1); see("Hydrogen, 9:40", 25)
def clear(m): m.say("brief", "look"); see("small things to clear", 25); start(); tap("^See them$"); tap(r"^Do (these|all|both)"); see("Done|Sending|Stop", 15)
def day(m): tap(r"day, \w+ \d+|\d+ \w+day"); see("Vendor call|Lunch with Sam")
def read(m): tap("^Reading$"); tap("^Threat modelling a home network"); see("Start with what you would miss most")
def keep(m):
    tap("^Reading$"); tap("^Threat modelling a home network"); see("Start with what you would miss most")
    tap("Start with what you would miss most", hold=900); until("the vault", lambda: "miss most" in m.say("marks", "marks"))
def light(m): was = m.say("calls", "[").count("kitchen"); tap("^House$"); tap("^Kitchen$", scroll=False); until("the light", lambda: m.say("calls", "[").count("kitchen") > was)
def leaving(m): tap("^House$"); tap("^Leaving$"); until("the scene", lambda: "scene" in m.say("calls", "["))
def door(m): tap("^House$"); tap("^Front door"); finger(); see("Unlocked", 25)
def widget(m): tap("^House$"); tap("^Add a widget$"); tap("^Kitchen counter$"); tap("^Add$"); see("Added")
def red(m): tap("^Ask or open anything$"); write("telescope"); enter(); see("Leave")
def timers(): return len(re.findall(r"tag=\*w?alarm\*:\S*(?:TIMER|imer)", shell("dumpsys alarm")))
def timer(m): was = timers(); tap("^Ask or open anything$"); write("timer 10 min"); enter(); until("the clock", lambda: timers() > was); shell("am force-stop com.android.deskclock"); shell("am force-stop com.sec.android.app.clockpackage")
def pause(m): tap("^Settings$"); tap("^Always on$"); see("Parcels"); tap("^Parcels$", nth=-1); until("off", lambda: any(n[1] == "Parcels" and not n[4] for n in screen()))
def words(m): m.say("earlier", "next"); tap("^Settings$"); tap("^Always on$"); tap("^Parcels$"); tap("^Change anything about this$"); write("weekends too"); tap("^Send$"); see("8:30 am", 20)
def teach(m): m.say("teach", "next"); tap("^Settings$"); tap("^Teach it something new$"); tap("^Tell me at sunset"); tap("^Send$"); see("^Try it once$", 20); m.say("try", "next"); tap("^Try it once$"); see("Tried once", 20); tap("^Keep it$"); see("Kept")
def tool(m):
    # Opened, the page on the left has a "House" of its own, which comes after the list's.
    tap("^Settings$"); see("^Tools$"); tabs = len(find("^House$")); tap("^Tools$"); until("the list of tools", lambda: len(find("^House$")) > tabs)
    tap("^House$"); tap("^Off$"); see("Off")
def quiet(m): tap("^Settings$"); tap("^This phone$"); tap("^Quiet hours"); time.sleep(1)
def mend(m): m.say("keydead", "dead"); tap("^Settings$"); tap("^Engine$"); tap("^Get a new key$", seconds=20); until("the browser", lambda: APP not in front()); m.say("mailup", "up")
def away(m): sh("reverse", "--remove-all"); time.sleep(2); start(); tap("^Ask or open anything$"); write("setti"); see("^Settings$"); enter(); until("Settings", lambda: "settings" in front()); wire(); home()
def back_home(m): tap("^House$"); tap("^Settings$", nth=0); start(); touch_home(); see("^Ask or open anything$")
def touch_home():
    global taps; taps += 1; home()

JOURNEYS = [app_often, app_typed, yes, correct, no, undo, notified, ask, clear, day, read, keep, light, leaving, door, widget, red, timer, pause, words, teach, tool, quiet, mend, away, back_home]
def start():
    global taps; taps = 0
def wire():
    for port in (PORT, PORT - 1): sh("reverse", f"tcp:{port}", f"tcp:{port}")

def table():
    rows = re.findall(r"^\| ([^|]+) \| (\d+) \|", open("docs/JOURNEYS.md").read(), re.M)
    assert len(rows) == len(JOURNEYS), "docs/JOURNEYS.md and this script don't have the same journeys"
    return [(name, int(most), do) for (name, most), do in zip(rows, JOURNEYS)]

results = []
def record(suite, name, work):
    began = time.time()
    try: note = work(); results.append((suite, name, time.time() - began, None, None)); print(f"ok    {name}{'' if note is None else ': ' + str(note)}", flush=True)
    except Skip as why: results.append((suite, name, time.time() - began, None, str(why))); print(f"skip  {name}: {why}", flush=True)
    except Exception as why:
        results.append((suite, name, time.time() - began, f"{type(why).__name__}: {why}", None)); print(f"FAIL  {name}: {why}", flush=True)
        os.makedirs(".tmp/device", exist_ok=True); open(f".tmp/device/fail-{re.sub('[^a-z]+', '-', name.lower())}.png", "wb").write(sh("exec-out", "screencap", "-p", binary=True))
def pair(m):
    wire(); shell(f"am start -a android.intent.action.VIEW -d '{m.link()}' {APP}")
    tap("^Connect to this Mac$", seconds=20); gone("^Connect to this Mac$", 25)
def install(apk): 
    out = sh("install", "-r", apk, wait=180)
    if "Success" not in out: raise Failed(out[-200:])
def crashes():
    """(crashes, how many of them were Android's own). While an app is being replaced, Android can start the home app
    before the new file is ready, and falls over in its own code before any of ours is loaded. It then starts it again."""
    each = [c for c in re.split(r"(?=FATAL EXCEPTION)", shell("logcat -d -b crash")) if re.search(rf"Process: {re.escape(APP)}[,\s]", c)]
    androids = [c for c in each if "ActivityThread.handleBindApplication" in c and "at com.ryderdavid" not in c and "Caused by" not in c and "ConfigurationController.updateLocaleListFromAppContext" in c]
    return len(each) - len(androids), len(androids)
def holder(): return shell("cmd role get-role-holders android.app.role.HOME").strip()
def make_home(): shell(f"cmd role add-role-holder android.app.role.HOME {APP}"); time.sleep(1)

def fail(words): raise Failed(words)

def walk(how):
    """Every journey, one after the other, with a Mac of its own, so nothing is left over from the last walk."""
    m = Demo()
    try:
        pair(m); m.say("jobs", "jobs")
        for name, most, do in table():
            if only and not re.search(only, name, re.I): continue
            def one():
                start_home(); start(); do(m)
                if taps > most: raise Failed(f"took {taps} taps, and may take {most}")
                return f"{taps} of {most} taps"
            record("ProductQualityTest", f"Journeys[{how}: {name}]", one)
            try: m.say("clean", "clean")
            except Failed: pass
        record("ProductQualityTest", f"Screen reader[{how}: names]", lambda: fail(f"no name: {sorted(nameless)[:6]}") if nameless else "everything that can be tapped, on every screen passed on the way, has a name")
        record("ProductQualityTest", f"Reduced motion[{how}]", lambda: still(m))
    finally: m.stop()

SCALES = ("animator_duration_scale", "transition_animation_scale", "window_animation_scale")
def still(m):
    """With animations off in Android everything still works, and a page that nobody touches draws nothing."""
    before = {k: shell(f"settings get global {k}").strip() for k in SCALES}
    try:
        for k in SCALES: shell(f"settings put global {k} 0")
        drawn = {}
        def rest(page):
            time.sleep(2); shell(f"dumpsys gfxinfo {APP} reset"); time.sleep(4)
            drawn[page] = int(re.search(r"Total frames rendered: (\d+)", shell(f"dumpsys gfxinfo {APP}"))[1])
        start_home(); m.say("clean", "clean"); rest("Now")
        m.say("card", "card"); see("Thursday 9 pm works"); tap("^Not now$"); gone("^Not now$")
        tap("^House$"); see("Leaving|Front door"); rest("House")
        tap("^Reading$"); see("Tonight"); rest("Reading")
        home(); tap("^Settings$"); see("Always on"); rest("Settings"); home()
        # The clock and the light of the day may each change once in between.
        return fail(f"frames drawn while nobody touched it for 4 seconds: {drawn}") if any(v > 6 for v in drawn.values()) else f"frames in 4 quiet seconds: {drawn}"
    finally:
        for k, v in before.items(): shell(f"settings delete global {k}" if v in ("null", "") else f"settings put global {k} {v}")

def version(): return (re.search(r"versionName=(\S+)", shell(f"dumpsys package {APP}")) or ["", "not installed"])[1]
def switches(): return [n[4] for n in screen() if "Switch" in n[5] or n[4]]
def release():
    """Installs it the three ways the owner will."""
    others = [a for a in re.findall(r"^\s+([\w.]+)/", shell("cmd package query-activities --brief -a android.intent.action.MAIN -c android.intent.category.HOME"), re.M) if not a.startswith(APP) and "settings" not in a]
    other = next(o for o in ("com.sec.android.app.launcher", "com.android.launcher3", *others) if o in others)
    def fresh():
        sh("uninstall", APP, wait=120); install(APK)
        if version() != VERSION: fail(f"{version()} is installed")
        shell(f"am start -n {APP}/.MainActivity"); see("^Ask or open anything$", 20)
        make_home(); home(); until("our home screen", lambda: front() == APP)
        # Nothing is connected: no Mac, no permissions, no keys.
        tap("^Ask or open anything$"); write("setti"); see("^Settings$"); enter(); until("Settings", lambda: "settings" in front())
        home(); see("^Ask or open anything$")
        for page in ("^Widgets$", "^Now$", "^Settings$"): tap(page); time.sleep(.5)
        home(); see("^Ask or open anything$")
        return f"{VERSION}, as the home app, with nothing connected"
    record("ReleaseTest", "Fresh install", fresh)
    def back():
        shell(f"cmd role add-role-holder android.app.role.HOME {other}"); time.sleep(1); home(); until("the other home app", lambda: front() == other)
        make_home(); home(); until("ours again", lambda: front() == APP)
        sh("uninstall", APP, wait=120); time.sleep(2); home(); until("the phone's own home app", lambda: front() == other, 20)
        left = f"package:{APP}" in shell("pm list packages").splitlines()
        return fail("it is still there") if left or holder() != other else f"{other} is back by itself after uninstalling"
    record("ReleaseTest", "Way back", back)
    def update():
        install(OLD); was = version(); shell(f"pm grant {APP} android.permission.POST_NOTIFICATIONS"); make_home()
        m = Demo()
        try:
            home(); pair(m); m.say("card", "card"); see("Thursday 9 pm works")
            tap("^Settings$"); tap("^This phone$"); tap("^Quiet hours"); time.sleep(1); on = switches()
            home(); install(APK); home()
            if version() != VERSION: fail(f"{version()} is installed")
            if holder() != APP: fail("it is no longer the home app")
            see("Thursday 9 pm works", 20); see("^Ask or open anything$")
            tap("^Settings$"); tap("^This phone$"); see("^Quiet hours"); time.sleep(1); now = switches()
            if now != on or True not in on: fail(f"switches were {on} and are {now}")
            home(); m.say("direct", "run done"); see("oat milk")   # still paired: something new arrives
            return f"{was} to {VERSION}: still the home app, still connected, the card and the settings are there"
        finally: m.stop()
    record("ReleaseTest", "Update", update)

def main():
    shell("logcat -b crash -c"); shell("input keyevent 224")
    if "--release" in flags:
        # The test build is a home app too. Whenever it comes or goes, Android asks which one to use. The owner's phone doesn't have it.
        # So it stays off until everything is done.
        shell(f"pm disable-user --user 0 {APP}.dev"); release()
    if version() != VERSION: sys.exit(f"install {APK} first")
    shell(f"pm grant {APP} android.permission.POST_NOTIFICATIONS"); make_home()
    for how in (["cover", "open"] if WHO == "emulator" else ["phone"]):
        if WHO == "emulator": subprocess.run(["scripts/emulator.sh", how], stdin=subprocess.DEVNULL, capture_output=True); time.sleep(2)
        walk(how)
    record("ReleaseTest", "No crash", lambda: fail(f"{crashes()[0]} crashes") if crashes()[0] else f"of the app; Android's own start fell over {crashes()[1]} times while the app was being replaced" if crashes()[1] else None)

if __name__ == "__main__":
    try: main()
    finally: shell(f"pm enable {APP}.dev")
    os.makedirs(".tmp/device", exist_ok=True)
    with open(f".tmp/device/journeys-{WHO}.xml", "w") as out:
        out.write(f'<testsuite name="journeys" tests="{len(results)}" version="{VERSION}" apk="{hashlib.sha256(open(APK, "rb").read()).hexdigest()}" timestamp="{time.strftime("%Y-%m-%d %H:%M")}">\n')
        for suite, name, took, bad, skip in results:
            out.write(f'<testcase classname="com.ryderdavid.pilauncher.{suite}" name={quoteattr(name)} time="{took:.1f}">{"<failure message=" + quoteattr(bad) + "/>" if bad else ""}{"<skipped/>" if skip else ""}</testcase>\n')
        out.write("</testsuite>\n")
    bad = [r for r in results if r[3]]
    print(f"{len(results)} done, {len(bad)} failed, {len([r for r in results if r[4]])} skipped")
    sys.exit(1 if bad else 0)
