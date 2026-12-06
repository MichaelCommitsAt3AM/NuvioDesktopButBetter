"""Time a local-resolve (infoHash) addon the way the app plays it with TorBox.

Steps, as in LocalDebridAvailabilityService + TorboxDebridProviderApi.resolve:
  list -> checkcached (all hashes) -> [click] createtorrent(add_only_if_cached) -> mylist?id -> requestdl -> CDN.
Reads the addon URL and TorBox key from the app's settings (active profile); never prints them.
Usage: python -I bench_local.py "<addon name substring>" <type> <id> [runs] [out.jsonl] [infohash to force]
"""
import json, os, re, sys, time, urllib.parse, urllib.request

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from nuvioprops import props
from bench_addon import find_addon, get_json, first_bytes, UA, CTX

TB = "https://api.torbox.app"
VIDEO = (".mkv", ".mp4", ".avi", ".m4v", ".mov", ".ts", ".webm")


def api_key():
    active = json.loads(props("nuvio_profiles.properties")["profiles"]).get("activeProfileIndex", 1)
    return props("nuvio_debrid_settings.properties")["debrid_torbox_api_key_%d" % active].strip()


def tb(method, path, key, body=None, ctype=None):
    headers = {"User-Agent": UA, "Authorization": "Bearer " + key, "Accept": "application/json"}
    if ctype:
        headers["Content-Type"] = ctype
    req = urllib.request.Request(TB + path, data=body, method=method, headers=headers)
    t0 = time.perf_counter()
    try:
        with urllib.request.urlopen(req, timeout=120, context=CTX) as r:
            status, raw = r.status, r.read()
    except urllib.error.HTTPError as e:
        status, raw = e.code, e.read()
    dt = time.perf_counter() - t0
    try:
        data = json.loads(raw)
    except Exception:
        data = None
    return status, data, dt


def multipart(fields):
    b = "NuvioBench%d" % int(time.time() * 1000)
    parts = []
    for k, v in fields:
        parts.append("--%s\r\nContent-Disposition: form-data; name=\"%s\"\r\n\r\n%s\r\n" % (b, k, v))
    parts.append("--%s--\r\n" % b)
    return "".join(parts).encode(), "multipart/form-data; boundary=" + b


def magnet(s):
    m = "magnet:?xt=urn:btih:" + s["infoHash"].lower()
    fn = (s.get("behaviorHints") or {}).get("filename")
    if fn:
        m += "&dn=" + urllib.parse.quote(fn)
    for src in s.get("sources") or []:
        if src.startswith("tracker:"):
            m += "&tr=" + urllib.parse.quote(src[len("tracker:"):], safe="")
    return m


def pick_file(files, s, season, episode):
    vids = [f for f in files if (f.get("short_name") or f.get("name") or "").lower().endswith(VIDEO)] or files
    fn = ((s.get("behaviorHints") or {}).get("filename") or "").lower()
    if fn:
        for f in vids:
            if (f.get("short_name") or f.get("name") or "").lower().endswith(fn):
                return f
    if season is not None:
        pat = re.compile(r"s0*%d[ ._-]*e0*%d(?!\d)|\b%dx0*%d(?!\d)" % (season, episode, season, episode), re.I)
        for f in vids:
            if pat.search(f.get("name") or ""):
                return f
    return max(vids, key=lambda f: f.get("size") or 0) if vids else None


