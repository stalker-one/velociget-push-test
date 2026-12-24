#!/usr/bin/env python3
"""Generates the legal pages: website/*.html and android LegalText.java from one source."""
import html, os, json
ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
DATE = "29 November 2026"
APP = "IDM By Encodal"
ISSUES = "https://github.com/stalker-one/velociget/issues"
SITE = "https://idm-by-encodal.vercel.app"

PAGES = {
"privacy": ("Privacy Policy", [
 ("Overview", ["%s (\"the app\", \"we\") is a download manager for Windows and Android, with a browser extension. We built it so that your files and your browsing stay on your device. This policy explains what the app does with information. It applies to the Windows app, the Android app, the browser extension and this website." % APP]),
 ("Information we do not collect", ["We do not ask you to create an account. We do not collect your name, email address, phone number, contacts, location or advertising ID. We do not sell or rent personal information. The app contains no advertising and no third-party analytics or tracking SDKs."]),
 ("What stays on your device", ["Your download list, settings, download history, saved folders, the pages you open in the in-app browser and the files you download are stored locally on your device. Clearing the app data or uninstalling the app removes them. The browser extension stores its settings in your browser's own extension storage."]),
 ("Network connections the app makes", ["The app connects to the addresses you ask it to download from, and to the sites you open in its browser or YouTube view. Those sites receive the usual technical information any browser or downloader sends (for example your IP address and user agent) and are governed by their own privacy policies.",
   "The app checks for updates by requesting a small file from our public release page on GitHub (github.com/stalker-one/velociget). GitHub may log that request under its own privacy policy.",
   "To read video links from supported sites, the Android app uses the open-source yt-dlp engine on your device. The engine contacts the video site directly from your device."]),
 ("Permissions (Android)", ["Internet and network state: to download and to check for updates.", "Storage / media access: to save downloads and to show, play and manage the files on your device in the Files screen. Android lets you grant or withdraw this at any time in system settings.", "Notifications and foreground service: to show download progress and playback controls while the app works in the background.", "Picture-in-picture and audio focus: to keep playing in a small window or with the screen off when you ask for it."]),
 ("Children", ["The app is not directed at children under 13 and does not knowingly collect information from them."]),
 ("Security", ["Downloads are made over the connection the source provides; use HTTPS sources where possible. We do not operate servers that store your files or history."]),
 ("Your choices", ["You can delete any download, clear history, revoke permissions or uninstall the app at any time. Because we do not hold your data, there is nothing for us to export or erase on our side."]),
 ("Changes", ["If the app starts handling information differently we will update this page and the in-app copy and change the date at the top."]),
 ("Contact", ["Questions about this policy: open an issue at %s." % ISSUES]),
]),
"terms": ("Terms and Conditions", [
 ("Acceptance", ["By installing or using %s you agree to these terms. If you do not agree, do not use the app." % APP]),
 ("What the app is", ["%s is a tool that downloads files you point it at, plays and organises files on your device, and offers a browser and a YouTube view. It is provided free of charge." % APP]),
 ("Your responsibilities", ["You may download and keep only content you have the right to: your own files, public-domain or openly licensed material, and content the owner or the site's terms allow you to save. You are responsible for following the laws of your country and the terms of every site you use with the app. Do not use the app to infringe copyright, to bypass paywalls or access controls you are not entitled to bypass, to attack any service, or to harm others."]),
 ("Protected content", ["The app does not remove or circumvent DRM and is not designed to. Streams that the site protects with DRM cannot be saved."]),
 ("Third-party services", ["The app can open third-party websites such as YouTube. Those services are not ours; their own terms apply to your use of them. Using the app with a site does not mean we are affiliated with, or endorsed by, that site."]),
 ("Intellectual property", ["The app's name, logo and design belong to Encodal. The app includes open-source components (for example AndroidX Media3, FFmpeg, yt-dlp and Chaquopy) that are licensed under their own licences, which continue to apply to those components."]),
 ("Updates", ["The app may offer updates and may change or remove features. Using an old version after an update is released is at your own risk."]),
 ("No warranty and limit of liability", ["The app is provided \"as is\" and \"as available\", without warranties of any kind. To the fullest extent the law allows, Encodal is not liable for any loss of data, files, device problems or other damages arising from the use of, or inability to use, the app. Nothing in these terms limits rights you have under law that cannot be excluded."]),
 ("Ending use", ["You may stop using the app at any time by uninstalling it. We may stop providing the app or updates at any time."]),
 ("Changes to these terms", ["We may update these terms. Continued use after a change means you accept the new version. The date at the top shows the latest revision."]),
 ("Contact", ["Questions about these terms: open an issue at %s." % ISSUES]),
]),
"disclaimer": ("Disclaimer", [
 ("General", ["The information and software provided by %s are for general use. We make no promise that the app will work with every website, file format or device, or that it will be uninterrupted or error free." % APP]),
 ("Copyright and downloaded content", ["%s does not host, store or distribute third-party content. It only downloads what you ask it to from the address you give. You alone are responsible for making sure you have the right to download, keep, play or share that content. We do not encourage or condone copyright infringement." % APP]),
 ("Third-party sites and trademarks", ["YouTube and other names, logos and trademarks that appear in the app or on this site belong to their owners. %s is an independent product and is not affiliated with, sponsored or endorsed by YouTube, Google, Internet Download Manager (Tonec Inc.) or any other company mentioned." % APP]),
 ("Site changes", ["Websites change how they deliver media without notice, so a feature that works today may stop working until the app is updated."]),
 ("Software and data", ["Use the app at your own risk. Keep backups of files that matter to you. We are not responsible for files that are lost, deleted or corrupted."]),
 ("No professional advice", ["Nothing in the app or on this site is legal or professional advice."]),
 ("Contact", ["%s" % ISSUES]),
]),
"cookies": ("Cookie Policy", [
 ("This website", ["This website does not use advertising or analytics cookies. It may be served through Vercel, which can keep standard server logs for security and operation. Your browser may keep ordinary technical items such as a cached copy of the page."]),
 ("The in-app browser and YouTube view", ["The Android app's browser and YouTube view are web views. Sites you open there set their own cookies, stored in the app's web storage on your device, just as in any browser. We do not read or send those cookies anywhere. You can clear them by clearing the app's data in Android settings."]),
 ("The browser extension", ["The extension uses your browser's extension storage for its own settings. It does not set tracking cookies."]),
 ("Contact", [ISSUES]),
]),
"dmca": ("Copyright and DMCA", [
 ("Our position", ["We respect intellectual property. %s does not host or distribute content; it fetches files from the addresses its users enter. We do not permit use of the app to infringe copyright." % APP]),
 ("If you believe your work is being infringed", ["Content is hosted by the site that serves it, not by us. Please send your notice to that site or host. If you believe this website or the app's own files include material that infringes your copyright, send a notice at %s that contains: the work you say is infringed; where the material on our site or in our release files is located; your name and contact details; a statement that you have a good-faith belief the use is not authorised by the owner, its agent or the law; and a statement, under penalty of perjury, that the information is accurate and that you are the owner or authorised to act for the owner." % ISSUES]),
 ("Counter notices", ["If material was removed by mistake you may reply with a counter notice at the same address and we will review it."]),
]),
"about": ("About", [
 ("About %s" % APP, ["%s is a fast download manager built by Encodal. It splits downloads into several connections, resumes broken transfers, lists the video and audio qualities of supported pages, and comes with a browser extension for Windows and a full app for Android." % APP,
  "On Android it also includes a built-in player that plays almost every format, picture-in-picture and background audio, a YouTube view without ads, a file manager with thumbnails, and a page scanner that lists every image, video and file on a web page."]),
 ("Built with", ["Electron (Windows), Manifest V3 (browser extension), Android Java, AndroidX Media3 with FFmpeg decoders, yt-dlp and Chaquopy. Open-source components stay under their own licences."]),
 ("Get in touch", ["Bug reports, ideas and questions: %s" % ISSUES]),
]),
"licenses": ("Open-source licences", [
 ("Components", ["%s is built on open-source software. Their licences require that these notices stay with the app." % APP,
   "AndroidX Media3 (ExoPlayer) — Copyright The Android Open Source Project — Apache License 2.0 — https://github.com/androidx/media",
   "nextlib (Media3 FFmpeg extension) — Copyright Anil Beesetti — Apache License 2.0 — https://github.com/anilbeesetti/nextlib",
   "FFmpeg — Copyright the FFmpeg developers — GNU Lesser General Public License v2.1 or later, used as a separate shared library — https://ffmpeg.org",
   "yt-dlp — public domain (The Unlicense) — https://github.com/yt-dlp/yt-dlp",
   "Chaquopy — Copyright Chaquo Ltd — MIT licence — https://chaquo.com/chaquopy"]),
 ("Apache License 2.0", ["Licensed under the Apache License, Version 2.0 (the \"License\"); you may not use these components except in compliance with the License. You may obtain a copy of the License at http://www.apache.org/licenses/LICENSE-2.0. Unless required by applicable law or agreed to in writing, software distributed under the License is distributed on an \"AS IS\" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied. See the License for the specific language governing permissions and limitations under the License."]),
 ("LGPL and FFmpeg", ["FFmpeg is licensed under the LGPL v2.1 or later. It is included as a separate library; its source code is available from https://ffmpeg.org and from the nextlib project above. You may replace that library with your own build under the terms of the LGPL."]),
]),
"contact": ("Contact", [
 ("Support and feedback", ["The fastest way to reach us is to open an issue on our public tracker: %s. Please include your app version (More, then Check for updates), your device model and Android version, and what you did before the problem happened. A screen recording helps a lot." % ISSUES]),
 ("Privacy and legal requests", ["Use the same address and mention \"privacy\" or \"legal\" in the title. Please do not post personal documents in public issues; say you have a private matter and we will arrange another way."]),
]),
}
ORDER = ["privacy", "terms", "disclaimer", "cookies", "dmca", "licenses", "about", "contact"]

