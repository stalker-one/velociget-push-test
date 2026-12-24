## 0.53.0 (Android)
- Long YouTube downloads stuck on "Waiting for YouTube…": the wait fetched a fresh link every few tries, and a fresh link restarts YouTube's clock (it serves roughly the first half minute of a stream at once, then more as time passes). Now it only waits, and gets a fresh link only after two minutes with no progress. The same for the sound track of a video download.
- Long YouTube previews stuck on a blank screen: WebM files keep their index at the very end, far beyond what YouTube serves at the start. The preview now plays the MP4 of the same video (the highest one not above the chosen quality), which keeps its index at the start. Downloads are unchanged.

## 0.52.0 (Android)
- YouTube 403 found: YouTube refuses any part of a stream that lies too far ahead (the 0.51 test on a 3 GB file: everything up to 96 MB served, everything from 128 MB refused, the same with or without token or Origin). Downloads now wait and ask again when a part is refused (up to 10 minutes, getting fresh links now and then), so they continue as YouTube allows instead of failing; the screen shows "Waiting for YouTube…". The preview asks for the stream with a Range header again (the range= parameter was refused even at byte 0) and also waits and retries.
- The token page and the test of six ways of asking are no longer run when the quality list loads (faster list).

## 0.51.0 (Android)
- YouTube 403 diagnosis: the 0.50 test showed every way of asking is served near the start and a quarter in, and refused at the end of the file. The test now checks 10 places up to 256 MB plus the end (plain, plain without Origin, with token), and download and preview errors now say at which position (MB) YouTube refused.

## 0.50.0 (Android)
- YouTube 403: each new YouTube result now tests its real stream link at three places in the file (near the start, a quarter in, the end) in six ways (token for the video, token for the visitor, no token; with or without the Origin header) and uses the way that works at every place. The test result is shown at the end of any YouTube preview or download error, for example "video+O 206/206/206  plain 206/403/403".

## 0.49.0 (Android)
- YouTube 403 in the middle of a download or preview: YouTube lets a plain stream link run for a while (tens of MB, about a minute) and then refuses it unless the request carries a "proof of origin" token. 0.45 made the token but only used it when a link failed in the first 1.6 MB, which these links do not, so it never took effect. Now a token (made for the video, else for the visitor identity) is attached to every YouTube stream link whenever the server accepts one. Quality list, Origin header and stream reading stay as in 0.48.
- Error messages for YouTube links show the token state.

## 0.48.0 (Android)
- YouTube: the quality list uses the newer look-up again (no Origin header, region added, extra VR player), which gets past "YouTube is checking this network". The stream links it returns are read the old way again, with the Origin header, so preview and download work as they did before 0.41. Everything else of 0.41 to 0.45 in the YouTube path stays out.

## 0.47.0 (Android)
- Fixed "ZipImportError: bad local file header … yt-dlp-update.zip": the yt-dlp update the app downloads is a single-file program with a script line in front of its zip data, which Python cannot load, so the whole yt-dlp engine failed. The update is now repacked as a clean zip when downloaded, and a broken update file already on the phone is detected, deleted and replaced by the yt-dlp bundled in the app.

## 0.46.0 (Android)
- Put back the YouTube request code of version 0.40: the same player types asked all at once, the same request headers (with Origin), and the original range= way of reading the preview stream. Removed the changes of 0.41, 0.43, 0.44 and 0.45 (header removal, Range header, player-type order, proof-of-origin token). Preview and download went wrong after those changes. The fresh-link retry on 403 from 0.42 stays.

## 0.45.0 (Android)
- YouTube 403 on preview and download (stops after a few MB, or fails at once): YouTube now refuses app-style stream links unless the request carries a "proof of origin" token. The app now makes that token itself by running YouTube's own check script in a hidden page (the way NewPipe does), tests with a real request past the first megabyte whether the link works plain, with a visitor token or with a video token, and uses the one that works. Error messages now also show the token state ("token: ready / failed at …") so a failure can be diagnosed.

## 0.44.0 (Android)
- YouTube preview and download stopping with HTTP 403 (download stuck part-way, preview fails at 0:00): YouTube now wants a "PO token" for links from its iPhone, Android and TV player types, so those links play a few MB and are then refused. The app took whichever player type answered first, often one of those. It now asks only the VR app and the embedded web player (their links need no token) and uses the others only if both are refused.

