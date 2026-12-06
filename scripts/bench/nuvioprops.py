import json, os, re

D = os.path.join(os.environ["APPDATA"], "Nuvio")
BS = chr(92)


def _unescape(s):
    out, i = [], 0
    while i < len(s):
        c = s[i]
        if c == BS and i + 1 < len(s):
            n = s[i + 1]
            if n == "u" and i + 5 < len(s):
                out.append(chr(int(s[i + 2:i + 6], 16))); i += 6; continue
            out.append({"t": "\t", "n": "\n", "r": "\r", "f": "\f"}.get(n, n)); i += 2; continue
        out.append(c); i += 1
    return "".join(out)


def props(name):
    out = {}
    with open(os.path.join(D, name), encoding="latin-1") as f:
        lines = f.read().splitlines()
    cur = ""
    for line in lines:
        if not cur and line.lstrip().startswith(("#", "!")):
            continue
        trailing = len(line) - len(line.rstrip(BS))
        if trailing % 2 == 1:
            cur += line[:-1].lstrip() if cur else line[:-1]; continue
        line = (cur + line.lstrip()) if cur else line
        cur = ""
        i = 0
        while i < len(line):
            if line[i] == BS: i += 2; continue
            if line[i] in "=:": break
            i += 1
        out[_unescape(line[:i])] = _unescape(line[i + 1:])
    return out


def mask(u):
    return re.sub(r"(https?://[^/]+/).*", r"\1...", u)
