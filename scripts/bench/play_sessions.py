"""Split the rewrite app's bridge-diagnostics.log into play sessions with times relative to the stream search.
Usage: python -I play_sessions.py [log path] [last N sessions]
"""
import os, re, sys

path = sys.argv[1] if len(sys.argv) > 1 and os.path.exists(sys.argv[1]) else os.path.join(
    os.environ["APPDATA"], "com.nuvio.media.desktop", "logs", "bridge-diagnostics.log")
last = int(sys.argv[-1]) if sys.argv[-1].isdigit() else 5
lines = open(path, encoding="utf-8", errors="replace").read().splitlines()
sessions, cur = [], None
for ln in lines:
    m = re.match(r"^(\d{13})\s+(.*)$", ln)
    if not m:
        continue
    t, msg = int(m.group(1)), m.group(2)
    if "Stream search started" in msg:
        cur = {"t0": t, "events": []}
        sessions.append(cur)
    if cur is None:
        continue
    if t - cur["t0"] > 60000:
        continue
    if re.search(r"Home event|Streams event|snapshot request", msg):
        continue
    cur["events"].append((t - cur["t0"], msg[:230]))
for s in sessions[-last:]:
    print("=" * 100)
    for dt, msg in s["events"]:
        print("%7.2fs  %s" % (dt / 1000, msg))