## 0.43.0 (Android)
- Preview player: YouTube streams were still refused with HTTP 403 even with a fresh link. The preview asked for the stream with an extra "range=" address parameter; it now uses a normal Range header, the same request the downloader makes, which already worked.

## 0.42.0 (Android)
- Preview player: when YouTube refuses a stream with HTTP 403 (an old or expired link), the app now asks for a fresh link to the same quality once and plays it, instead of showing "This video can't be played". Works for both Android apps' video previews.

## 0.41.0 (Android)
- YouTube "checking this network": the app's look-ups for the phone and VR player types sent a browser-style Origin header, which makes YouTube treat them as web requests and flag them. They are now sent the way the real YouTube apps send them (no Origin, region added), and a newer VR player version is tried as well. The same plain request already worked in the Windows app on the same Wi-Fi

## 0.40.0 (Android)
- MovieBox: a pasted link no longer stops at the 5-minute trailer found on the page; when only small files are found the app now opens the page like Browse & grab does, plays it and lists the full files (every quality of the movie)
- YouTube: when YouTube refuses all look-ups the app silently asks once more before showing the "checking this network" message
- IDM By Encodal: new History button next to Link details. It lists links you opened, downloads you started, pages you visited in the browser and your searches; tap one to open it again, or clear all
- (earlier today in 0.39.0: faster Files page, new recycle-bin restore icon)

## 0.39.0 (Android)
- Files: the home page shows the last known counts at once and refreshes them quietly; the six categories are counted side by side and "still on disk" checks run on 8 threads, so Files and big lists open much faster
- Recycle bin: new Restore icon (circular arrow with clock hands) and round Restore / Delete buttons on every row
- YouTube: when the built-in reader finds only a few qualities, the list is shown after about a second instead of waiting for yt-dlp
- MovieBox: one more server and the right referer for the file addresses are tried (titles that only offer a trailer on the page still need Browse & grab)

## 0.38.0 (Android)
- YouTube downloads that were paused (or left for a while) no longer fail with "The server stopped allowing ranges (403)": the app asks YouTube for fresh links to the same streams and carries on from where it stopped, not from zero. Tapping Resume on an already failed download does the same
- The sound track of a YouTube download also keeps its place when paused and resumed

## 0.37.0 (Android)
- YouTube "checking this network": when YouTube refuses the app's own look-ups, the same question is now asked from inside the signed-in YouTube page you are watching (its cookies and visitor identity), which YouTube trusts
- Open the video in the in-app YouTube screen first, then open Downloader, for this route to be available

## 0.36.0 (Android) / 0.2.5 (Windows)
- YouTube "checking this network": when YouTube refuses every player type, the app now starts over once with a fresh visitor identity (as the YouTube app has) before giving up; the Windows app does the same after two refusals
- MovieBox links from the new moviebox01.com mirror: more server addresses are tried, and the download look-up now sends the title path too

## Windows app / extension (0.2.4)
- YouTube: the same page is never looked up twice at once (hovering many videos no longer piles up slow look-ups); one more player type is tried when the first is refused; the extension asks once more if the first answer is the sign-in check
- Extension and app: the quality list for a video is reused for 60 s / 30 min, so the second open is instant

## Windows app (0.2.3)
- YouTube: the quality list no longer waits for a check of every address, and the player service is asked up to twice per client, so the "sign-in check" message and the long wait are much rarer
- Link details: description, tags, views and caption (subtitle) tracks now fill in for YouTube links too

## Windows app (0.2.2)
- YouTube: the list of qualities now comes from YouTube's player service first (under a second, no sign-in needed) and downloads use those addresses; yt-dlp is only the fallback. This removes the "YouTube asked for a sign-in check" message in the app's Link details, the extension's Download this video panel and the popup

## Windows app / extension (0.2.1)
- Extension popup: the YouTube quality list is shown at once from YouTube's own player data; the exact list from the engine replaces it later, and when the engine is refused (sign-in check) the quick list stays instead of "Not available"
- Windows app: Options → General has a version line and a "Check for updates" button; a newer version opens the update window, whose button downloads the new installer directly

## Windows app / extension (next build)
- Extension: the YouTube quality list now appears at once (it was being cancelled by the slow page check, which is why only the "sign-in check" message showed); thumbnails for YouTube and pages with a poster appear immediately
- Extension: Auto-capture is on by default
- Extension: Images & links opens a viewer for images, videos, audio, PDFs and text files; slide with the arrow buttons, arrow keys, swipe or trackpad; any file can be downloaded from it
- Windows app: checks for a newer version a few seconds after start (and every 6 hours) and shows an Update available window

