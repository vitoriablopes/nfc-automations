#!/usr/bin/env python3
"""Auxiliar do teste de fumaça: encontra um elemento na tela (uiautomator dump) e toca nele.
Uso: ui.py tap "<texto ou content-desc>" [índice]   |   ui.py has "<texto>"   |   ui.py texts"""
import re, subprocess, sys, xml.etree.ElementTree as ET

def dump():
    subprocess.run(["adb", "shell", "uiautomator", "dump", "/sdcard/ui.xml"], capture_output=True)
    xml = subprocess.run(["adb", "exec-out", "cat", "/sdcard/ui.xml"], capture_output=True).stdout.decode("utf-8", "ignore")
    try:
        return ET.fromstring(xml[xml.index("<?xml"):] if "<?xml" in xml else xml)
    except Exception:
        return None

def find(root, label):
    out = []
    for n in root.iter("node"):
        if label in (n.get("text") or "") or label == (n.get("content-desc") or ""):
            m = re.findall(r"\d+", n.get("bounds", ""))
            if len(m) == 4:
                x1, y1, x2, y2 = map(int, m)
                out.append(((x1 + x2) // 2, (y1 + y2) // 2))
    return out

cmd = sys.argv[1]
root = dump()
if root is None:
    print("sem dump"); sys.exit(2)
if cmd == "texts":
    print([n.get("text") for n in root.iter("node") if n.get("text")]); sys.exit(0)
hits = find(root, sys.argv[2])
if cmd == "has":
    print("found" if hits else "missing"); sys.exit(0 if hits else 1)
idx = int(sys.argv[3]) if len(sys.argv) > 3 else 0
if len(hits) <= idx:
    print("não encontrado:", sys.argv[2]); sys.exit(1)
x, y = hits[idx]
subprocess.run(["adb", "shell", "input", "tap", str(x), str(y)])
print("tap", sys.argv[2], x, y)
