"""Print the shape of an addon's first streams (keys, hosts, hashes), never full URLs or tokens.
Usage: python -I peek_streams.py "<addon name substring>" <type> <id> [count]
"""
import json, os, re, sys, time, urllib.parse

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from bench_addon import find_addon, get_json


def scrub(v):
    if isinstance(v, dict):
        return {k: scrub(x) for k, x in v.items()}
    if isinstance(v, list):
        return [scrub(x) for x in v[:5]]
    if isinstance(v, str) and v.startswith(("http://", "https://")):
        return urllib.parse.urlsplit(v).hostname + "/..."
    if isinstance(v, str) and v.startswith("magnet:"):
        return "magnet:..."
    if isinstance(v, str) and len(v) > 120:
        return v[:120] + "..."
    return v


name_sub, typ, vid = sys.argv[1:4]
n = int(sys.argv[4]) if len(sys.argv) > 4 else 2
base, name = find_addon(name_sub)
base = base.rsplit("/manifest.json", 1)[0]
data, t = get_json("%s/stream/%s/%s.json" % (base, typ, urllib.parse.quote(vid)))
streams = data.get("streams") or []
print(name, "list_s", round(t, 3), "count", len(streams))
kinds = {}
for s in streams:
    k = tuple(sorted(s.keys()))
    kinds[k] = kinds.get(k, 0) + 1
print("key sets:", kinds)
for s in streams[:n]:
    print(json.dumps(scrub(s), ensure_ascii=False, indent=1))
