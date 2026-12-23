#!/usr/bin/env python3
"""Measures the installed app against the bar in the design, on the A35.   scripts/speed.py
Writes docs/speed.json and .tmp/device/speed.xml. A missed bar is reported with its number.
  --compiled   first does what Android does by itself in the night: compile what the app's profile lists"""
import json, os, re, subprocess, sys, time
from statistics import median
compiled = "--compiled" in sys.argv; only = "--scroll" in sys.argv; sys.argv = ["journeys.py", "a35"]
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__))); sys.dont_write_bytecode = True
import journeys as j
j.PORT = 4497
out = {}
def note(what, bar, unit, values, good, how):
    mid, worst = round(median(values), 2), round(max(values), 2)
    out[what] = {"bar": bar, "unit": unit, "median": mid, "worst": worst, "times": len(values), "met": good(mid), "how": how}
    print(f"{'met   ' if good(mid) else 'MISSED'} {what}: {mid} {unit} (worst {worst}, {len(values)} times), bar {bar} {unit}", flush=True)

def frames():
    """Every frame since the last reset, from Android itself."""
    text = j.shell(f"dumpsys gfxinfo {j.APP} framestats"); rows = []
    for part in re.findall(r"---PROFILEDATA---\n(.*?)---PROFILEDATA---", text, re.S):
        lines = part.strip().splitlines()
        if len(lines) < 2: continue
        head = lines[0].strip(",").split(",")
        rows += [dict(zip(head, map(int, l.strip(",").split(",")))) for l in lines[1:]]
    return [r for r in rows if r["Flags"] == 0]
def started(line):
    text = j.shell(line); return int(re.search(r"TotalTime: (\d+)", text)[1]), re.search(r"LaunchState: (\w+)", text)[1]

def trace(act, seconds=2):
    """The time from the finger touching the glass to the next finished frame, from Android's own trace."""
    j.shell("atrace --async_start -b 8192 input view gfx >/dev/null 2>&1"); time.sleep(.4); act(); time.sleep(seconds)
    text = j.sh("exec-out", "atrace", "--async_stop", "-b", "8192", "input", "view", "gfx", wait=60)
    pid = j.shell(f"pidof {j.APP}").strip()
    touch = None
    stacks = {}
    for line in text.splitlines():
        m = re.search(r"-(\d+)\s+\(\s*(\S+)\)\s+\[\d+\].*?\s(\d+\.\d+): tracing_mark_write: (.*?)\s*$", line)
        if not m or m[2] != pid: continue
        thread, at, mark = m[1], float(m[3]) * 1000, m[4]
        if mark.startswith("B|"):
            name = mark.split("|", 2)[2]; stacks.setdefault(thread, []).append(name)
            if touch is None and ("MotionEvent DOWN" in name or "ACTION_DOWN" in name): touch = at
        elif mark.startswith("E"):
            name = stacks.get(thread, [""]) and (stacks.get(thread) or [""]).pop()
            if touch is not None and name.startswith("DrawFrame"): return at - touch
    return None

