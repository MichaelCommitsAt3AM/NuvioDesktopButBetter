"""Compare TorBox API call time on fresh connections vs one reused (keep-alive) connection."""
import http.client, os, statistics as st, sys, time

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from bench_local import api_key, CTX, UA

key = api_key()
H = {"User-Agent": UA, "Authorization": "Bearer " + key}
PATH = "/v1/api/user/me"


def call(conn):
    t = time.perf_counter()
    conn.request("GET", PATH, headers=H)
    conn.getresponse().read()
    return time.perf_counter() - t


fresh = []
for _ in range(6):
    t = time.perf_counter()
    c = http.client.HTTPSConnection("api.torbox.app", timeout=60, context=CTX)
    call(c); c.close()
    fresh.append(time.perf_counter() - t)
c = http.client.HTTPSConnection("api.torbox.app", timeout=60, context=CTX)
call(c)
reused = [call(c) for _ in range(6)]
c.close()
print("fresh  median %.3f  %s" % (st.median(fresh), [round(x, 3) for x in fresh]))
print("reused median %.3f  %s" % (st.median(reused), [round(x, 3) for x in reused]))