CSS = """:root{--bg:#f4f7fb;--surface:#fff;--ink:#0d1b2a;--muted:#55677d;--line:#dbe3ee;--accent:#2563eb;--navy:#0b1f4d}
@media(prefers-color-scheme:dark){:root{--bg:#0a121c;--surface:#111d2c;--ink:#e8eff6;--muted:#9bb0c4;--line:#22344a;--accent:#5b9dff;--navy:#06122e}}
*{box-sizing:border-box}body{margin:0;background:var(--bg);color:var(--ink);font:16px/1.7 Inter,system-ui,sans-serif}
a{color:var(--accent)}header{background:linear-gradient(135deg,#020617,#0a2a6c 60%,#1565ff);color:#fff;padding:18px 20px}
header .in{max-width:820px;margin:0 auto;display:flex;align-items:center;gap:12px}header img{width:38px;height:38px;border-radius:10px}
header a{color:#fff;text-decoration:none;font-weight:700;font-size:1.1rem}header nav{margin-left:auto;font-size:.9rem}
main{max-width:820px;margin:0 auto;padding:36px 20px 60px}h1{font-size:2rem;margin:0 0 4px}.date{color:var(--muted);margin:0 0 28px;font-size:.9rem}
h2{font-size:1.2rem;margin:30px 0 8px}p,li{color:var(--ink)}p{margin:0 0 12px}
.links{display:flex;flex-wrap:wrap;gap:8px 18px;border-top:1px solid var(--line);margin-top:40px;padding-top:18px;font-size:.92rem}
footer{color:var(--muted);text-align:center;font-size:.85rem;padding:0 20px 36px}"""

