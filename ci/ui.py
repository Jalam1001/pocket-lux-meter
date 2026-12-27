#!/usr/bin/env python3
"""Reads a uiautomator dump. Usage:
   ui.py text FILE VIEW_ID      -> prints the view's text
   ui.py center FILE VIEW_ID    -> prints "x y" of the view's centre
"""
import re, sys, xml.etree.ElementTree as ET

mode, path, vid = sys.argv[1], sys.argv[2], "org.pocketlab.luxmeter:id/" + sys.argv[3]
for n in ET.parse(path).iter("node"):
    if n.get("resource-id") == vid:
        if mode == "text":
            print(n.get("text", ""))
        else:
            x1, y1, x2, y2 = map(int, re.findall(r"\d+", n.get("bounds")))
            print((x1 + x2) // 2, (y1 + y2) // 2)
        sys.exit(0)
sys.exit(1)
