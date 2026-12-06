"""Head-to-head with instant playback preparation simulated on the local-resolve side.

Local (as DirectDebridStreamPreparer): list -> checkcached -> resolve the top N cached streams one by one
in the background. The user "clicks" the top stream `think` seconds after the list appears; if its link is
ready the click only pays the CDN hop, otherwise it waits for the preparation to finish.
Hosted: list -> wait `think` seconds -> click -> addon resolve + CDN.
Times are measured from the start of the stream request.
Usage: python -I bench_prepared.py <type> <id> <think seconds> <N> <out.jsonl>
"""
import json, os, sys, threading, time, urllib.parse

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from bench_addon import find_addon, get_json, first_bytes
from bench_local import api_key, tb, multipart, magnet, pick_file

HOSTED = "AIOStreams Stable"
LOCAL = "3HPM"


def resolve(key, s, season, episode):
    body, ctype = multipart([("magnet", magnet(s)), ("add_only_if_cached", "true"), ("allow_zip", "false")])
    st, cr, _ = tb("POST", "/v1/api/torrents/createtorrent", key, body, ctype)
    d = (cr or {}).get("data") or {}
    tid = d.get("torrent_id") or d.get("id")
    if not tid:
        return None
    st, ml, _ = tb("GET", "/v1/api/torrents/mylist?id=%s&bypass_cache=true" % tid, key)
    f = pick_file(((ml or {}).get("data") or {}).get("files") or [], s, season, episode)
    if not f:
        return None
    q = urllib.parse.urlencode({"token": key, "torrent_id": tid, "file_id": f["id"], "zip_link": "false",
                                "redirect": "false", "append_name": "false"})
    st, dl, _ = tb("GET", "/v1/api/torrents/requestdl?" + q, key)
    return (dl or {}).get("data")


def base_of(name):
    return find_addon(name)[0].rsplit("/manifest.json", 1)[0]


def run_hosted(typ, vid, think):
    t0 = time.perf_counter()
    data, t_list = get_json("%s/stream/%s/%s.json" % (base_of(HOSTED), typ, urllib.parse.quote(vid)))
    top = [s for s in data.get("streams") or [] if s.get("url")][0]
    time.sleep(think)
    click = time.perf_counter() - t0
    fb = first_bytes(top["url"])
    return {"side": "hosted", "list_s": round(t_list, 3), "click_at_s": round(click, 3),
            "click_to_first_byte_s": fb.get("ttfb_s"), "first_byte_at_s": round(click + fb["ttfb_s"], 3)}


def run_local(typ, vid, think, n, key):
    season = episode = None
    if typ == "series":
        _, season, episode = vid.split(":"); season, episode = int(season), int(episode)
    t0 = time.perf_counter()
    data, t_list = get_json("%s/stream/%s/%s.json" % (base_of(LOCAL), typ, urllib.parse.quote(vid)))
    streams = [s for s in data.get("streams") or [] if s.get("infoHash")]
    ready = []          # (seconds since t0, url) per prepared stream, in order
    done = threading.Event()

    def prepare():
        hashes = list(dict.fromkeys(s["infoHash"].lower() for s in streams))
        _, cc, _ = tb("POST", "/v1/api/torrents/checkcached?format=object", key,
                      json.dumps({"hashes": hashes}).encode(), "application/json")
        cached = {k.lower() for k in ((cc or {}).get("data") or {})}
        ready.append(("checkcached", time.perf_counter() - t0))
        seen = set()
        for s in streams:
            h = s["infoHash"].lower()
            if h not in cached or h in seen:
                continue
            seen.add(h)
            url = resolve(key, s, season, episode)
            ready.append((url, time.perf_counter() - t0))
            if len(seen) >= n:
                break
        done.set()

    th = threading.Thread(target=prepare); th.start()
    time.sleep(think)
    click = time.perf_counter() - t0
    # Click the top cached stream: wait until its prepared link exists.
    while len(ready) < 2 and not done.is_set():
        time.sleep(0.01)
    if len(ready) < 2 or not ready[1][0]:
        th.join()
        return {"side": "local", "error": "no prepared link"}
    url, t_ready = ready[1]
    start = time.perf_counter() - t0
    fb = first_bytes(url)
    th.join()
    return {"side": "local", "list_s": round(t_list, 3), "checkcached_at_s": round(ready[0][1], 3),
            "prepared_at_s": [round(t, 3) for _, t in ready[1:]], "click_at_s": round(click, 3),
            "waited_for_prepare_s": round(max(0.0, start - click), 3),
            "cdn_ttfb_s": fb.get("ttfb_s"), "click_to_first_byte_s": round(start - click + fb["ttfb_s"], 3),
            "first_byte_at_s": round(start + fb["ttfb_s"], 3)}


def main():
    typ, vid, think, n, out = sys.argv[1], sys.argv[2], float(sys.argv[3]), int(sys.argv[4]), sys.argv[5]
    key = api_key()
    for rec in (run_hosted(typ, vid, think), run_local(typ, vid, think, n, key)):
        rec.update({"id": vid, "think_s": think, "n": n, "at": time.strftime("%H:%M:%S")})
        with open(out, "a", encoding="utf-8") as f:
            f.write(json.dumps(rec) + "\n")
        print(json.dumps(rec))
        time.sleep(2)


if __name__ == "__main__":
    main()