def page_html(key):
    title, secs = PAGES[key]
    out = ['<!doctype html><html lang="en"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">',
           '<title>%s — %s</title><meta name="description" content="%s for %s.">' % (html.escape(title), APP, html.escape(title), APP),
           '<link rel="icon" type="image/png" href="img/logo.png"><style>%s</style></head><body>' % CSS,
           '<header><div class="in"><img src="img/logo.png" alt=""><a href="/">%s</a><nav><a href="/">Home</a></nav></div></header><main>' % APP,
           '<h1>%s</h1><p class="date">Last updated: %s</p>' % (html.escape(title), DATE)]
    for h, ps in secs:
        out.append('<h2>%s</h2>' % html.escape(h))
        for p in ps:
            e = html.escape(p)
            e = e.replace(html.escape(ISSUES), '<a href="%s">%s</a>' % (ISSUES, html.escape(ISSUES)))
            out.append('<p>%s</p>' % e)
    out.append('<div class="links">' + ''.join('<a href="/%s">%s</a>' % (k, PAGES[k][0]) for k in ORDER) + '</div></main>')
    out.append('<footer>© Encodal · %s</footer></body></html>' % APP)
    return ''.join(out)

for k in ORDER:
    open(os.path.join(ROOT, 'website', k + '.html'), 'w').write(page_html(k))

# footer links on the home page
idx = os.path.join(ROOT, 'website', 'index.html')
h = open(idx).read()
marker = '<div>© Encodal</div>'
links = '<div>© Encodal · ' + ' · '.join('<a href="/%s" style="color:#b8c6dc">%s</a>' % (k, PAGES[k][0]) for k in ORDER) + '</div>'
if marker in h:
    h = h.replace(marker, links, 1)
    open(idx, 'w').write(h)

# Android text
def j(s): return json.dumps(s, ensure_ascii=False)
java = ['package io.encodal.idm;', '', '/** Generated by scripts/make-legal.py - do not edit by hand. */', 'final class LegalText {', '    private LegalText() { }', '    static final String DATE = %s;' % j(DATE),
        '    static final String[] KEYS = {%s};' % ', '.join(j(k) for k in ORDER),
        '    static final String[] TITLES = {%s};' % ', '.join(j(PAGES[k][0]) for k in ORDER)]
java.append('    static final String[][][] BODY = {')
for k in ORDER:
    java.append('        {' + ', '.join('{%s, %s}' % (j(h), j('\n\n'.join(ps))) for h, ps in PAGES[k][1]) + '},')
java.append('    };\n}')
open(os.path.join(ROOT, 'android/app/src/main/java/io/encodal/idm/LegalText.java'), 'w').write('\n'.join(java) + '\n')
print('ok')
