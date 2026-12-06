"""Drive the emulator for the device proof: ui.py tap|wait <resource-id|text>, dump, type <text>, shot <file>.

The sheet and the example set testTagsAsResourceId, so the support-* tags are resource ids. On a slow
emulator `uiautomator dump` lags behind the screen: confirm each step with `shot`, not the dump.
"""
import re, subprocess, sys, time, xml.etree.ElementTree as ET
import os
ADB = os.path.expanduser("~/Library/Android/sdk/platform-tools/adb")
def sh(*a): return subprocess.run([ADB, *a], capture_output=True, text=True).stdout
def nodes():
    sh("shell", "uiautomator", "dump", "/sdcard/ui.xml")
    xml = sh("exec-out", "cat", "/sdcard/ui.xml")
    return list(ET.fromstring(xml).iter("node"))
def find(label):
    for n in nodes():
        if n.get("resource-id") == label or n.get("text") == label or n.get("content-desc") == label:
            x1, y1, x2, y2 = map(int, re.findall(r"\d+", n.get("bounds")))
            return (x1 + x2) // 2, (y1 + y2) // 2, n
    return None
cmd = sys.argv[1]
if cmd == "tap":
    for _ in range(20):
        f = find(sys.argv[2])
        if f: sh("shell", "input", "tap", str(f[0]), str(f[1])); print("tapped", sys.argv[2], f[:2]); break
        time.sleep(0.5)
    else: sys.exit(f"not found: {sys.argv[2]}")
elif cmd == "wait":
    for _ in range(40):
        if find(sys.argv[2]): print("found", sys.argv[2]); break
        time.sleep(0.5)
    else: sys.exit(f"not found: {sys.argv[2]}")
elif cmd == "dump":
    for n in nodes():
        t = n.get("text") or n.get("content-desc") or ""
        rid = n.get("resource-id") or ""
        if t or rid: print(rid, "|", t[:90], "|", n.get("bounds"))
elif cmd == "type":
    sh("shell", "input", "text", sys.argv[2].replace(" ", "%s"))
elif cmd == "shot":
    open(sys.argv[2], "wb").write(subprocess.run([ADB, "exec-out", "screencap", "-p"], capture_output=True).stdout)
