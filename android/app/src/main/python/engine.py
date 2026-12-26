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


def probe(url, cookiefile=None, upd=None, skip_clients=None, include_hls=False):
    _load(upd)
    import yt_dlp

    skip_set = set(c.strip().lower() for c in (skip_clients.split(",") if isinstance(skip_clients, str) else (skip_clients or [])) if c and c.strip())
    opts = {
        "quiet": True,
        "no_warnings": True,
        "skip_download": True,
        "noplaylist": True,
        "socket_timeout": 12,
        "source_address": "0.0.0.0",  # IPv4 only: some mobile networks stall on IPv6
        "extractor_args": {"youtube": {"skip": ["translated_subs"] if include_hls else ["hls", "dash", "translated_subs"]}},
        "extractor_retries": 1,
        "ignoreconfig": True,
        "cachedir": False,
        "check_formats": False,
    }
    if cookiefile and os.path.exists(cookiefile):
        opts["cookiefile"] = cookiefile

    info = None
    ydl = None
    win_client = ""
    last = None
    yt = "youtube.com" in url or "youtu.be" in url
    all_sets = [["android_vr"], ["tv_simply"], ["web_embedded"], ["mweb"], ["tv"], ["ios"], None] if yt else [None]
    sets = [s for s in all_sets if not s or s[0].lower() not in skip_set]
    if not sets:
        sets = all_sets
    for cl in sets:
        o = dict(opts)
        if cl:
            ea_skip = ["translated_subs"] if include_hls else ["hls", "translated_subs"]
            o["extractor_args"] = {"youtube": {"skip": ea_skip, "player_client": cl}}
        ydl0 = yt_dlp.YoutubeDL(o)
        try:
            cand = ydl0.extract_info(url, download=False)
            if cand:
                target = cand
                if target.get("entries"):
                    entries = [e for e in target["entries"] if e]
                    if entries:
                        target = entries[0]
                raw_cand = target.get("formats") or ([target] if target.get("url") else [])
                has_stream = any(
                    f.get("url") and (_s(f.get("protocol")) or "https") in ("http", "https", "m3u8", "m3u8_native")
                    for f in raw_cand
                )
                if has_stream or not yt:
                    info = target
                    ydl = ydl0
                    win_client = cl[0] if cl else "default"
                    break
            ydl0.close()
        except Exception as e:  # noqa: BLE001
            try:
                ydl0.close()
            except Exception:
                pass
            last = e
            msg = str(e)
            if yt and ("confirm you" in msg or "Sign in" in msg or "not available" in msg or "PO Token" in msg or "format" in msg.lower()):
                continue
            raise
    if info is None or ydl is None:
        raise last if last else Exception("No video could be found")

    try:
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
            "client": win_client,
            "fmts": fmts,
        })
    finally:
        try:
            ydl.close()
        except Exception:
            pass


def download_stream(url, out_path, fmt_id=None, is_audio=False, cookiefile=None, upd=None, skip_clients=None, progress_cb=None):
    """Fallback downloader using yt-dlp's own chunked/retry engine across player clients (matching Windows behavior)."""
    _load(upd)
    import yt_dlp

    skip_set = set(c.strip().lower() for c in (skip_clients.split(",") if isinstance(skip_clients, str) else (skip_clients or [])) if c and c.strip())
    yt = "youtube.com" in url or "youtu.be" in url
    all_sets = [["android_vr"], ["tv_simply"], ["web_embedded"], ["mweb"], ["tv"], ["ios"], None] if yt else [None]
    sets = [s for s in all_sets if not s or s[0].lower() not in skip_set]
    if not sets:
        sets = all_sets

    def hook(d):
        if progress_cb is None:
            return
        st = d.get("status")
        if st == "downloading":
            dl = int(d.get("downloaded_bytes") or 0)
            tot = int(d.get("total_bytes") or d.get("total_bytes_estimate") or 0)
            keep = progress_cb.onProgress(dl, tot) if hasattr(progress_cb, "onProgress") else progress_cb(dl, tot)
            if keep is False:
                raise RuntimeError("__IDM_STOP__")

    if is_audio:
        selector = (f"{fmt_id}/" if fmt_id else "") + "bestaudio[ext=m4a]/bestaudio[ext=webm]/bestaudio/best"
    else:
        selector = (f"{fmt_id}/" if fmt_id else "") + "bestvideo[ext=mp4]/bestvideo/best[ext=mp4]/best"

    last = None
    for cl in sets:
        o = {
            "quiet": True,
            "no_warnings": True,
            "noplaylist": True,
            "socket_timeout": 25,
            "source_address": "0.0.0.0",
            "ignoreconfig": True,
            "cachedir": False,
            "format": selector,
            "outtmpl": out_path,
            "overwrites": True,
            "continuedl": True,
            "retries": 8,
            "fragment_retries": 8,
            "http_chunk_size": 2097152,  # 2 MiB chunks halve round-trips while staying under GVS 403 thresholds
            "progress_hooks": [hook],
            "extractor_retries": 1,
        }
        if cookiefile and os.path.exists(cookiefile):
            o["cookiefile"] = cookiefile
        if cl:
            o["extractor_args"] = {"youtube": {"player_client": cl}}
        ydl = yt_dlp.YoutubeDL(o)
        try:
            ydl.download([url])
            if os.path.exists(out_path) and os.path.getsize(out_path) > 0:
                return out_path
        except Exception as e:  # noqa: BLE001
            if "__IDM_STOP__" in str(e):
                raise
            last = e
            try:
                part = out_path + ".part"
                if os.path.exists(part):
                    os.remove(part)
            except Exception:
                pass
        finally:
            try:
                ydl.close()
            except Exception:
                pass
    raise last if last else Exception("yt-dlp could not download the stream")


def playlist(url, cookiefile=None, upd=None):
    _load(upd)
    import yt_dlp

    opts = {
        "quiet": True,
        "no_warnings": True,
        "skip_download": True,
        "extract_flat": "in_playlist",
        "socket_timeout": 25,
        "source_address": "0.0.0.0",
        "extractor_retries": 1,
        "ignoreconfig": True,
        "cachedir": False,
    }
    with yt_dlp.YoutubeDL(opts) as ydl:
        info = ydl.extract_info(url, download=False)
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
