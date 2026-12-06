"""Time an installed addon end to end: stream list, then first video bytes of the top stream.

Reads the addon URL from the app's own settings (active profile), never prints tokens.
Usage: python -I bench_addon.py "<addon name substring>" <type> <imdb id[:s:e]> [runs] [out.jsonl]
"""
import json, os, re, ssl, sys, time, urllib.parse, urllib.request, http.client

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from nuvioprops import props

UA = "Mozilla/5.0 NuvioBench"
CTX = ssl.create_default_context()


def find_addon(name_sub):
    a = props("nuvio_addons.properties")
    active = json.loads(props("nuvio_profiles.properties")["profiles"]).get("activeProfileIndex", 1)
    cache = {e["url"]: e.get("payload") for e in json.loads(a["cached_manifest_payloads"])["entries"]}
    for u in json.loads(a["installed_addon_urls_%d" % active]):
        p = cache.get(u)
        if isinstance(p, str):
            p = json.loads(p)
        if p and name_sub.lower() in (p.get("name") or "").lower():
            return u, p.get("name")
    raise SystemExit("addon not found: " + name_sub)


def get_json(url):
    t0 = time.perf_counter()
    req = urllib.request.Request(url, headers={"User-Agent": UA, "Accept": "application/json"})
    with urllib.request.urlopen(req, timeout=120, context=CTX) as r:
        body = r.read()
    return json.loads(body), time.perf_counter() - t0


def first_bytes(url, want=4 * 1024 * 1024):
    """Follow redirects manually; time each hop, first byte, and `want` bytes."""
    t0 = time.perf_counter()
    hops = []
    for _ in range(10):
        pu = urllib.parse.urlsplit(url)
        conn_cls = http.client.HTTPSConnection if pu.scheme == "https" else http.client.HTTPConnection
        kw = {"context": CTX} if pu.scheme == "https" else {}
        conn = conn_cls(pu.hostname, pu.port, timeout=120, **kw)
        path = pu.path + ("?" + pu.query if pu.query else "")
        hs = time.perf_counter()
        conn.request("GET", path or "/", headers={"User-Agent": UA, "Range": "bytes=0-"})
        resp = conn.getresponse()
        hop_t = time.perf_counter() - hs
        hops.append({"host": pu.hostname, "status": resp.status, "s": round(hop_t, 3)})
        if resp.status in (301, 302, 303, 307, 308):
            url = urllib.parse.urljoin(url, resp.getheader("Location"))
            resp.read(); conn.close()
            continue
        if resp.status >= 400:
            conn.close()
            return {"error": resp.status, "hops": hops, "total_s": round(time.perf_counter() - t0, 3)}
        first = resp.read(1)
        ttfb = time.perf_counter() - t0
        got = len(first)
        while got < want:
            chunk = resp.read(min(256 * 1024, want - got))
            if not chunk:
                break
            got += len(chunk)
        t_buf = time.perf_counter() - t0
        size = resp.getheader("Content-Range") or resp.getheader("Content-Length")
        conn.close()
        return {"hops": hops, "ttfb_s": round(ttfb, 3), "buffer_4mb_s": round(t_buf, 3),
                "bytes": got, "size_hdr": size, "final_host": pu.hostname}
    return {"error": "too many redirects", "hops": hops}


def describe(s):
    bh = s.get("behaviorHints") or {}
    text = " ".join(str(s.get(k) or "") for k in ("name", "title", "description"))
    m = re.search(r"\b([0-9a-fA-F]{40})\b", (s.get("url") or "") + " " + json.dumps(bh))
    return {
        "filename": bh.get("filename"),
        "size": bh.get("videoSize"),
        "infohash": s.get("infoHash") or (m.group(1).lower() if m else None),
        "label": re.sub(r"\s+", " ", text)[:160],
        "url_host": urllib.parse.urlsplit(s.get("url") or "").hostname,
        "kind": "url" if s.get("url") else ("infoHash" if s.get("infoHash") else "other"),
    }


def main():
    name_sub, typ, vid = sys.argv[1:4]
    runs = int(sys.argv[4]) if len(sys.argv) > 4 else 1
    out = sys.argv[5] if len(sys.argv) > 5 else None
    base, name = find_addon(name_sub)
    base = base.rsplit("/manifest.json", 1)[0]
    for i in range(runs):
        rec = {"addon": name, "type": typ, "id": vid, "run": i + 1, "at": time.strftime("%H:%M:%S")}
        t0 = time.perf_counter()
        data, t_list = get_json("%s/stream/%s/%s.json" % (base, typ, urllib.parse.quote(vid)))
        streams = data.get("streams") or []
        rec["list_s"] = round(t_list, 3)
        rec["stream_count"] = len(streams)
        playable = [s for s in streams if s.get("url")]
        if not playable:
            rec["note"] = "no direct url streams"
            print(json.dumps(rec)); continue
        top = playable[0]
        rec["top"] = describe(top)
        fb = first_bytes(top["url"])
        rec["play"] = fb
        rec["total_to_first_byte_s"] = round(t_list + fb["ttfb_s"], 3) if "ttfb_s" in fb else None
        print(json.dumps(rec))
        if out:
            with open(out, "a", encoding="utf-8") as f:
                f.write(json.dumps(rec) + "\n")
        time.sleep(2)


if __name__ == "__main__":
    main()
