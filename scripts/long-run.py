#!/usr/bin/env python3
"""Uses the installed app by itself for two hours while the connection comes and goes and the service is killed.
At the end nothing may be missing or done twice, and nothing may have crashed.

  scripts/long-run.py [minutes] [seed]     on the emulator; result in .tmp/device/long-run.xml
"""
import json, os, random, re, subprocess, sys, threading, time
from xml.sax.saxutils import quoteattr
minutes = float(sys.argv[1]) if len(sys.argv) > 1 else 120
seed = int(sys.argv[2]) if len(sys.argv) > 2 else int(time.time())
sys.argv = ["journeys.py", "emulator"]
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__))); sys.dont_write_bytecode = True
import journeys as j
j.PORT = 4598
dice = random.Random(seed)

class Mac:
    def __init__(self):
        self.lock = threading.Lock()
        self.run = subprocess.Popen(["node", "--disable-warning=ExperimentalWarning", "test/long-target.ts", str(j.PORT)], cwd="service", stdin=subprocess.PIPE, stdout=subprocess.PIPE, text=True)
    def say(self, command):
        with self.lock:
            self.run.stdin.write(command + "\n"); self.run.stdin.flush()
            while True:
                line = self.run.stdout.readline()
                if not line: raise j.Failed("the Mac's stand-in is gone")
                if line.startswith("{"): break
        answer = json.loads(line)
        if "error" in answer: raise j.Failed(answer["error"])
        return answer
    def link(self): return self.say("link")["link"]

mac = Mac(); count = 0; yes = set(); no = set(); answered = 0; lost = []; stuck = []; kills = 0; losses = 0; carried = 0; away = threading.Event(); over = threading.Event()
def log(*words): print(time.strftime("%H:%M:%S"), *words, flush=True)

def trouble():
    """Pulls the cable for a while, or kills the service, at moments nobody chose."""
    global kills, losses
    luck = random.Random(seed + 1)
    while not over.wait(luck.uniform(15, 75)):
        try:
            if luck.random() < .5: kills = mac.say("kill")["kills"]
            else:
                losses += 1; j.sh("reverse", "--remove", f"tcp:{j.PORT}"); over.wait(luck.uniform(1, 25)); j.sh("reverse", f"tcp:{j.PORT}", f"tcp:{j.PORT}")
        except Exception as why: log("trouble with the trouble:", why)

def number():
    global count; count += 1; return 1000 + count
def calm():
    """What the owner does when something was cut off: carry on, and say whether it happened."""
    global carried
    try: carried += mac.say("carry")["carried"]; mac.say("settle")
    except j.Failed as why: log("calm:", why)
def shows(words, seconds):
    end = time.time() + seconds; tried = 0
    while time.time() < end:
        if j.find(words): return True
        if time.time() > end - seconds * .6 and tried < 6: tried += 1; calm()
    return False