## v0.35.0
- Player: the next video now plays on the same player and decoder instead of building a new one for every video, which is what left the previous picture frozen while the sound kept playing
- YouTube Downloader: Share and Save to Gallery in the menu of every finished download (private downloads can be shared too); in select mode two new buttons share the selected videos or save them all to Gallery at once

## v0.34.0
- Player: moving to the next video no longer leaves the last picture of the previous one on screen; the old decoder is released fully before the next video starts, a stall first restarts on the phone's own decoder and only the second time falls back to FFmpeg software decoding (which was the cause of the stuck / laggy picture while the sound kept playing)
- Files: the Downloads count on the home screen matches the list (hidden marker files and missing files are no longer counted)
- Files: selected folders are clearly marked (check mark and blue highlight) in the Folders list and grid
- Sites: the real logos of all sites are saved on the phone while it is online, so they also show offline
- YouTube Downloader: with "Show downloads in Gallery" on, downloads from the YouTube screen are saved in Movies / Music (they used to stay private inside the app, which is why they never reached Gallery)
- YouTube downloads: a connection that YouTube slows to a crawl is dropped and re-opened at once instead of crawling for hours
- 2160p files whose video your phone cannot decode still play only the sound: that needs a hardware decoder for that format

## v0.33.0
- IDM By Encodal Files: "Share folder" works (every folder and file can now be handed to another app; before, files Android had not indexed were refused with "Nothing here can be shared")
- YouTube Downloader: with "Show downloads in Gallery" on, videos are saved into Movies / <folder> (music into Music, pictures into Pictures) where Gallery apps list them; Gallery apps skip the Downloads folder, which is why nothing showed before
- YouTube Downloader: the download sheet has a "Save in Gallery" switch for each download (it also sets the default in Settings)
- Videos downloaded before this update stay in Downloads

## v0.32.0
- YouTube downloads failing with "The server stopped allowing ranges (403)": YouTube streams now use at most 3 connections (16 made YouTube refuse the download) and a 403 is retried before giving up
- The same video in the same quality is downloaded once: adding it again shows "Already in your downloads" / "Already downloaded"; a failed one is replaced by the new try
- IDM By Encodal player: new Lock / Unlock padlock icons and a new Rotate icon

