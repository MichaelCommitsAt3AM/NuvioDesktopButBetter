"""How does the stream host answer range requests? Fresh vs reused connection, and parallel.
Usage: python -I range_probe.py "<addon name substring>" <type> <id>
Ranges: start, end (index), middle (resume-like), start again.
"""
import http.client, json, os, ssl, sys, threading, time, urllib.parse

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from bench_addon import find_addon, get_json, UA, CTX

name_sub, typ, vid = sys.argv[1:4]
base = find_addon(name_sub)[0].rsplit("/manifest.json", 1)[0]
data, _ = get_json("%s/stream/%s/%s.json" % (base, typ, urllib.parse.quote(vid)))
url = [s for s in data.get("streams") or [] if s.get("url")][0]["url"]


def follow(url):
    hops = 0
    while True:
        pu = urllib.parse.urlsplit(url)
        c = http.client.HTTPSConnection(pu.hostname, context=CTX, timeout=60)
        c.request("GET", pu.path + ("?" + pu.query if pu.query else ""), headers={"User-Agent": UA, "Range": "bytes=0-0"})
        r = c.getresponse(); r.read(); c.close()
        if r.status in (301, 302, 303, 307, 308):
            url = urllib.parse.urljoin(url, r.getheader("Location")); hops += 1; continue
        size = int((r.getheader("Content-Range") or "/0").split("/")[-1])
        return url, size, hops


t = time.perf_counter()
final, size, hops = follow(url)
print("resolved in %.2fs via %d redirects; host=%s size=%.1f GB" % (time.perf_counter() - t, hops, urllib.parse.urlsplit(final).hostname, size / 1e9))
pu = urllib.parse.urlsplit(final)
path = pu.path + ("?" + pu.query if pu.query else "")
ranges = {"start": (0, 1 << 20), "end": (size - (1 << 20), size - 1), "middle": (size // 3, size // 3 + (1 << 20)), "start2": (0, 1 << 20)}


def get(conn, a, b):
    t0 = time.perf_counter()
    conn.request("GET", path, headers={"User-Agent": UA, "Range": "bytes=%d-%d" % (a, b)})
    r = conn.getresponse()
    r.read(1)
    ttfb = time.perf_counter() - t0
    r.read()
    return ttfb, time.perf_counter() - t0, r.status


print("-- fresh connection per request")
for k, (a, b) in ranges.items():
    t0 = time.perf_counter()
    c = http.client.HTTPSConnection(pu.hostname, context=CTX, timeout=60)
    ttfb, tot, st = get(c, a, b); c.close()
    print("  %-7s status %d  first byte %.2fs  1MB %.2fs" % (k, st, time.perf_counter() - t0 - (tot - ttfb), time.perf_counter() - t0))
print("-- one reused connection")
c = http.client.HTTPSConnection(pu.hostname, context=CTX, timeout=60)
for k, (a, b) in ranges.items():
    ttfb, tot, st = get(c, a, b)
    print("  %-7s status %d  first byte %.2fs  1MB %.2fs" % (k, st, ttfb, tot))
c.close()
print("-- start + end + middle in parallel")
res = {}


def worker(k, a, b):
    c = http.client.HTTPSConnection(pu.hostname, context=CTX, timeout=60)
    res[k] = get(c, a, b); c.close()


t0 = time.perf_counter()
ths = [threading.Thread(target=worker, args=(k,) + ranges[k]) for k in ("start", "end", "middle")]
[th.start() for th in ths]; [th.join() for th in ths]
print("  all three done in %.2fs  (%s)" % (time.perf_counter() - t0, ", ".join("%s %.2f" % (k, v[1]) for k, v in res.items())))