YES = "^Send$|^Add it$|^Post$|^Write it$|^Do it$|^Add$"
def card(answer):
    n = number(); mac.say(f"card {n}"); j.home()
    if not shows(f"note {n}", 90): stuck.append(f"card {n} never came"); return log("card", n, "never came")
    seen = j.screen(); at = next((i for i, x in enumerate(seen) if re.search(f"note {n}", x[1])), None)
    find = lambda seen, at: next((x for x in seen[at:] if re.search(YES if answer else "^Not now$", x[1])), None) if at is not None else None
    button = find(seen, at)
    if not button: return log("card", n, "went before it could be answered")
    (yes if answer else no).add(n)
    for again in range(4):
        a, b, c, d = button[0]; j.touch((a + c) // 2, (b + d) // 2); time.sleep(.5)
        # The screen was read two seconds ago. If the card moved since, the tap opened it instead of answering it. Only Now itself tells:
        # as long as the card stands there, it has no answer. A screen that couldn't be read tells nothing.
        j.home(); seen = []
        while not any(x[1] == "Ask or open anything" for x in seen): seen = j.screen()
        at = next((i for i, x in enumerate(seen) if re.search(f"note {n}$", x[1])), None); button = find(seen, at)
        if not button: return
        log("card", n, "had moved under the tap")
    stuck.append(f"card {n} took no answer")
def question():
    global answered
    n = number(); j.home(); j.tap("^Ask or open anything$"); j.write(f"What about question {n}"); j.tap("^Ask Pi$", nth=-1)
    end = time.time() + 120
    while time.time() < end:
        if j.find(rf"answer to number {n} is {n * 7}\b.*say all of it"): answered += 1; return
        again = j.find("^Carry on$|^Try again$|^Send again$|^Ask again$")
        if again: a, b, c, d = again[-1][0]; j.touch((a + c) // 2, (b + d) // 2); time.sleep(1)
    lost.append(n); log("no answer to", n, [x[1][:60] for x in j.screen() if x[1]][:20])
    os.makedirs(".tmp/device", exist_ok=True); open(f".tmp/device/lost-{n}.png", "wb").write(j.sh("exec-out", "screencap", "-p", binary=True))
def wander():
    j.home()
    for _ in range(dice.randint(3, 9)):
        what = dice.choice(["Reading", "Now", "House", "Settings", "swipe", "swipe", "back", "scroll", "scroll", "app", "fold"])
        if what in ("Reading", "Now", "House", "Settings"):
            hit = j.find(f"^{what}$")
            if hit: a, b, c, d = hit[0][0]; j.touch((a + c) // 2, (b + d) // 2)
        elif what == "swipe": x, y = dice.choice([(900, 200), (200, 900)]); j.shell(f"input swipe {x} 900 {y} 900 {dice.randint(60, 300)}")
        elif what == "scroll": j.free_scroll()
        elif what == "back": j.shell("input keyevent 4")
        elif what == "app": j.shell("am start -a android.settings.SETTINGS"); time.sleep(1); j.home()
        elif what == "fold": subprocess.run(["scripts/emulator.sh", dice.choice(["cover", "open"])], stdin=subprocess.DEVNULL, capture_output=True); time.sleep(1)
        time.sleep(dice.uniform(0, 1.2))

def memory(): return int((re.search(r"TOTAL PSS:\s+(\d+)", j.shell(f"dumpsys meminfo {j.APP}")) or [0, 0])[1]) // 1024
bad = []
try:
    j.shell("logcat -b crash -c"); j.shell("input keyevent 224"); j.make_home(); j.pair(mac); j.wire()
    began = time.time(); first = memory(); most = first; steps = 0; pid = j.shell(f"pidof {j.APP}").strip(); restarts = 0
    log(f"seed {seed}, {minutes:g} minutes, {first} MB")
    threading.Thread(target=trouble, daemon=True).start()
    while time.time() - began < minutes * 60:
        steps += 1
        try: dice.choices([lambda: card(True), lambda: card(False), question, wander], [4, 2, 3, 3])[0]()
        except j.Failed as why: log("step:", str(why)[:300])
        now = j.shell(f"pidof {j.APP}").strip()
        if now != pid: restarts += 1; pid = now
        if steps % 20 == 0: most = max(most, memory()); log(f"{(time.time() - began) / 60:.0f} min, {steps} steps, {kills} kills, {losses} losses, {answered} answers, {memory()} MB, {j.crashes()} crashes")
    over.set(); time.sleep(3); j.sh("reverse", f"tcp:{j.PORT}", f"tcp:{j.PORT}"); j.home()
    for _ in range(8): time.sleep(5); calm()
    state = mac.say("state"); sent = state["sent"]
    twice = sorted({t for t in sent if sent.count(t) > 1}); missing = [n for n in yes if f"note {n}" not in sent]; wrong = [n for n in no if f"note {n}" in sent]
    waiting = [c[0] for c in state["cards"] if c[1] == "pending"]
    if waiting: bad.append(f"still waiting for an answer: {waiting}")
    if j.crashes()[0]: bad.append(f"{j.crashes()[0]} crashes: {j.shell('logcat -d -b crash')[:800]}")
    anr = j.shell("dumpsys activity processes").count(f"ANR in {j.APP}") + j.shell("logcat -d -b events").count(f"am_anr") * (f"am_anr" in j.shell("logcat -d -b events") and j.APP in "".join(l for l in j.shell("logcat -d -b events").splitlines() if "am_anr" in l))
    if anr: bad.append(f"it stopped answering {anr} times")
    if twice: bad.append(f"done twice: {twice}")
    if missing: bad.append(f"a yes that was lost: {missing}")
    if wrong: bad.append(f"done after a no: {wrong}")
    if lost: bad.append(f"answers that never came: {lost}")
    if stuck: bad.append(f"cards that never came: {stuck}")
    log(f"{minutes:g} minutes, {steps} steps, {kills} kills of the service, {losses} times without a connection, {carried} jobs cut off and carried on, {answered} of {answered + len(lost)} questions answered, {len(yes)} yes and {len(no)} no, {len(sent)} done, {restarts} restarts of the app, memory {first} MB to {memory()} MB, at most {most} MB")
    log("OK" if not bad else f"FAILED: {bad}")
except Exception as why:
    bad.append(f"{type(why).__name__}: {why}"); log("FAILED", bad)
finally:
    over.set()
    try: mac.run.stdin.write("quit\n"); mac.run.stdin.flush(); mac.run.wait(10)
    except Exception: mac.run.kill()
    os.makedirs(".tmp/device", exist_ok=True)
    name = f"Long run[{minutes:g} minutes]" if minutes >= 120 else f"Trial of {minutes:g} minutes"
    with open(".tmp/device/long-run.xml" if minutes >= 120 else ".tmp/long-trial.xml", "w") as out:
        out.write(f'<testsuite name="long-run" tests="1"><testcase classname="com.ryderdavid.pilauncher.ProductQualityTest" name={quoteattr(name)}>{"<failure message=" + quoteattr(str(bad)) + "/>" if bad else ""}</testcase></testsuite>\n')
sys.exit(1 if bad else 0)