def main():
    name_sub, typ, vid = sys.argv[1:4]
    runs = int(sys.argv[4]) if len(sys.argv) > 4 else 1
    out = sys.argv[5] if len(sys.argv) > 5 else None
    force = sys.argv[6].lower() if len(sys.argv) > 6 else None
    season = episode = None
    if typ == "series":
        _, season, episode = vid.split(":"); season, episode = int(season), int(episode)
    key = api_key()
    base, name = find_addon(name_sub)
    base = base.rsplit("/manifest.json", 1)[0]
    for i in range(runs):
        rec = {"addon": name, "type": typ, "id": vid, "run": i + 1, "at": time.strftime("%H:%M:%S")}
        t0 = time.perf_counter()
        data, t_list = get_json("%s/stream/%s/%s.json" % (base, typ, urllib.parse.quote(vid)))
        streams = [s for s in (data.get("streams") or []) if s.get("infoHash")]
        rec["list_s"] = round(t_list, 3)
        rec["stream_count"] = len(streams)

        hashes = list(dict.fromkeys(s["infoHash"].lower() for s in streams))
        st, cc, t_cc = tb("POST", "/v1/api/torrents/checkcached?format=object", key,
                          json.dumps({"hashes": hashes}).encode(), "application/json")
        cached = {k.lower() for k in ((cc or {}).get("data") or {})}
        rec["checkcached_s"] = round(t_cc, 3)
        rec["checkcached_status"] = st
        rec["cached_count"] = len(cached)
        rec["list_ready_s"] = round(t_list + t_cc, 3)

        if force:
            cand = [s for s in streams if s["infoHash"].lower() == force]
            if not cand:
                cand = [{"infoHash": force, "behaviorHints": {}}]
        else:
            cand = [s for s in streams if s["infoHash"].lower() in cached]
        if not cand:
            rec["note"] = "no cached stream"
            print(json.dumps(rec)); continue
        s = cand[0]
        bh = s.get("behaviorHints") or {}
        rec["top"] = {"infohash": s["infoHash"].lower(), "filename": bh.get("filename"), "size": bh.get("videoSize"),
                      "label": re.sub(r"\s+", " ", (s.get("name") or "") + " " + (s.get("description") or ""))[:160]}

        click = time.perf_counter()
        body, ctype = multipart([("magnet", magnet(s)), ("add_only_if_cached", "true"), ("allow_zip", "false")])
        st, cr, t_cr = tb("POST", "/v1/api/torrents/createtorrent", key, body, ctype)
        rec["createtorrent_s"] = round(t_cr, 3)
        d = (cr or {}).get("data") or {}
        tid = d.get("torrent_id") or d.get("id")
        if not tid:
            rec["error"] = "createtorrent %s %s" % (st, (cr or {}).get("detail") or (cr or {}).get("error"))
            print(json.dumps(rec)); continue

        st, ml, t_ml = tb("GET", "/v1/api/torrents/mylist?id=%s&bypass_cache=true" % tid, key)
        rec["mylist_s"] = round(t_ml, 3)
        f = pick_file(((ml or {}).get("data") or {}).get("files") or [], s, season, episode)
        if not f:
            rec["error"] = "no file"; print(json.dumps(rec)); continue

        q = urllib.parse.urlencode({"token": key, "torrent_id": tid, "file_id": f["id"], "zip_link": "false",
                                    "redirect": "false", "append_name": "false"})
        st, dl, t_dl = tb("GET", "/v1/api/torrents/requestdl?" + q, key)
        rec["requestdl_s"] = round(t_dl, 3)
        url = (dl or {}).get("data")
        if not url:
            rec["error"] = "requestdl %s" % st; print(json.dumps(rec)); continue
        rec["resolve_s"] = round(time.perf_counter() - click, 3)

        fb = first_bytes(url)
        fb["hops"] = [{k: v for k, v in h.items()} for h in fb.get("hops", [])]
        rec["play"] = fb
        if "ttfb_s" in fb:
            rec["click_to_first_byte_s"] = round(rec["resolve_s"] + fb["ttfb_s"], 3)
            rec["click_to_4mb_s"] = round(rec["resolve_s"] + fb["buffer_4mb_s"], 3)
            rec["total_to_first_byte_s"] = round(rec["list_ready_s"] + rec["click_to_first_byte_s"], 3)
            rec["total_list_only_s"] = round(t_list + rec["click_to_first_byte_s"], 3)
        print(json.dumps(rec))
        if out:
            with open(out, "a", encoding="utf-8") as fh:
                fh.write(json.dumps(rec) + "\n")
        time.sleep(2)


if __name__ == "__main__":
    main()