## v0.31.0
- Hold the picture in either player for 2x speed; slide up while holding for 3x; let go and it returns to normal
- Each app keeps its own YouTube: IDM By Encodal opens YouTube links in itself and no longer hands them to YouTube Downloader, which opens them in itself
- YouTube Downloader: new icon for the downloads list in the top bar; new setting "Show downloads in Gallery" (on = also in your phone's Gallery and media apps, off = only inside this app)
- Files: share a whole folder (long-press a folder, or "Share folder" in its menu); folders with nothing inside are hidden in the folder browser
- Recycle bin redesigned: summary card with Restore all / Empty bin, each item shows its days left with its own Restore and Delete buttons; selecting items shows the count and total size

## v0.30.0
- Preview of a YouTube stream (play button in the download sheet) now plays: YouTube refused the player's open-ended request with "HTTP 403", so streams are now read in 8 MB pieces like yt-dlp does; this also fixes the endless 0:00 / 0:00 spinner and makes seeking work
- The "Up next" row of a previewed stream shows the video's thumbnail
- Extension: hovering only shows the "Download this video" button; the quality list opens only when you click it
- Windows: the address and path in "Download complete" always wrap inside the window instead of being cut off

## v0.29.0
- Windows: the "Download complete" window fits its content on any display scale, so Open / Open folder / Close are always visible; it re-fits when text wraps and never grows past the screen
- Extension: the "Download this video" button now shows by itself on the biggest visible video (not only on hover) and follows it while scrolling; the ✕ hides it for that video
- Extension: on YouTube the list of qualities opens at once from the page's own player data (or one quick request) with sizes and a thumbnail + title row, then is replaced by the exact list from the app; other sites show the poster/og image
- Downloads: default is now 16 connections per download (was 8); saved defaults of 8 or 16 move to 16 once, custom values are kept
- YouTube Downloader player: the "Up next" list shows each video's own picture (falls back to a frame of the file), made one at a time at low priority so playback stays smooth

## v0.28.0
- Download sheet description: two lines with a blue "See more" at the end (only when the text is longer); it opens the whole description and turns into "See less" with the arrow pointing up
- The two dropdown arrows (audio row and More options) are thin light-grey chevrons that turn over when opened
- More options now opens the extra qualities and scrolls them into view (before, the list opened below the visible part, so nothing seemed to happen)

## v0.27.0
- Start-up video: the previous intro (2x speed) is back; the one made from the still image is removed
- YouTube audio languages: tracks in different languages were being merged into one, so some (like "Hindi original") were missing; every track now shows, and the default is the video's own original language
- Download sheet is smaller: shorter thumbnail, title and description, tighter cards and rows; the summary, Download button and Copy Title / Description / Link / All row now stay in view under the scrolling list
- Browse & grab on feeds (TikTok and similar): picks the video that is playing even when the player hides its address, and reads the qualities of the video on screen from its page address when the page offers one

## v0.26.0
- New start-up video built from the new IDM By Encodal image (slow zoom, glow, fade)
- Download sheet in both apps (IDM By Encodal and YouTube Downloader) now matches the new design: Downloader header with Video / Audio / All tabs and a close button, a thumbnail with a play button, video quality cards with a BEST tag and a play button on each, an audio-only row that opens to all choices, More options, a Download button with the size, and Copy Title / Description / Link / All + Close
- Browse & grab on TikTok, Instagram, Facebook and Snapchat feeds: only the video that is on screen is listed (not the next one that was preloaded), and TikTok shows its thumbnail
- YouTube links: sharing a YouTube link now lists the YouTube Downloader app (it can receive shared links), and in IDM By Encodal any YouTube link (shared, opened, pasted or from the clipboard banner) goes straight to the YouTube Downloader without showing IDM first

## v0.25.0
- Download sheet redesigned in the app's own style: the video qualities are cards on top (4K, 1440p, 1080p ... with the quality name, size and format; the chosen one is filled with the brand colour), the audio-only choices are rows below them, with a summary line and one Download button plus a Preview button
- Browse & grab: files that carry no extension (TikTok and other CDN links) are now captured, including from the page's own video player events and network answers; if nothing is captured, Grab asks the site readers about the open address and lists what they find
- Sites: every site can be added, edited or deleted (the + button, the Edit mode, or press and hold a site); the home screen strip follows your list; Reset brings the built-in list back
- Faster first answer for YouTube qualities (the first client's answer is used after 0.4 s instead of 0.7 s)

## v0.24.0
- YouTube "Sign in to confirm you're not a bot": the full reader now asks YouTube as seven different clients in turn, and as a last step with the cookies of the app's own YouTube page; the message is now plain (with a Try again button) instead of raw yt-dlp text
- IDM By Encodal: the Sites page and the Popular sites strip show each site's own logo (fetched once and kept on the phone; the coloured mark shows until it arrives)
- Browser extension: when a video-site page finishes loading, its qualities are read straight away and the toolbar icon shows a mark (or the count of media found), so the popup opens with everything ready to pick

## v0.23.0
- IDM By Encodal: new start-up video (the new brand intro, played at 2x speed, 2.5 s)
- IDM By Encodal: new **Sites** page (Favorite, Entertainment, More sites) opened from a new Sites tile on the home screen, plus a Popular sites strip on the home screen with "All sites"; tap a site to open it in the built-in browser and grab
- IDM By Encodal: YouTube addresses (the YouTube tile, the Sites page, shared and opened YouTube links) now open in the YouTube Downloader app when it is installed
- YouTube Downloader: quality picker redesigned like a download manager sheet: Music options and Video options as radio choices (144P ... 1080P HD, 2K, 4K) with file sizes, the folder path and free space, Rename, Preview, and one big DOWNLOAD button; "More options" still holds everything else
- Faster start of the picker: the answer is shown as soon as the first client returns several qualities

## v0.22.0
- YouTube Downloader: the playback notification now appears when you leave the app while a video plays (it is started at that moment, which Android requires), and the app asks for notification permission, so download progress notifications show too
- Downloads finish much sooner: the file is cut into many small pieces that all connections share, so the end no longer waits for one slow connection; the sound track is fetched on several connections and joined with larger copy buffers
- Playlist sheet: qualities come from the fast built-in reader first, and a playlist link that also names a video starts reading that video at once
- Quality list for a single video answers as soon as the first client returns several qualities

## v0.21.0
- YouTube quality list is now short, like the YouTube app: one row per quality (4K, 2K, Full HD, High HD, Good, Medium, Low), one sound-only row, and everything else (other codecs, 60 fps copies, more bit-rates, loudness-boosted copies) folded under "More options"
- Videos with several sound languages: the default language is used for every download, and a language row at the top lets you pick another one; the file name carries the language
- YouTube Downloader is fully separate from IDM By Encodal: it no longer takes shared links or file links, previews and downloaded videos, series and mini window play in its own YouTube player, and download notifications open its own downloads page
- The "Background playing" notification now appears only while a video really plays in the background (and goes away when you return to the app); it used to show as soon as the app opened
- IDM By Encodal keeps its share-a-link and open-link support

## v0.20.0
- YouTube app: youtube.com, m.youtube.com, www.youtube.com, music.youtube.com and youtu.be are now supported links, so it appears in Settings > Apps > Open by default > Add link and can open YouTube links
- Single video quality list: YouTube is asked as five different apps at the same time and the answer with the most qualities is used, in about a second. Rows read like the playlist list: Audio only, Low, Medium, High (720p), Full HD (1080p), 2K, 4K. If the quick answer has fewer than 3 qualities the app waits for the full reader instead of showing one row
- Files: deleting is shown at once (the item disappears immediately, no need to leave and come back), and comes back if you cancel Android's confirmation

## v0.19.0
- YouTube quality list: when YouTube answers "sign in to confirm you're not a bot" to one app-client, the reader now asks as several others (VR, iOS, TV, embedded, Android) and uses the first that returns streams, for single videos and playlists
- YouTube app: "Browse & grab" and "Sign in" are gone from the download window; Preview plays inside the YouTube player (with its sound track for video + sound pairs) instead of another player
- Player: smaller icons and minimise arrow; aspect ratio moved to the bottom bar next to rotate
- Thumbnails are kept on the phone and still show without internet; finished downloads fall back to a frame from the video

## v0.18.0
- YouTube app: light and dark theme (Settings > Appearance > Theme: System / Light / Dark) for downloads, settings and the player page
- New rotate icon in the player; pause / previous / next buttons in the middle are smaller
- Quality list now shows YouTube-style names: Low, Medium, Good, High · HD, Full HD, 2K, 4K next to the resolution
- No internet: the home page shows "No internet connection" with "Go to downloads" and "Try again", and reloads by itself when the network returns
- Smoother downloads list (no refresh while scrolling) and faster downloads (16 connections by default)

## v0.17.0
- YouTube-style player: all features are now icons on the video itself (top: subtitles, sound track, aspect ratio, background audio, mini window, more; bottom: lock, mute, speed, full screen), sized from the screen width so they fit every phone. The chip row under the video is gone. "More" holds loop, autoplay, sleep timer, speed and video details
- Update dialog now downloads and installs inside the dialog, without leaving the app: progress bar with speed, 4 parallel download parts for a quicker download, then Android's install confirmation. "Check for updates" in the YouTube Downloads settings uses the same dialog and says "You're up to date" when there is nothing new

## v0.16.0
- YouTube-style player now has the full feature set of the main player: swipe up/down on the left for brightness, on the right for volume, swipe sideways to seek, double-tap left/right for 10 seconds, double-tap middle for play/pause; aspect ratio (Fit / Fill / Stretch / 16:9 / 4:3), rotate, subtitles (built-in tracks or add a file), sound track / language, mute, screen lock, sleep timer, speed, loop, autoplay, picture-in-picture
- Background playback: the sound keeps playing when you leave the app or turn the screen off, with a notification (pause / next / mute / loop / mini window / close). The notification disappears as soon as you are back in the app. Can be switched off in Downloads settings
- Downloads settings (YouTube app): new "Keep playing in the background" switch, "Check for updates" row, and the update dialog appears when you open the page if a new version exists
- Downloads list now reacts at once: pause / resume show immediately, running downloads refresh about twice a second, deleting removes the row straight away
- YouTube top bar: the reload button is now a Home icon (goes to the YouTube home page) and the downloads list button has a new "download list" icon

## v0.15.0
- Fixed: in the YouTube-style player the next video (for example a 1440x2560 file) said "This video can't be played" while the same file played when opened directly. Every video now gets a fresh picture surface, and if the phone's hardware decoder refuses a file the player retries once with the built-in FFmpeg decoder. If it still fails, the reason is shown on screen
- Vertical videos get a taller player area (like the YouTube app) instead of a thin strip
- Update dialog: "Update now" starts downloading at once inside the app (no extra tap), then Android asks to install
- Files: new Home dashboard - storage card with a bar split into videos / pictures / audio / files, category tiles (Downloads, Videos, Images, Audio, Documents, APKs, Folders, Recycle bin) with counts and sizes, recent files strip, quick-access folders
- Files: new Documents and APKs lists; Folders and media folders can be shown as a grid (two big tiles per line) or a list, with the same list / grid button as the files
- Files: new recycle bin icon and a cleaner delete icon
- Back from any list returns to Home

## v0.14.0
- New YouTube-style player for downloaded videos: picture on top, title and channel below, speed / loop / autoplay / sound track / info chips, an "Up next" list of your other downloads, red seek bar, tap for controls, double-tap left or right for 10 seconds, full screen by the corner button or by turning the phone, mini window (picture-in-picture) when you leave the app. Opens from the Downloads list in the YouTube app and the Full list in IDM
- YouTube quality list works like the YouTube app: one row per quality (2160p, 1440p, 1080p60, 720p, 480p, 360p...), the best sound is merged in automatically (no more picking a picture row and a sound row), sizes shown, then the sound-only rows. The first answer is used at once instead of waiting for the slower reader
- The quality sheet in IDM groups rows under "Video · with sound" and "Sound only"
- Files tab is much quicker: rows appear in batches (first screen at once), folder item counts are read in the background, folders are listed off the main thread, picture loading uses more threads
- Files tab redesigned like a file manager: storage card (used / free) on the Folders home, quick access folders (Download, DCIM, Movies, Pictures, Music, Documents), clickable path (breadcrumb) to jump to any parent folder, file type and date + time on every row, folder date and item count

## v0.13.1
- Update dialog: when a newer version exists, both apps now show "Update available" (version, size, what's new) as soon as they open, with Update now / Later
- The YouTube Downloader app now has the YouTube-style icon (red play button on white)
- The YouTube home-screen shortcut feature was removed from IDM By Encodal (the long-press on the YouTube tab and the Settings section); use the separate YouTube Downloader app instead

## v0.13.0
- New stand-alone app "YouTube Downloader" with its own package name io.encodal.youtube: it opens straight into the YouTube page with the private downloads list, and installs next to IDM By Encodal
- It has its own update feed (youtube-version.json) and its own APK (IDM-YouTube.apk), built in the same release as the main app and signed with the same key
- The main app keeps its YouTube page and shortcut, nothing was removed

## v0.12.5
- Player: AAC sound (MP4A-LATM / HE-AAC, as in HLS downloads) is decoded by FFmpeg instead of the phone's c2.android.aac.decoder, which could hang and leave a video with no sound that never advanced
- Player: when the freeze watchdog has to restart playback, video is decoded in software (FFmpeg) for that run; Next, Previous and a new video start again with hardware decoding and a fresh watchdog

## v0.12.4
- HLS to MP4 rewritten: the saved file's clock now starts at 0, never jumps (ad breaks and joined segments restart the clock in some streams) and every key frame is marked, so the player can start and seek anywhere. This is the likely cause of videos that stopped after a seek with no sound
- Each converted video gets a "File check" line (samples, key frames, a seek test), shown under Details in the Full list
- The player ignores the MP4 edit list, which can stall some files at the start
- Quality list for HLS streams appears faster: only one playlist is read for all qualities
- "All episodes" now also works on sites without a numbered API (ARY Plus): it presses each Episode card in turn and grabs the stream; tap again to stop. Captured rows are named E1, E2 …
- The ARY Plus page reader also presses the page's play button
- Downloads list button added to the YouTube top bar of the main app
- Player: (i) details already show the decoder; unchanged

## v0.12.3
- ARY Plus links work: streams (.m3u8) loaded by the page are now captured, including playlists with relative links; share links (social.aryplus.tv/sharer/...) open the real page
- Player: a freeze watchdog. If playback shows "playing" but the clock does not move (seen on 4K and HLS files), the player nudges itself, then restarts the engine once at the same spot
- Player: asynchronous hardware decoding for heavy (4K) video
- Player info (i) now shows codec, resolution, frame rate, decoder (hardware or software) and dropped frames
- HLS downloads are saved with their time starting at 0, so players start immediately
- Portrait streams are named by their short side (1440p instead of 2560p)
- Main app: new "Full list" page for all downloads with the same features as the YouTube shortcut: chips, sort, list and grid, search, select, details, rename, share
- Shortcut-list fixes carried over

## v0.12.2
- YouTube shortcut Downloads page now looks like the YouTube app: dark page, storage card, chips (All, Videos, Shorts, Playlists, Audio, Downloaded), Play all and Shuffle
- Sort by newest, oldest, name A to Z or Z to A, largest, smallest or longest; switch between list and grid
- Search your downloads, hold a video to select several, select all, delete selected
- Each video has a menu: Play, Details, Rename, Select, Delete; playlists: Open, Play all episodes, Details, Delete
- Details show channel, size, length, resolution, format and date; channel name is now saved with new downloads
- New Downloads settings page: default quality, Wi-Fi only, storage, delete all downloads, help
- Fixed: deleting a download could bring it back after the app was restarted
- Removed the Share option for shortcut downloads

## v0.12.1
- Sound and picture now download side by side and finish together, so the sound is no longer fetched after the video is complete
- YouTube shortcut downloads are saved inside the app only (not in your phone's Downloads or gallery) and appear only in the shortcut's Downloads page
- Episode and video thumbnails show right away, even while a download is still running
- Playlist quality sheet redesigned with clean selectable rows
- YouTube quality list opens faster

## v0.12.0
- Playlists: tap download on a YouTube playlist page (a drama or show) and pick one quality for every episode; all episodes are read and queued in order
- Downloads page redesigned: storage overview, filters (All, Downloading, Completed, Queued), live progress with speed and time left, Watch buttons, list or grid, sorting
- Playlists show as one series card; open it for the episode page with Download All, Play, and a Downloaded badge on each episode

## v0.11.4
- YouTube shortcut downloads now show every download, not only finished ones: a progress bar, percent, size so far, speed and time left, with tap to pause or resume and press and hold to cancel
- Finished videos have a play button on the thumbnail, and thumbnails skip black first frames
- Faster download sheet from YouTube: the same video address is used for the read-ahead and the sheet, and the engine is started as soon as YouTube opens

## v0.11.3
- YouTube shortcut downloads: a proper Downloads screen with thumbnails and durations, list or grid view, and sort by newest, oldest, name or size; tap to play, press and hold to play, share or remove

## v0.11.2
- Windows: dialog windows now resize themselves reliably (the progress window shrinks when details are hidden, and the complete window fits long addresses)
- Open-source licences are no longer shown in the Android app
- YouTube shortcut opens as its own screen without the bottom bar, with a new button in the top bar that lists your downloaded videos and plays them right there

## v0.11.1
- YouTube quality list works while signed in: sign-in cookies are no longer sent to YouTube for the list (this caused "format not available"), and a failed signed-in read is retried as a guest
- The YouTube download sheet is always white, matching the rest of the app
- Press and hold the YouTube button in the bottom bar to add a YouTube shortcut (red play icon) to the home screen
- New Settings > YouTube shortcut: change the name shown under the icon

## v0.11.0
- Windows: the "Download complete" window now wraps long paths and addresses so the buttons always show, and dialog windows grow and shrink to fit their content (for example after "Hide details")
- Files opens instantly with the last list and refreshes quietly in the background; thumbnails stay cached between visits
- File details now look like a proper card with File and Media sections (name, location, size, date, format, resolution, length)
- Home page is cleaner: Connections per file and the Advanced request options moved to Settings
- YouTube: tapping download shows the quality sheet on top of YouTube, so you stay where you are; the quality list starts loading while the video plays, so it opens faster
- YouTube sign-in: the app no longer sends its package name to Google, which was blocking account sign-in inside the page

## v0.10.2
- Seeking is smoother: jumps land on the nearest keyframe, with a bigger forward and back buffer, so the picture no longer freezes for seconds after moving the seek bar
- YouTube download list: Preview now plays video and sound together (before, high-quality previews were silent)
- YouTube mini window: fewer forced resumes and re-layouts, so it no longer stutters between play and stop
- Legal and help redesigned: icon rows with a short description and arrow, grouped in one clean card

## v0.10.1
- Player redesigned to follow the reference layout: animated bars + scrolling title, flat icon row (info, audio, subtitles, speed, timer, more) with a round close button, time "00:00 / 00:00 (1.0x)", lock + thin seek bar, outlined round play button with previous / next (or -10 s / +10 s), aspect, rotate and mini-window buttons
- YouTube: the bottom bar is back, every video, link and new-window stays inside the YouTube screen, app links never open another app

## v0.10.0
- New player engine for everything: hardware decoding where your phone supports it, built-in software decoders (FFmpeg) for the rest - MKV, HEVC, AV1, VP9, AVI, FLV, AC3, DTS, Opus and more
- Subtitles (embedded or from a file), audio tracks, speed, volume boost and equalizer all work in the one engine
- YouTube mini window pairs separate video and sound streams inside the same player
- Smaller app: the extra player libraries and the compatibility web player are gone
- New Open-source licences page (More > Legal and help)

## v0.9.2
- Player: removed the automatic "restart after 1-2 seconds" and added a freeze-recovery after seeking
- Files: stays in the folder you were in after playing a file (no more jump back to the main Files page)
- Files: real previews for every file type - app icons for APKs, first page for PDFs, cover art for music, colour-coded type tiles (DOC, XLS, ZIP, ...) for everything else
- Files: richer Details (resolution, duration, bitrate, dimensions, APK package/version)
- New: Privacy Policy, Terms and Conditions, Disclaimer, Cookie Policy, DMCA, About and Contact - in the app (More > Legal and help) and on the website
- New modern floating bottom bar with brand gradient, also shown in the browser

## v0.9.1
- Start-up animation now has its sound (sped up with the video) and a Skip button (top right); tapping the screen no longer skips
- YouTube mini window: lighter page styling so the small window appears faster and the video/sound start sooner

## v0.9.0
- New brand logo: launcher icon, home header, extension, Windows app and website
- New start-up animation (the intro video at 2x speed, 4 seconds, tap to skip)
- YouTube mini window is back to showing YouTube itself (only the video, small window) instead of opening the app player

## v0.8.4
- Player: fixes the black screen at the start (video now starts only after the picture surface exists, plus an automatic refresh seek if the decoder starts without drawing)
- Player: Fit / Fill / Stretch / 16:9 / 4:3 now really change the picture in the built-in engine
- YouTube mini window: stream links are prepared in the background as soon as a video opens, so the mini window opens instantly; clear message if a video has no playable stream

## v0.8.3
- Player: fixes black / half-size / off-centre picture while sound plays (built-in now scales the picture itself, surface stays full size, sync flags that dropped frames removed)
- Player: aspect buttons (Fit / Fill / Stretch / 16:9 / 4:3) now work inside the built-in engine
- YouTube mini window: shows the real reason if it cannot start instead of silently leaving the app

## v0.8.2
- Player: the universal built-in engine is now the default for every file (plays everything, no more "sometimes video / sometimes only sound")
- Music: audio files get a professional visualizer - cover art (or a big music note) in a circle with dancing bars, ripple waves and a wave line

## v0.8.1
- YouTube: ads removed at the source (video ads, sponsored cards, promoted results, banners) plus extra ad-request blocking
- Player: fixes "audio plays but no picture" in the built-in engine (video output auto re-attaches)
- YouTube mini window: works for every video (pairs video + audio streams), waits longer, never falls back to a black window
- Grab: new "Page contents" screen lists every image, video, audio and file on the page
- New refresh icon; redesigned player bottom controls (glass round buttons, bigger gradient play, cyan seek bar)

## v0.8.0
- Player: modern top bar (glass buttons, grouped tools, engine badge) and live time / seek bar in built-in mode (was stuck at 00:00)
- Player: much smoother 4K / heavy videos in the built-in engine (frame dropping, fast decode, all CPU cores)
- YouTube mini window (picture-in-picture) now opens the video in the app's own player, so it is never black
- YouTube top bar: modern round glass icon buttons

## v0.7.2
- App update: reliable check (no more "Can't check right now"), now shows what's new in every release
- Player: opens big/4K/HEVC/AV1 videos straight in the built-in built-in engine, no more long black screen
- Player: Rotate button moved to the bottom bar
- YouTube mini window (picture-in-picture) now shows only the video, instantly
- Files: video thumbnails never stay blank (frame grab, then a play-mark tile)

## v0.7.1
- New player logic, bottom rotate, YouTube PiP rework, thumbnails fallback

## v0.7.0
- New launcher icon (indigo → cyan) and a fully redesigned home screen: live stats, quick actions, All/Active/Done filter

## v0.6.0
- Notification controls: Pause, Next, Mute, Loop, Mini window
- Mini window (picture-in-picture) and background audio are now separate modes
- Built-in built-in engine: MKV, HEVC, AVI, FLV, AC3, DTS and more play inside the player

## v0.5.0
- Files v2 (sort, grid, multi-select, share, recycle bin), image swipe and slideshow, MX-style player tools
