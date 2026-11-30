package pl.mariusz.kalendarzwydarzen;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.Context;
import android.graphics.Color;
import android.os.SystemClock;
import android.view.View;
import android.widget.RemoteViews;

import org.json.JSONArray;
import org.json.JSONObject;

/** Mały widżet 2×1: tylko najbliższe wydarzenie, z żywym odliczaniem (Chronometer — tyka sam, bez odświeżania). */
public class EventsWidgetSmall extends AppWidgetProvider {

    @Override
    public void onUpdate(Context c, AppWidgetManager m, int[] ids) { EventsWidget.refresh(c); }

    @Override
    public void onDisabled(Context c) { EventsWidget.refresh(c); }

    static RemoteViews build(Context c) {
        RemoteViews v = new RemoteViews(c.getPackageName(), R.layout.widget_small);
        long now = System.currentTimeMillis();
        JSONObject next = null;
        JSONArray items = EventsWidget.items(c);
        for (int i = 0; i < items.length(); i++) {
            JSONObject e = items.optJSONObject(i);
            if (e != null && e.optLong("end") > now) { next = e; break; }
        }
        android.content.Intent open = EventsWidget.openIntent(c);
        if (next == null) {
            v.setViewVisibility(R.id.sBox, View.GONE);
            v.setViewVisibility(R.id.sEmpty, View.VISIBLE);
            v.setOnClickPendingIntent(R.id.sRoot, PendingIntent.getActivity(c, 910, open, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE));
            return v;
        }
        v.setViewVisibility(R.id.sBox, View.VISIBLE);
        v.setViewVisibility(R.id.sEmpty, View.GONE);

        long start = next.optLong("start"), end = next.optLong("end");
        boolean allDay = next.optBoolean("allDay");
        boolean live = start <= now;
        v.setTextViewText(R.id.sName, next.optString("title"));
        String line = next.optString("line");
        v.setTextViewText(R.id.sLine, line);
        v.setViewVisibility(R.id.sLine, line.isEmpty() ? View.GONE : View.VISIBLE);
        try { v.setInt(R.id.sBar, "setBackgroundColor", Color.parseColor(next.optString("color", "#FF8A5B"))); } catch (Exception ignored) { }

        String day = EventsWidget.dayLabel(Math.max(start, now), now);
        boolean ticking = !live && !allDay && start - now < 86400000L;
        if (live) {
            v.setTextViewText(R.id.sWhen, "TRWA");
            v.setTextColor(R.id.sWhen, 0xFF4ADE80);
        } else {
            v.setTextViewText(R.id.sWhen, allDay ? day + " · cały dzień" : day + " " + EventsWidget.hm(start) + (ticking ? " · za" : ""));
            v.setTextColor(R.id.sWhen, "Dziś".equals(day) ? 0xFFFF8A5B : 0xFFE8EBF2);
        }
        if (ticking) {
            v.setViewVisibility(R.id.sCd, View.VISIBLE);
            v.setChronometer(R.id.sCd, SystemClock.elapsedRealtime() + (start - now), null, true);
            v.setChronometerCountDown(R.id.sCd, true);
        } else {
            v.setChronometer(R.id.sCd, SystemClock.elapsedRealtime(), null, false);
            v.setViewVisibility(R.id.sCd, View.GONE);
        }

        // Stuknięcie otwiera właśnie to wydarzenie
        open.putExtra(EventsWidget.EXTRA_EV, next.optString("key"));
        v.setOnClickPendingIntent(R.id.sRoot, PendingIntent.getActivity(c, 911, open, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE));
        return v;
    }
}