if compiled: print("compiled:", j.shell(f"cmd package compile -m speed-profile -f {j.APP}", wait=300).strip())
state = re.search(r"status=([\w-]+)", j.shell(f"dumpsys package {j.APP}"))[1]; print("Android has it as:", state)
m = j.Demo()
try:
    j.pair(m); m.say("jobs", "jobs"); m.say("card", "card"); j.make_home(); j.home(); j.see("Thursday 9 pm works", 20)
    if only: started = lambda line: (0, 'COLD'); trace = lambda act: 0.0
    cold = []
    for _ in range(1 if only else 10):
        j.shell("am start -a android.settings.SETTINGS"); time.sleep(1); j.shell(f"am force-stop {j.APP}"); time.sleep(1)
        took, how = started(f"am start -W -n {j.APP}/.MainActivity"); cold.append(took); time.sleep(2)
        if how != "COLD": print("  not cold:", how)
    note("Main drawn after a cold start", 1000, "ms", cold, lambda v: v < 1000, "am start -W after a force-stop")
    warm = []
    for _ in range(1 if only else 20):
        j.shell("am start -a android.settings.SETTINGS"); time.sleep(1.2)
        warm.append(started(f"am start -W -a android.intent.action.MAIN -c android.intent.category.HOME")[0]); time.sleep(.6)
    note("Main drawn after Home", 300, "ms", warm, lambda v: v < 300, "am start -W with another app in front")
    tap = []
    for words in ["^House$", "^Now$", "^Reading$", "^Now$", "^Settings$", "^Ask or open anything$"] * (0 if only else 3):
        j.home(); time.sleep(1); hit = j.find(words)
        if not hit: continue
        a, b, c, d = hit[0][0]; took = trace(lambda: j.shell(f"input tap {(a + c) // 2} {(b + d) // 2}"))
        if took is not None: tap.append(took)
    if tap: note("A tap shows a reaction", 100, "ms", tap, lambda v: v < 100, "atrace: the touch reaching the app until the next finished frame")
    slow = []; counts = []
    def scroll(page, go):
        go(); time.sleep(1.5); j.shell(f"dumpsys gfxinfo {j.APP} reset")
        for _ in range(4): j.shell("input swipe 540 1700 540 700 220"); time.sleep(.5); j.shell("input swipe 540 900 540 1900 220"); time.sleep(.5)
        text = j.shell(f"dumpsys gfxinfo {j.APP}"); total = int(re.search(r"Total frames rendered: (\d+)", text)[1]); late = int(re.search(r"Janky frames: (\d+)", text)[1])
        slow.append(100 * late / total if total > 50 else 0); counts.append((page, total, late)); print("  ", page, total, "frames,", late, "late", flush=True)
    def article(): j.home(); j.tap("^Reading$"); j.tap("^Threat modelling a home network"); j.see("Start with what you would miss most")
    for _ in range(3):
        scroll("Now", j.home)
        scroll("Reading", lambda: (j.home(), j.tap("^Reading$")))
        scroll("House", lambda: (j.home(), j.tap("^House$")))
        scroll("An article", article)
    total, late = sum(c[1] for c in counts), sum(c[2] for c in counts)
    out["Scrolling"] = {"bar": 1, "unit": "% slow frames", "median": round(100 * late / total, 2), "worst": round(max(slow), 2), "times": total, "met": 100 * late / total < 1, "how": "dumpsys gfxinfo, janky frames, while four pages are scrolled",
                        "pages": {p: f"{sum(c[2] for c in counts if c[0] == p)} of {sum(c[1] for c in counts if c[0] == p)}" for p in dict.fromkeys(c[0] for c in counts)}}
    print("met   " if out["Scrolling"]["met"] else "MISSED", f"Scrolling: {late} of {total} frames were slow, {100 * late / total:.2f}%, bar 1%")
    # Pages: a flick to each side and back, Settings and all apps and back.
    j.home(); time.sleep(1); x1, y1, x2, y2 = j.find("^Settings$")[0][0]; pages = []
    ways = ["input swipe 250 1100 850 1100 160", "input swipe 850 1100 250 1100 160", "input swipe 850 1100 250 1100 160", "input swipe 250 1100 850 1100 160", f"input tap {(x1 + x2) // 2} {(y1 + y2) // 2}", "input keyevent 4"]
    for _ in range(4):
        j.home(); time.sleep(.8)
        for n, way in enumerate(ways):
            j.shell(f"dumpsys gfxinfo {j.APP} reset"); j.shell(way); time.sleep(.6); text = j.shell(f"dumpsys gfxinfo {j.APP}")
            pages.append((n, int(re.search(r"Total frames rendered: (\d+)", text)[1]), int(re.search(r"Janky frames: (\d+)", text)[1])))
    total, late = sum(p[1] for p in pages), sum(p[2] for p in pages); names = ["to Reading", "back to Now", "to House", "back to Now again", "to Settings", "back from Settings"]
    each = {name: f"{sum(p[2] for p in pages if p[0] == n)} of {sum(p[1] for p in pages if p[0] == n)}" for n, name in enumerate(names)}
    out["Moving between pages"] = {"bar": 5, "unit": "% slow frames", "median": round(100 * late / total, 2), "worst": round(max(100 * p[2] / max(p[1], 1) for p in pages), 2), "times": total, "met": 100 * late / total < 5, "how": "dumpsys gfxinfo, janky frames, while pages change", "pages": each}
    print("met   " if out["Moving between pages"]["met"] else "MISSED", f"Moving between pages: {late} of {total} frames were slow, {100 * late / total:.2f}%, bar 5%", each)
finally: m.stop()
out = {"version": j.VERSION, "phone": "SM-A356U, Android 16", "when": time.strftime("%Y-%m-%d"), "compiled": state, "numbers": out}
if only: sys.exit()
json.dump(out, open("docs/speed.json", "w"), indent=1)
report = open("docs/RELEASE-REPORT.md").read(); top = "| What | Usual | Worst | Bar | Met |\n|---|---|---|---|---|\n"
rows = "".join(f"| {k} | {v['median']:g} {v['unit']} | {v['worst']:g} {v['unit']} | {v['bar']:g} {v['unit']} | {'yes' if v['met'] else '**no**'} |\n" for k, v in out["numbers"].items())
open("docs/RELEASE-REPORT.md", "w").write(re.sub(re.escape(top) + r"(\|.*\n)*", lambda _: top + rows, report))
wanted = 5; have = len(out["numbers"])
with open(".tmp/device/speed.xml", "w") as f:
    f.write(f'<testsuite name="speed" tests="1"><testcase classname="com.ryderdavid.pilauncher.ProductQualityTest" name="Speed[{have} numbers recorded]">{"" if have == wanted else "<failure message=%r/>" % "a number is missing"}</testcase></testsuite>\n')
