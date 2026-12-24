import json
import os
import sys


def _load(upd):
    # an updated yt-dlp downloaded by the app wins over the one bundled in the APK, but only when it really loads
    if upd and os.path.exists(upd) and upd not in sys.path:
        sys.path.insert(0, upd)
        try:
            import yt_dlp  # noqa: F401
            from yt_dlp.version import __version__  # noqa: F401
        except BaseException:
            # a broken update file (for example "bad local file header"): forget it and use the bundled yt-dlp
            try:
                sys.path.remove(upd)
            except ValueError:
                pass
            for k in [k for k in sys.modules if k == "yt_dlp" or k.startswith("yt_dlp.")]:
                del sys.modules[k]
            try:
                sys.path_importer_cache.pop(upd, None)
                os.remove(upd)
            except OSError:
                pass


def warm(upd=None):
    _load(upd)
    import yt_dlp
    from yt_dlp.version import __version__
    return __version__


def _s(v):
    return v if isinstance(v, str) else ""


def probe(url, cookiefile=None, upd=None):
    _load(upd)
    import yt_dlp

    opts = {
        "quiet": True,
        "no_warnings": True,
        "skip_download": True,
        "noplaylist": True,
        "socket_timeout": 25,
        "source_address": "0.0.0.0",  # IPv4 only: some mobile networks stall on IPv6
        "extractor_args": {"youtube": {"skip": ["hls", "dash", "translated_subs"]}},
        "extractor_retries": 1,
        "ignoreconfig": True,
        "cachedir": False,
        "check_formats": False,
    }
    if cookiefile and os.path.exists(cookiefile):
        opts["cookiefile"] = cookiefile

    # YouTube sometimes answers one app-client with "Sign in to confirm you're not a bot": ask as other clients in turn
    info = None
    last = None
    yt = "youtube.com" in url or "youtu.be" in url
    sets = [None, ["android_vr"], ["tv_simply"], ["web_embedded"], ["ios"], ["mweb"], ["tv"]] if yt else [None]
    for cl in sets:
        o = dict(opts)
        if cl:
            o["extractor_args"] = {"youtube": {"skip": ["hls", "translated_subs"], "player_client": cl}}
        try:
            with yt_dlp.YoutubeDL(o) as ydl0:
                info = ydl0.extract_info(url, download=False)
                if info:
                    ydl = ydl0
                    raw_info = info
                    break
        except Exception as e:  # noqa: BLE001
            last = e
            if "confirm you" not in str(e) and "Sign in" not in str(e) and "not available" not in str(e):
                raise
    if info is None:
        raise last if last else Exception("No video could be found")

    with yt_dlp.YoutubeDL(opts) as ydl:
        if info.get("entries"):
            entries = [e for e in info["entries"] if e]
            if entries:
                info = entries[0]
        raw = info.get("formats") or ([info] if info.get("url") else [])
        fmts = []
        for f in raw:
            u = f.get("url")
            proto = _s(f.get("protocol")) or "https"
            hls = proto in ("m3u8", "m3u8_native")
            if not u or (proto not in ("http", "https") and not hls):
                continue
            if hls and _s(f.get("vcodec")) == "none":
                continue
            headers = {}
            try:
                try:
                    headers = dict(ydl._calc_headers(dict(f), load_cookies=True))
                except TypeError:
                    headers = dict(ydl._calc_headers(dict(f)))
            except Exception:
                headers = dict(f.get("http_headers") or info.get("http_headers") or {})
            if not any(k.lower() == "cookie" for k in headers):
                try:
                    ck = ydl.cookiejar.get_cookie_header(u)
                    if ck:
                        headers["Cookie"] = ck
                except Exception:
                    pass
            if not any(k.lower() == "user-agent" for k in headers):
                headers["User-Agent"] = (info.get("http_headers") or {}).get("User-Agent") or "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0.0.0 Safari/537.36"
            fmts.append({
                "id": _s(f.get("format_id")),
                "url": u,
                "ext": _s(f.get("ext")),
                "w": f.get("width") or 0,
                "h": f.get("height") or 0,
                "fps": f.get("fps") or 0,
                "vc": _s(f.get("vcodec")),
                "ac": _s(f.get("acodec")),
                "fs": f.get("filesize") or f.get("filesize_approx") or 0,
                "abr": f.get("abr") or 0,
                "tbr": f.get("tbr") or 0,
                "note": _s(f.get("format_note")),
                "lang": _s(f.get("language")),
                "lp": f.get("language_preference") if isinstance(f.get("language_preference"), (int, float)) else 0,
                "hd": headers,
                "hls": hls,
            })
        return json.dumps({
            "title": _s(info.get("title")),
            "desc": _s(info.get("description")),
            "uploader": _s(info.get("uploader")) or _s(info.get("channel")),
            "site": _s(info.get("extractor_key")),
            "thumb": _s(info.get("thumbnail")),
            "dur": info.get("duration") or 0,
            "page": _s(info.get("webpage_url")),
            "fmts": fmts,
        })


def playlist(url, cookiefile=None, upd=None):
    _load(upd)
    import yt_dlp

    yt = "youtube.com" in url or "youtu.be" in url
    opts = {
        "quiet": True,
        "no_warnings": True,
        "skip_download": True,
        "extract_flat": "in_playlist",
        "socket_timeout": 25,
        "source_address": "0.0.0.0",
        "extractor_retries": 2,
        "ignoreconfig": True,
        "cachedir": False,
        "ignoreerrors": True,  # keep working when a playlist contains one unavailable/private entry
    }
    if cookiefile and os.path.exists(cookiefile):
        opts["cookiefile"] = cookiefile

    # YouTube may deny the default playlist client on some networks. Try the same
    # alternate clients as single-video extraction, stopping as soon as entries appear.
    clients = [None, ["android_vr"], ["tv_simply"], ["web_embedded"], ["ios"], ["mweb"], ["tv"]] if yt else [None]
    info = None
    last = None
    for client in clients:
        attempt = dict(opts)
        if client:
            attempt["extractor_args"] = {"youtube": {"player_client": client}}
        try:
            with yt_dlp.YoutubeDL(attempt) as ydl:
                candidate = ydl.extract_info(url, download=False)
            if candidate and candidate.get("entries"):
                info = candidate
                break
            if candidate:
                info = candidate
        except Exception as e:  # noqa: BLE001
            last = e
            msg = str(e).lower()
            if not yt or not any(s in msg for s in ("confirm you're", "confirm you", "sign in", "not available", "bot")):
                raise
    if info is None:
        raise last if last else Exception("No playlist could be found")

    out = []
    for e in (info.get("entries") or []):
        if not e:
            continue
        vid = _s(e.get("id"))
        u = _s(e.get("url"))
        if not u.startswith("http"):
            u = "https://www.youtube.com/watch?v=" + vid
        th = ("https://i.ytimg.com/vi/%s/hqdefault.jpg" % vid) if len(vid) == 11 else ""
        out.append({"id": vid, "title": _s(e.get("title")), "url": u, "dur": e.get("duration") or 0, "thumb": th})
    return json.dumps({
        "title": _s(info.get("title")),
        "uploader": _s(info.get("uploader")) or _s(info.get("channel")),
        "thumb": out[0]["thumb"] if out else "",
        "entries": out,
    })
