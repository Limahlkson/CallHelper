#!/usr/bin/env python3
"""Uses the real app like a person would: fresh install, setup helper, dial, hang up. No test hooks."""
import os, re, subprocess, sys, time
import xml.etree.ElementTree as ET
PKG = "com.example.callhelper"; OUT = "out/screens"; os.makedirs(OUT, exist_ok=True)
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
def find(t, secs=20):
    end = time.time() + secs
    while True:
        m = match(nodes(), t)
        if m or time.time() > end: return m
        time.sleep(1)
def tap(t, secs=20, last=False):
    m = find(t, secs)
    if not m: shot("FAIL"); print("texts:", [n.get("text") for n in nodes() if n.get("text")]); sys.exit(f"FLOW FAIL: could not find '{t}'")
    x1, y1, x2, y2 = map(int, re.findall(r"\d+", m[-1 if last else 0].get("bounds")))
    sh(f"input tap {(x1+x2)//2} {(y1+y2)//2}"); time.sleep(1.5)
def top(): return (re.search(r"topResumedActivity=.*? (\S+/\S+)", sh("dumpsys activity activities")) or [0, "?"])[1]
def need(ok, what):
    print(("FLOW ok: " if ok else "FLOW FAIL: ") + what, flush=True)
    if not ok: shot("FAIL"); sys.exit(1)
def wait(f, secs):
    end = time.time() + secs
    while not f():
        if time.time() > end: return False
        time.sleep(0.5)
    return True
def op(): return sh(f"appops get {PKG} ACCESS_RESTRICTED_SETTINGS").strip()

# What Android does to an app installed from a downloaded file
sh(f"appops set {PKG} ACCESS_RESTRICTED_SETTINGS deny")
sh(f"am start -W -n {PKG}/.MainActivity")
need(bool(find("Setup")), "setup helper opens by itself on first start")
shot("s1_first_start")
need(wait(lambda: match(nodes(), "Download"), 120), "translation downloaded, speech download offered")
tap("Download"); shot("s2_downloading")
need(bool(find("Allow microphone", 180)), "downloads finished, moved on to microphone")
tap("Allow microphone"); tap("While using the app")
need(bool(find("Allow phone calls")), "microphone allowed, moved on to phone"); tap("Allow phone calls"); tap("Allow")
need(bool(find("Part 1:.*")), "phone allowed, moved on to accessibility, restriction noticed"); shot("s3_accessibility_part1")
tap("Open Accessibility"); time.sleep(2); shot("s4_android_settings"); tap("Call Helper"); shot("s5_after_tap")
print("FLOW restricted op after trying:", op(), flush=True)
if match(nodes(), "OK|Close|Got it"): tap("OK|Close|Got it")
sh(f"am start -n {PKG}/.MainActivity"); 
need(bool(find("Part 2:.*")), "helper moves to part 2 after Android refused"); shot("s6_accessibility_part2")
tap("Open App info"); tap("More options"); shot("s7_three_dots"); tap("Allow restricted settings"); time.sleep(1)
print("FLOW restricted op after allowing:", op(), flush=True)
sh(f"am start -n {PKG}/.MainActivity")
need(bool(find("Open Accessibility, tap Call Helper.*")), "restriction lifted, helper asks to switch it on")
tap("Open Accessibility"); tap("Call Helper"); shot("s8_service_page")
tap("Use Call Helper"); shot("s9_android_confirm"); tap("Allow", 8, last=True)
need(wait(lambda: PKG in top(), 10), "came straight back to the app after switching on")
need(bool(find("Everything it needs is ready.*", 30)), "all needed steps done"); shot("s10_done")
tap("Start using Call Helper")

# Google Maps hand-offs
sh(f"am start -a android.intent.action.SEND -t text/plain --es android.intent.extra.TEXT 'Restaurant Adler' -n {PKG}/.MainActivity")
need(bool(find("Google Maps did not include.*")), "share without a number explains what to do"); shot("d1_shared")
print("FLOW Android opens tel: links with:", sh("cmd package resolve-activity --brief -a android.intent.action.DIAL -d tel:+493012345").strip().splitlines()[-1:], flush=True)
sh("input keyevent HOME"); sh("am start -a android.intent.action.DIAL -d tel:+493012345"); time.sleep(3); shot("d2_tel_link"); sh("input keyevent BACK"); sh("input keyevent HOME")
print("FLOW Google Maps installed:", "com.google.android.apps.maps" in sh("pm list packages"), flush=True)

# A real (simulated network) call from our dialler
sh(f"am start -a android.intent.action.DIAL -d tel:5551234 -n {PKG}/.MainActivity")
need(bool(find("5551234")), "number filled in, not dialled"); need("mCallState=0" in sh("dumpsys telephony.registry"), "nothing dialled by itself")
shot("d3_dialler"); tap("Call with speaker on")
left = wait(lambda: PKG not in top(), 10); print("FLOW call screen appeared first:", left, top(), flush=True)
need(wait(lambda: PKG in top(), 20), "Call Helper came back over the call screen")
adb("emu", "gsm", "accept", "5551234"); time.sleep(3)
a = sh("dumpsys audio")
print("FLOW audio:", [l.strip()[:160] for l in a.splitlines() if re.search(r"mode owner|actual mode|speakerphone|Active communication device|Computed Preferred", l, re.I)][:8], flush=True)
need("MODE_IN_CALL" in a, "phone is on the call")
rec = [l.strip()[:200] for l in a.splitlines() if PKG in l and "silenced" in l]
print("FLOW recording:", rec[-2:], flush=True); shot("d4_on_call")
need(bool(find("Listening.*")), "listening started by itself")
tap("End call"); need(wait(lambda: "mCallState=0" in sh("dumpsys telephony.registry"), 10), "End call hung up")
need(bool(find("New call")), "back to normal after the call"); shot("d5_after_call")
