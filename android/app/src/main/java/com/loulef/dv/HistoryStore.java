package com.loulef.dv;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** Tiny JSON-backed history store (no database needed for this app). */
public final class HistoryStore {

    private static final String PREFS = "loulef_history";
    private static final String KEY = "entries";

    private HistoryStore() {
    }

    public static class Item {
        public String title;
        public String quality;
        public String size;
        public String uri;
        public long date;
        public String thumbnail;
    }

    public static List<Item> load(android.content.Context context) {
        List<Item> items = new ArrayList<>();
        String raw = context.getSharedPreferences(PREFS, 0).getString(KEY, "[]");
        try {
            JSONArray array = new JSONArray(raw == null ? "[]" : raw);
            for (int i = 0; i < array.length(); i++) {
                JSONObject o = array.getJSONObject(i);
                Item item = new Item();
                item.title = o.optString("title");
                item.quality = o.optString("quality");
                item.size = o.optString("size");
                item.uri = o.optString("uri");
                item.date = o.optLong("date");
                item.thumbnail = o.optString("thumbnail");
                items.add(item);
            }
        } catch (Exception ignored) {
        }
        return items;
    }

    public static void add(android.content.Context context, Item item) {
        List<Item> items = load(context);
        items.add(0, item);
        while (items.size() > 100) {
            items.remove(items.size() - 1);
        }
        save(context, items);
    }

    public static void remove(android.content.Context context, String uri) {
        List<Item> items = load(context);
        for (int i = items.size() - 1; i >= 0; i--) {
            if (items.get(i).uri.equals(uri)) {
                items.remove(i);
            }
        }
        save(context, items);
    }

    public static void clear(android.content.Context context) {
        context.getSharedPreferences(PREFS, 0).edit().remove(KEY).apply();
    }

    private static void save(android.content.Context context, List<Item> items) {
        JSONArray array = new JSONArray();
        for (Item item : items) {
            JSONObject o = new JSONObject();
            try {
                o.put("title", item.title);
                o.put("quality", item.quality);
                o.put("size", item.size);
                o.put("uri", item.uri);
                o.put("date", item.date);
                o.put("thumbnail", item.thumbnail);
                array.put(o);
            } catch (Exception ignored) {
            }
        }
        context.getSharedPreferences(PREFS, 0).edit().putString(KEY, array.toString()).apply();
    }

    public static String formatDate(long millis) {
        return new SimpleDateFormat("dd MMM · HH:mm", Locale.US).format(new Date(millis));
    }
}
