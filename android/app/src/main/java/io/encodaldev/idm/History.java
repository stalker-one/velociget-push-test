package io.encodaldev.idm;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** A short history of what the person did: links opened in Link details, downloads started, pages visited and searches made. */
final class History {
    private History() { }

    static final class Entry {
        String type = "", text = "", url = "";
        long time;
    }

    private static final int MAX = 300;

    static synchronized void add(Context c, String type, String text, String url) {
        try {
            if (url == null) url = "";
            if (text == null || text.trim().isEmpty()) text = url;
            if (text.isEmpty()) return;
            List<Entry> l = list(c);
            if (!l.isEmpty() && l.get(0).type.equals(type) && l.get(0).url.equals(url) && l.get(0).text.equals(text)) return;
            Entry e = new Entry();
            e.type = type; e.text = text.trim(); e.url = url; e.time = System.currentTimeMillis();
            l.add(0, e);
            while (l.size() > MAX) l.remove(l.size() - 1);
            save(c, l);
        } catch (Throwable ignored) { }
    }

    static synchronized List<Entry> list(Context c) {
        List<Entry> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(Prefs.getStr(c, "history", "[]"));
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                Entry e = new Entry();
                e.type = o.optString("t"); e.text = o.optString("x"); e.url = o.optString("u"); e.time = o.optLong("w");
                out.add(e);
            }
        } catch (Throwable ignored) { }
        return out;
    }

    static synchronized void clear(Context c) { Prefs.putStr(c, "history", "[]"); }

    private static void save(Context c, List<Entry> l) throws Exception {
        JSONArray a = new JSONArray();
        for (Entry e : l) a.put(new JSONObject().put("t", e.type).put("x", e.text).put("u", e.url).put("w", e.time));
        Prefs.putStr(c, "history", a.toString());
    }
}
