package pl.mariusz.kalendarzwydarzen;

import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.view.View;
import android.widget.RemoteViews;
import android.widget.RemoteViewsService;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** Wiersze listy dużego widżetu: nagłówki dni + wydarzenia. */
public class WidgetService extends RemoteViewsService {

    @Override
    public RemoteViewsFactory onGetViewFactory(Intent intent) { return new Rows(getApplicationContext()); }

    private static final class Row {
        String day;        // != null → nagłówek dnia
        JSONObject ev;
    }

    private static final class Rows implements RemoteViewsFactory {
        private final Context c;
        private final List<Row> rows = new ArrayList<>();
        private long now;

        Rows(Context c) { this.c = c; }

        @Override public void onCreate() { }
        @Override public void onDestroy() { rows.clear(); }

        @Override
        public void onDataSetChanged() {
            rows.clear();
            now = System.currentTimeMillis();
            JSONArray items = EventsWidget.items(c);
            String lastDay = null;
            for (int i = 0; i < items.length(); i++) {
                JSONObject e = items.optJSONObject(i);
                if (e == null || e.optLong("end") <= now) continue;   // minione odpadają same, bez otwierania apki
                String day = EventsWidget.dayLabel(Math.max(e.optLong("start"), now), now);
                if (!day.equals(lastDay)) {
                    Row h = new Row(); h.day = day; rows.add(h);
                    lastDay = day;
                }
                Row r = new Row(); r.ev = e; rows.add(r);
            }
        }

        @Override public int getCount() { return rows.size(); }
        @Override public int getViewTypeCount() { return 2; }
        @Override public long getItemId(int position) { return position; }
        @Override public boolean hasStableIds() { return false; }
        @Override public RemoteViews getLoadingView() { return null; }

        @Override
        public RemoteViews getViewAt(int position) {
            if (position < 0 || position >= rows.size()) return new RemoteViews(c.getPackageName(), R.layout.widget_day);
            Row r = rows.get(position);
            if (r.day != null) {
                RemoteViews v = new RemoteViews(c.getPackageName(), R.layout.widget_day);
                v.setTextViewText(R.id.day, r.day.toUpperCase());
                v.setTextColor(R.id.day, "Dziś".equals(r.day) ? 0xFFFF8A5B : 0xFF8A93A8);
                v.setOnClickFillInIntent(R.id.day, new Intent());
                return v;
            }
            JSONObject e = r.ev;
            RemoteViews v = new RemoteViews(c.getPackageName(), R.layout.widget_row);
            long start = e.optLong("start"), end = e.optLong("end");
            boolean allDay = e.optBoolean("allDay");
            boolean live = start <= now && end > now;
            v.setTextViewText(R.id.time, live ? (allDay ? "cały dzień" : "od " + EventsWidget.hm(start)) : allDay ? "cały dzień" : EventsWidget.hm(start));
            String cd = EventsWidget.countdown(start, end, allDay, now);
            v.setTextViewText(R.id.cd, cd);
            v.setViewVisibility(R.id.cd, cd.isEmpty() ? View.GONE : View.VISIBLE);
            v.setTextColor(R.id.cd, live ? 0xFF4ADE80 : 0xFFFF8A5B);
            v.setTextViewText(R.id.name, e.optString("title"));
            String line = e.optString("line");
            v.setTextViewText(R.id.line, line);
            v.setViewVisibility(R.id.line, line.isEmpty() ? View.GONE : View.VISIBLE);
            try { v.setInt(R.id.bar, "setBackgroundColor", Color.parseColor(e.optString("color", "#FF8A5B"))); } catch (Exception ignored) { }
            v.setOnClickFillInIntent(R.id.row, new Intent().putExtra(EventsWidget.EXTRA_EV, e.optString("key")));
            return v;
        }
    }
}
