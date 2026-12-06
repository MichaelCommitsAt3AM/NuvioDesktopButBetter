"""Time libmpv start-up on an addon's top stream, with the Windows app's demuxer/network options.

Uses the repo's own composeApp/src/desktopMain/native/windows/runtime/libmpv-2.dll. No window: vo=null with
hwdec=auto-copy (decodes frames like the app, but doesn't present them).
Usage: python -I mpv_startup.py "<addon name substring>" <type> <id> <start seconds> [log file]
Prints seconds from loadfile to: file loaded, video reconfig (size known), playback restart (first frame ready).
"""
import ctypes as C, json, os, sys, time, urllib.parse

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from bench_addon import find_addon, get_json

ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), "..", ".."))
DLL = os.path.join(ROOT, "composeApp", "src", "desktopMain", "native", "windows", "runtime", "libmpv-2.dll")


class Event(C.Structure):
    _fields_ = [("event_id", C.c_int), ("error", C.c_int), ("reply_userdata", C.c_uint64), ("data", C.c_void_p)]


class LogMsg(C.Structure):
    _fields_ = [("prefix", C.c_char_p), ("level", C.c_char_p), ("text", C.c_char_p), ("log_level", C.c_int)]


class EndFile(C.Structure):
    _fields_ = [("reason", C.c_int), ("error", C.c_int)]


NAMES = {1: "shutdown", 6: "start-file", 7: "end-file", 8: "file-loaded", 17: "video-reconfig",
         18: "audio-reconfig", 21: "playback-restart"}


def main():
    name_sub, typ, vid, start = sys.argv[1], sys.argv[2], sys.argv[3], float(sys.argv[4])
    logf = open(sys.argv[5], "w", encoding="utf-8") if len(sys.argv) > 5 else None
    base = find_addon(name_sub)[0].rsplit("/manifest.json", 1)[0]
    t_list0 = time.perf_counter()
    data, t_list = get_json("%s/stream/%s/%s.json" % (base, typ, urllib.parse.quote(vid)))
    url = [s for s in data.get("streams") or [] if s.get("url")][0]["url"]
    resolve_s = 0.0
    if os.environ.get("RESOLVE_FIRST"):
        tr = time.perf_counter()
        import http.client
        for _ in range(10):
            pu = urllib.parse.urlsplit(url)
            c = http.client.HTTPSConnection(pu.hostname, timeout=60)
            c.request("HEAD", pu.path + ("?" + pu.query if pu.query else ""), headers={"User-Agent": "Mozilla/5.0"})
            r = c.getresponse(); c.close()
            if r.status in (301, 302, 303, 307, 308):
                url = urllib.parse.urljoin(url, r.getheader("Location")); continue
            break
        resolve_s = time.perf_counter() - tr

    os.add_dll_directory(os.path.dirname(DLL))
    mpv = C.CDLL(DLL)
    mpv.mpv_create.restype = C.c_void_p
    mpv.mpv_wait_event.restype = C.POINTER(Event)
    for f in ("mpv_set_option_string", "mpv_initialize", "mpv_command", "mpv_request_log_messages",
              "mpv_wait_event", "mpv_terminate_destroy"):
        getattr(mpv, f).argtypes = None
    mpv.mpv_set_option_string.argtypes = [C.c_void_p, C.c_char_p, C.c_char_p]
    mpv.mpv_initialize.argtypes = [C.c_void_p]
    mpv.mpv_command.argtypes = [C.c_void_p, C.POINTER(C.c_char_p)]
    mpv.mpv_request_log_messages.argtypes = [C.c_void_p, C.c_char_p]
    mpv.mpv_wait_event.argtypes = [C.c_void_p, C.c_double]
    mpv.mpv_terminate_destroy.argtypes = [C.c_void_p]

    h = mpv.mpv_create()
    opt = lambda k, v: mpv.mpv_set_option_string(h, k.encode(), v.encode())
    for k, v in [("config", "no"), ("vo", "null"), ("ao", "null"), ("hwdec", "auto-copy"), ("hwdec-codecs", "all"),
                 ("vd-lavc-threads", "4"), ("vd-lavc-software-fallback", "yes"), ("keep-open", "yes"),
                 ("demuxer-max-bytes", "150MiB"), ("demuxer-max-back-bytes", "50MiB"),
                 ("demuxer-seekable-cache", "yes"), ("alang", "en,eng,gb,en-gb"),
                 ("stream-lavf-o", "reconnect=1,reconnect_streamed=1,reconnect_on_network_error=1,"
                                   "reconnect_on_http_error=%23%408,429,500,502,503,504,reconnect_delay_max=15"
                                   + os.environ.get("EXTRA_LAVF", ""))]:
        opt(k, v)
    for kv in filter(None, os.environ.get("EXTRA_MPV", "").split(";")):
        k, _, v = kv.partition("=")
        opt(k, v)
    mpv.mpv_initialize(h)
    mpv.mpv_request_log_messages(h, b"v")
    args = [b"loadfile", url.encode()]
    if start > 0:
        args += [b"replace", b"-1", ("start=%.3f" % start).encode()]
    arr = (C.c_char_p * (len(args) + 1))(*args, None)
    t0 = time.perf_counter()
    mpv.mpv_command(h, arr)
    marks, http_opens = {}, []
    while time.perf_counter() - t0 < 60:
        ev = mpv.mpv_wait_event(h, 1.0).contents
        dt = time.perf_counter() - t0
        if ev.event_id == 2:
            m = C.cast(ev.data, C.POINTER(LogMsg)).contents
            text = (m.text or b"").decode("utf-8", "replace").rstrip()
            pre = (m.prefix or b"").decode()
            if logf:
                logf.write("%7.3f [%s] %s\n" % (dt, pre, text if "token" not in text else "<redacted>"))
            low = text.lower()
            if ("opening" in low and "http" in low) or "seek" in low and pre in ("ffmpeg", "lavf", "stream", "cache"):
                http_opens.append(round(dt, 2))
            continue
        if ev.event_id in NAMES and NAMES[ev.event_id] not in marks:
            marks[NAMES[ev.event_id]] = round(dt, 3)
            if ev.event_id == 7:
                ef = C.cast(ev.data, C.POINTER(EndFile)).contents
                marks["end_reason"] = (ef.reason, ef.error)
        if "playback-restart" in marks or "end-file" in marks:
            break
    mpv.mpv_terminate_destroy(h)
    print(json.dumps({"addon": find_addon(name_sub)[1], "id": vid, "start_s": start, "list_s": round(t_list, 3), "pre_resolve_s": round(resolve_s, 3),
                      "lavf_extra": os.environ.get("EXTRA_LAVF", ""), "mpv_extra": os.environ.get("EXTRA_MPV", ""),
                      "url_host": urllib.parse.urlsplit(url).hostname, "mpv": marks,
                      "seek_or_open_lines": len(http_opens)}))


if __name__ == "__main__":
    main()
