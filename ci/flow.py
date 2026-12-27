#!/usr/bin/env python3
"""Uses the real app like a person would: fresh install, setup helper, dial, hang up. No test hooks."""
import os, re, subprocess, sys, time
import xml.etree.ElementTree as ET
PKG = "com.example.callhelper"; OUT = "out/screens"; os.makedirs(OUT, exist_ok=True)
os.environ["OMP_THREAD_LIMIT"] = "1" # tesseract crawls when its threads fight the emulator for the CPU
def adb(*a): return subprocess.run(["adb", *a], capture_output=True, text=True).stdout
def sh(c): return adb("shell", c)
def shot(n): open(f"{OUT}/{n}.png", "wb").write(subprocess.run(["adb", "exec-out", "screencap", "-p"], capture_output=True).stdout)
def nodes():
    for _ in range(6):
        if "dumped" in sh("rm -f /sdcard/w.xml; uiautomator dump /sdcard/w.xml 2>&1").lower():
            try: return list(ET.fromstring(sh("cat /sdcard/w.xml")).iter("node"))
            except ET.ParseError: pass
        time.sleep(1)
    return []
def match(ns, t): 
    r = re.compile(t, re.I)
    return [n for n in ns if r.fullmatch(n.get("text") or "") or r.fullmatch(n.get("content-desc") or "")]
# Reading the UI tree makes Android switch accessibility services off for a moment, which is exactly what
# is being tested. Once ours is on, read screenshots with OCR instead.
OCR = False; SOFT = False; FAILED = []
def ocr(png="/tmp/o.png"):
    if png == "/tmp/o.png": open(png, "wb").write(subprocess.run(["adb", "exec-out", "screencap", "-p"], capture_output=True).stdout)
    out = []
    # second pass picks out white text on coloured buttons and turns it black
    for mode in ([], ["-threshold", "85%", "-negate", "-fill", "white", "-draw", "color 5,1200 floodfill"]):
        subprocess.run(["convert", png, "-alpha", "off", "-colorspace", "Gray", *mode, "/tmp/o2.png"])
        lines = {}
        for r in subprocess.run(["tesseract", "/tmp/o2.png", "-", "--psm", "11", "tsv"], capture_output=True, text=True).stdout.splitlines()[1:]:
            c = r.split("\t")
            if len(c) == 12 and c[11].strip() and float(c[10]) > 30: lines.setdefault(tuple(c[1:5]), []).append((c[11], *map(int, c[6:10])))
        for w in lines.values():
            x1, y1 = min(i[1] for i in w), min(i[2] for i in w); x2, y2 = max(i[1]+i[3] for i in w), max(i[2]+i[4] for i in w)
            out.append({"text": " ".join(i[0] for i in w), "bounds": f"[{x1},{y1}][{x2},{y2}]"})
    return out
def find(t, secs=20):
    if OCR: secs = max(secs, 60)
    end = time.time() + secs
    while True:
        m = [n for n in ocr() if re.search(t, n["text"], re.I)] if OCR else match(nodes(), t)
        if m or time.time() > end: return m
        time.sleep(1)
def tap(t, secs=20, last=False):
    m = find(t, secs)
    if not m:
        shot("FAIL"); print("texts:", [n.get("text") for n in (ocr() if OCR else nodes()) if n.get("text")])
        print(f"FLOW FAIL: could not find '{t}'", flush=True)
        if not SOFT: sys.exit(1)
        FAILED.append(t); return
    x1, y1, x2, y2 = map(int, re.findall(r"\d+", m[-1 if last else 0].get("bounds")))
    sh(f"input tap {(x1+x2)//2} {(y1+y2)//2}"); time.sleep(1.5)
def top(): return (re.search(r"topResumedActivity=.*? (\S+/\S+)", sh("dumpsys activity activities")) or [0, "?"])[1]
def need(ok, what):
    print(("FLOW ok: " if ok else "FLOW FAIL: ") + what, flush=True)
    if not ok:
        shot("FAIL")
        if OCR: print("OCR reads:", [n["text"] for n in ocr()][:60])
        if not SOFT: sys.exit(1)
        FAILED.append(what); shot(f"FAIL{len(FAILED)}") # after setup, carry on so one run shows every problem
def wait(f, secs):
    end = time.time() + secs
    while not f():
        if time.time() > end: return False
        time.sleep(0.5)
    return True
def op(): return sh(f"appops get {PKG} ACCESS_RESTRICTED_SETTINGS").strip()

