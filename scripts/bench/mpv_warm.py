"""Does warming the stream before mpv opens it speed up the first frame?

"Play" is pressed at t=0. As in the app, mpv's loadfile happens HEAD_START seconds later (the app spends
about 1.1 s setting up the player window). Variants:
  base: mpv gets the addon URL at t=HEAD_START.
  warm: at t=0 resolve the redirect, then fetch in parallel (bounded ranges, data discarded) the first 4 MB,
        the last 4 MB (index) and 8 MB around the estimated resume offset; mpv gets the final URL and
        multiple_requests=1 at t=HEAD_START (or as soon as the redirect is resolved, if later).
Usage: python -I mpv_warm.py "<addon>" <type> <id> <base|warm> <start percent>
"""
import ctypes as C, http.client, json, os, sys, threading, time, urllib.parse

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from bench_addon import find_addon, get_json, UA, CTX
from mpv_startup import DLL, Event, EndFile, NAMES

HEAD_START = 1.0
MB = 1 << 20


def resolve(url):
    while True:
        pu = urllib.parse.urlsplit(url)
        c = http.client.HTTPSConnection(pu.hostname, context=CTX, timeout=60)
        c.request("GET", pu.path + ("?" + pu.query if pu.query else ""), headers={"User-Agent": UA, "Range": "bytes=0-0"})
        r = c.getresponse(); r.read(); c.close()
        if r.status in (301, 302, 303, 307, 308):
            url = urllib.parse.urljoin(url, r.getheader("Location")); continue
        return url, int((r.getheader("Content-Range") or "/0").split("/")[-1])


def fetch(url, a, b, done):
    pu = urllib.parse.urlsplit(url)
    t0 = time.perf_counter()
    c = http.client.HTTPSConnection(pu.hostname, context=CTX, timeout=60)
    c.request("GET", pu.path + ("?" + pu.query if pu.query else ""), headers={"User-Agent": UA, "Range": "bytes=%d-%d" % (a, b)})
    r = c.getresponse()
    while r.read(256 * 1024):
        pass
    c.close()
    done.append(round(time.perf_counter() - t0, 2))


def main():
    name_sub, typ, vid, variant, pct = sys.argv[1], sys.argv[2], sys.argv[3], sys.argv[4], float(sys.argv[5])
    base = find_addon(name_sub)[0].rsplit("/manifest.json", 1)[0]
    data, _ = get_json("%s/stream/%s/%s.json" % (base, typ, urllib.parse.quote(vid)))
    top = [s for s in data.get("streams") or [] if s.get("url")][0]
    url = top["url"]
    lavf = "reconnect=1,reconnect_streamed=1,reconnect_on_network_error=1,reconnect_on_http_error=%23%408,429,500,502,503,504,reconnect_delay_max=15"

    t_play = time.perf_counter()
    warm = {}
    if variant in ("warm", "warmpar"):
        ready = threading.Event()

        def warmer():
            final, size = resolve(url)
            warm["resolve_s"] = round(time.perf_counter() - t_play, 2)
            warm["url"] = final
            ready.set()
            off = int(size * pct / 100)
            done = []
            ths = [threading.Thread(target=fetch, args=(final, a, b, done)) for a, b in
                   ((0, 4 * MB - 1), (size - 4 * MB, size - 1), (max(0, off - 2 * MB), off + 6 * MB - 1))]
            [t.start() for t in ths]; [t.join() for t in ths]
            warm["fetch_s"] = sorted(done)
            warm["warm_done_s"] = round(time.perf_counter() - t_play, 2)

        threading.Thread(target=warmer, daemon=True).start()
        time.sleep(HEAD_START)
        if variant == "warm":
            ready.wait(30)
            url = warm["url"]
        lavf += ",multiple_requests=1"
    else:
        time.sleep(HEAD_START)

    os.add_dll_directory(os.path.dirname(DLL))
    mpv = C.CDLL(DLL)
    mpv.mpv_create.restype = C.c_void_p
    mpv.mpv_wait_event.restype = C.POINTER(Event)
    mpv.mpv_set_option_string.argtypes = [C.c_void_p, C.c_char_p, C.c_char_p]
    mpv.mpv_initialize.argtypes = [C.c_void_p]
    mpv.mpv_command.argtypes = [C.c_void_p, C.POINTER(C.c_char_p)]
    mpv.mpv_wait_event.argtypes = [C.c_void_p, C.c_double]
    mpv.mpv_terminate_destroy.argtypes = [C.c_void_p]
    h = mpv.mpv_create()
    for k, v in [("config", "no"), ("vo", "null"), ("ao", "null"), ("hwdec", "auto-copy"), ("hwdec-codecs", "all"),
                 ("vd-lavc-threads", "4"), ("vd-lavc-software-fallback", "yes"), ("keep-open", "yes"),
                 ("demuxer-max-bytes", "150MiB"), ("demuxer-max-back-bytes", "50MiB"),
                 ("demuxer-seekable-cache", "yes"), ("alang", "en,eng,gb,en-gb"), ("stream-lavf-o", lavf)]:
        mpv.mpv_set_option_string(h, k.encode(), v.encode())
    mpv.mpv_initialize(h)
    args = [b"loadfile", url.encode()]
    if pct > 0:
        args += [b"replace", b"-1", ("start=%g%%" % pct).encode()]
    t_load = time.perf_counter()
    mpv.mpv_command(h, (C.c_char_p * (len(args) + 1))(*args, None))
    marks = {}
    while time.perf_counter() - t_load < 60:
        ev = mpv.mpv_wait_event(h, 1.0).contents
        if ev.event_id in NAMES and NAMES[ev.event_id] not in marks:
            marks[NAMES[ev.event_id]] = round(time.perf_counter() - t_play, 3)
        if "playback-restart" in marks or "end-file" in marks:
            break
    mpv.mpv_terminate_destroy(h)
    warm.pop("url", None)
    print(json.dumps({"id": vid, "variant": variant, "start_pct": pct, "loadfile_at_s": round(t_load - t_play, 3),
                      "file_loaded_s": marks.get("file-loaded"), "first_frame_s": marks.get("playback-restart"),
                      "ended": "end-file" in marks, "warm": warm,
                      "file": (top.get("behaviorHints") or {}).get("filename")}))


if __name__ == "__main__":
    main()
