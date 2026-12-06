"""Open-ended (bytes=X-) vs bounded (bytes=X-Y) range requests: time to first byte and to 1 MB,
fresh connection each, at random offsets (so the CDN hasn't cached them).
Usage: python -I range_kind.py "<addon name substring>" <type> <id> [rounds]
"""
import http.client, os, random, statistics as st, sys, time, urllib.parse

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from bench_addon import find_addon, get_json, UA, CTX

name_sub, typ, vid = sys.argv[1:4]
rounds = int(sys.argv[4]) if len(sys.argv) > 4 else 5
base = find_addon(name_sub)[0].rsplit("/manifest.json", 1)[0]
data, _ = get_json("%s/stream/%s/%s.json" % (base, typ, urllib.parse.quote(vid)))
url = [s for s in data.get("streams") or [] if s.get("url")][0]["url"]
while True:
    pu = urllib.parse.urlsplit(url)
    c = http.client.HTTPSConnection(pu.hostname, context=CTX, timeout=60)
    c.request("GET", pu.path + ("?" + pu.query if pu.query else ""), headers={"User-Agent": UA, "Range": "bytes=0-0"})
    r = c.getresponse(); r.read(); c.close()
    if r.status in (301, 302, 303, 307, 308):
        url = urllib.parse.urljoin(url, r.getheader("Location")); continue
    size = int((r.getheader("Content-Range") or "/0").split("/")[-1]); break
path = pu.path + ("?" + pu.query if pu.query else "")
MB = 1 << 20


def one(rng):
    c = http.client.HTTPSConnection(pu.hostname, context=CTX, timeout=60)
    t0 = time.perf_counter()
    c.request("GET", path, headers={"User-Agent": UA, "Range": rng})
    r = c.getresponse()
    r.read(1); ttfb = time.perf_counter() - t0
    got = 1
    while got < MB:
        b = r.read(min(65536, MB - got))
        if not b: break
        got += len(b)
    t1 = time.perf_counter() - t0
    c.close()
    return ttfb, t1


res = {"open": [], "bounded": []}
for i in range(rounds):
    for kind in random.sample(["open", "bounded"], 2):
        off = random.randrange(0, size - 4 * MB)
        rng = "bytes=%d-" % off if kind == "open" else "bytes=%d-%d" % (off, off + 4 * MB - 1)
        res[kind].append(one(rng))
for k, v in res.items():
    print("%-8s first byte median %.2fs %s | 1MB median %.2fs" % (k, st.median(x[0] for x in v), [round(x[0], 2) for x in v], st.median(x[1] for x in v)))