if __name__ != "__main__": raise ImportError("library use")
# What Android does to an app installed from a downloaded file
sh(f"appops set {PKG} ACCESS_RESTRICTED_SETTINGS deny")
sh(f"am start -W -n {PKG}/.MainActivity")
need(bool(find("Setup")), "setup helper opens by itself on first start")
shot("s1_first_start")
t0 = time.time(); r = [n["text"] for n in ocr()]; print(f"FLOW ocr check {time.time()-t0:.1f}s:", r[:12], flush=True)
need(any("Languages and downloads" in x for x in r), "screenshot reading works on this machine")
need(wait(lambda: match(nodes(), "Download"), 120), "translation downloaded, speech download offered")
tap("Download"); shot("s2_downloading")
need(bool(find("Allow microphone", 180)), "downloads finished, moved on to microphone")
tap("Allow microphone"); tap("While using the app")
need(bool(find("Allow phone calls")), "microphone allowed, moved on to phone"); tap("Allow phone calls"); tap("Allow")
need(bool(find("Open Accessibility, tap Call Helper.*")), "phone allowed, moved on to accessibility"); shot("s3_accessibility_part1")
tap("Open Accessibility"); time.sleep(2); shot("s4_android_settings"); tap("Call Helper"); shot("s5_after_tap")
print("FLOW restricted op after trying:", op(), flush=True)
if match(nodes(), "OK|Close|Got it"): tap("OK|Close|Got it")
sh(f"am start -n {PKG}/.MainActivity"); 
need(bool(find("Still off.*")), "helper shows how to unblock after Android refused"); shot("s6_accessibility_part2")
tap("Open App info"); tap("More options"); shot("s7_three_dots"); tap("Allow restricted settings"); time.sleep(1)
print("FLOW restricted op after allowing:", op(), flush=True)
sh(f"am start -n {PKG}/.MainActivity")
tap("Open Accessibility"); need(bool(find("Downloaded apps")), "Accessibility page opened, not the old App info page"); tap("Call Helper"); shot("s8_service_page")
tap("Use Call Helper"); shot("s9_android_confirm"); tap("Allow", 8, last=True)
need(wait(lambda: PKG in top(), 10), "came straight back to the app after switching on")
OCR = True
need(bool(find("Everything it needs is ready.*", 30)), "all needed steps done"); shot("s10_done")
tap("Start using Call Helper")

# Google Maps hand-offs
SOFT = True
sh(f"am start -a android.intent.action.SEND -t text/plain --es android.intent.extra.TEXT 'Restaurant Adler' -n {PKG}/.MainActivity")
need(bool(find("Google Maps did not include.*")), "share without a number explains what to do"); shot("d1_shared")
print("FLOW Android opens tel: links with:", sh("cmd package resolve-activity --brief -a android.intent.action.DIAL -d tel:+493012345").strip().splitlines()[-1:], flush=True)
sh("input keyevent HOME"); sh("am start -a android.intent.action.DIAL -d tel:+493012345"); time.sleep(3); shot("d2_tel_link"); sh("input keyevent BACK"); sh("input keyevent HOME")
print("FLOW Google Maps installed:", "com.google.android.apps.maps" in sh("pm list packages"), flush=True)

# A real (simulated network) call from our dialler
sh(f"am start -a android.intent.action.DIAL -d tel:0304441234 -n {PKG}/.MainActivity")
need(bool(find("^0304441234$")), "number filled in, not dialled"); need("mCallState=0" in sh("dumpsys telephony.registry"), "nothing dialled by itself")
shot("d3_dialler"); tap("Call with speaker on")
left = wait(lambda: PKG not in top(), 10); print("FLOW call screen appeared first:", left, top(), flush=True)
need(wait(lambda: PKG in top(), 20), "Call Helper came back over the call screen")
adb("emu", "gsm", "accept", "0304441234"); time.sleep(3)
a = sh("dumpsys audio")
print("FLOW audio:", [l.strip()[:160] for l in a.splitlines() if re.search(r"mode owner|actual mode|speakerphone|Active communication device|Computed Preferred", l, re.I)][:8], flush=True)
need("MODE_IN_CALL" in a, "phone is on the call")
rec = [l.strip()[:200] for l in a.splitlines() if PKG in l and "silenced" in l]
print("FLOW recording:", rec[-2:], flush=True); shot("d4_on_call")
need(bool(find("Listening.*")), "listening started by itself")
tap("End call"); need(wait(lambda: "mCallState=0" in sh("dumpsys telephony.registry"), 10), "End call hung up")
need(bool(find("New call")), "back to normal after the call"); shot("d5_after_call")

# Calling straight from Google Maps: the phone's own dialler makes the call, we only wait for speaker
sh(f"am start -n {PKG}/.MainActivity"); tap("^New call$"); tap("^Maps$"); time.sleep(4); shot("m1_maps")
need("com.google.android.apps.maps" in top(), "our Maps button opened Google Maps")
# This emulator has no earpiece, so every call starts on speaker and the app should appear by itself.
sh("am start -a android.intent.action.CALL -d tel:0307771234")
need(wait(lambda: PKG not in top() and "maps" not in top(), 8), "the phone's own call screen opened first")
adb("emu", "gsm", "accept", "0307771234")
need(wait(lambda: PKG in top(), 15), "Call Helper opened by itself when speaker came on"); time.sleep(3); shot("m3_popped_up")
need(bool(find("Listening.*")), "listening on the call from Maps")
tap("End call"); need(wait(lambda: "mCallState=0" in sh("dumpsys telephony.registry"), 10), "End call hung up")

print("FLOW result:", "all good" if not FAILED else f"{len(FAILED)} failed: {FAILED}", flush=True)
sys.exit(1 if FAILED else 0)
