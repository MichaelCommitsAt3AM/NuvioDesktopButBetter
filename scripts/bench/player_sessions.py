"""Per-play timings from the native player log (nuvio-player.log), merged with the bridge log's stream search.
For each bridge_playback_start: when the search started (bridge log), player attached, presented, first video
size known (first bridgeControlsLayoutVideoActual) and first heartbeat with playing=true.
Usage: python -I player_sessions.py [YYYY-MM-DD]
"""
import os, re, sys
from datetime import datetime, timezone

day = sys.argv[1] if len(sys.argv) > 1 else datetime.now(timezone.utc).strftime("%Y-%m-%d")
plog = os.path.join(os.environ["APPDATA"], "Nuvio", "logs", "nuvio-player.log")
blog = os.environ.get("BRIDGE_LOG") or os.path.join(os.environ["APPDATA"], "com.nuvio.media.desktop", "logs", "bridge-diagnostics.log")


def ts(s):
    s = s.rstrip("Z")
    base, _, frac = s.partition(".")
    return datetime.strptime(base, "%Y-%m-%dT%H:%M:%S").replace(tzinfo=timezone.utc).timestamp() + float("0." + (frac or "0"))


searches = []  # (t, video, addon results)
for ln in open(blog, encoding="utf-8", errors="replace"):
    m = re.match(r"^(\d{13})\s+.*Stream search started: type=\S+ video=(\S+)", ln)
    if m:
        searches.append([int(m.group(1)) / 1000, m.group(2), []])
        continue
    m = re.match(r"^(\d{13})\s+.*Stream results published: video=(\S+) source=(.+?) count=(\d+).*elapsedMs=(\d+)", ln)
    if m and searches and searches[-1][1] == m.group(2):
        searches[-1][2].append("%s %ss n=%s" % (m.group(3), int(m.group(5)) / 1000, m.group(4)))

plays, cur = [], None
for ln in open(plog, encoding="utf-8", errors="replace"):
    if not ln.startswith(day):
        continue
    parts = ln.split(" | ")
    t, ev = ts(parts[0]), parts[2].strip() if len(parts) > 2 else ""
    rest = " | ".join(parts[3:]).strip()
    if ev == "bridge_playback_start":
        cur = {"start": t}
        plays.append(cur)
        continue
    if cur is None:
        continue
    if ev == "player_attach_requested" and "attach" not in cur:
        cur["attach"] = t
        m = re.search(r"initialPositionMs=(\d+)", rest)
        cur["resume_ms"] = int(m.group(1)) if m else 0
    elif ev == "player_attach_completed" and "created" not in cur:
        cur["created"] = t
    elif ev == "bridge_playback_presented" and "presented" not in cur:
        cur["presented"] = t
    elif "LayoutVideoActual" in rest and "video" not in cur:
        cur["video"] = t
    elif ev == "player_heartbeat" and "playing=true" in rest and "playing" not in cur:
        cur["playing"] = t
    elif ev in ("player_close_action_received",) and "closed" not in cur:
        cur["closed"] = t

print("%-19s %-15s %6s %6s %6s %6s %6s %6s  %s" % ("play start (UTC)", "video", "search", "start", "mpv", "shown", "1st vid", "TOTAL", "resume / addons"))
for p in plays:
    s = max((x for x in searches if x[0] <= p["start"] + 0.5), key=lambda x: x[0], default=None)
    t0 = s[0] if s and p["start"] - s[0] < 30 else p["start"]
    rel = lambda k: ("%6.2f" % (p[k] - t0)) if k in p else "     -"
    first = p.get("video") or p.get("playing")
    print("%-19s %-15s %6s %6.2f %s %s %s %s  resume=%s  %s" % (
        datetime.fromtimestamp(p["start"], timezone.utc).strftime("%Y-%m-%d %H:%M:%S"),
        (s[1] if s and t0 != p["start"] else "?")[:15], "0.00" if t0 != p["start"] else "  ?",
        p["start"] - t0, rel("created"), rel("presented"), rel("video"),
        ("%6.2f" % (first - t0)) if first else "     -",
        "%d:%02d" % divmod(p.get("resume_ms", 0) // 1000, 60) if p.get("resume_ms") else "no",
        "; ".join(s[2]) if s and t0 != p["start"] else ""))
