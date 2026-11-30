package pl.mariusz.kalendarzwydarzen;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.widget.RemoteViews;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.Locale;

/**
 * Duży widżet: przewijana lista nadchodzących wydarzeń pogrupowana po dniach, z odliczaniem i „gdzie oglądać”.
 * Stuknięcie w wydarzenie otwiera jego szczegóły w apce, ⟳ uruchamia synchronizację.
 * Dane wystawia strona przez Android.widget(json) → zapis w prefs „widget”.
 */
public class EventsWidget extends AppWidgetProvider {

    static final String ACTION_TICK = "kw.widget.tick";
    static final String ACTION_SYNC = "kw.widget.sync";
    static final String EXTRA_EV = "ev";
    private static final String[] DN = {"nd", "pon", "wt", "śr", "czw", "pt", "sob"};

    static void save(Context c, String json) {
        Alarms.prefs(c).edit().putString("widget", json).putBoolean("widgetSyncing", false).apply();
        refresh(c);
    }

    /** Odświeża oba widżety (duży i mały) i planuje kolejne „tyknięcie” odliczania. */
    static void refresh(Context c) {
        AppWidgetManager m = AppWidgetManager.getInstance(c);
        int[] big = m.getAppWidgetIds(new ComponentName(c, EventsWidget.class));
        int[] small = m.getAppWidgetIds(new ComponentName(c, EventsWidgetSmall.class));
        for (int id : big) m.updateAppWidget(id, build(c, id));
        if (big.length > 0) m.notifyAppWidgetViewDataChanged(big, R.id.list);
        for (int id : small) m.updateAppWidget(id, EventsWidgetSmall.build(c));
        scheduleTick(c, big.length + small.length > 0);
    }

    @Override
    public void onUpdate(Context c, AppWidgetManager m, int[] ids) { refresh(c); }

    @Override
    public void onDisabled(Context c) { refresh(c); }

    @Override
    public void onReceive(Context c, Intent i) {
        String a = i.getAction();
        if (ACTION_TICK.equals(a)) { refresh(c); return; }
        if (ACTION_SYNC.equals(a)) {
            Alarms.prefs(c).edit().putBoolean("widgetSyncing", true).apply();
            try { BgSync.runOnce(c); } catch (Throwable t) { Net.note(c, "widget sync: " + t); }
            refresh(c);
            return;
        }
        super.onReceive(c, i);
    }

    private static RemoteViews build(Context c, int id) {
        RemoteViews v = new RemoteViews(c.getPackageName(), R.layout.widget_events);
        JSONObject j = data(c);
        boolean syncing = Alarms.prefs(c).getBoolean("widgetSyncing", false);
        v.setTextViewText(R.id.mode, syncing ? "synchronizuję…" : j.optString("mode", ""));

        // Lista (RemoteViewsService); osobne URI na widżet, żeby launcher nie mieszał adapterów
        Intent svc = new Intent(c, WidgetService.class).putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id);
        svc.setData(Uri.parse(svc.toUri(Intent.URI_INTENT_SCHEME)));
        v.setRemoteAdapter(R.id.list, svc);
        v.setEmptyView(R.id.list, R.id.empty);

        // Szablon kliknięcia w wiersz — każdy wiersz dokłada klucz wydarzenia (fill-in)
        int mutable = Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0;
        v.setPendingIntentTemplate(R.id.list, PendingIntent.getActivity(c, 901, openIntent(c),
                PendingIntent.FLAG_UPDATE_CURRENT | mutable));

        PendingIntent open = PendingIntent.getActivity(c, 900, openIntent(c), PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        v.setOnClickPendingIntent(R.id.head, open);
        v.setOnClickPendingIntent(R.id.empty, open);
        v.setOnClickPendingIntent(R.id.sync, PendingIntent.getBroadcast(c, 902,
                new Intent(c, EventsWidget.class).setAction(ACTION_SYNC), PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE));
        return v;
    }

    static Intent openIntent(Context c) {
        return new Intent(c, MainActivity.class).setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
    }

    static JSONObject data(Context c) {
        try { return new JSONObject(Alarms.prefs(c).getString("widget", "{}")); } catch (Exception e) { return new JSONObject(); }
    }

    static JSONArray items(Context c) {
        JSONArray a = data(c).optJSONArray("items");
        return a == null ? new JSONArray() : a;
    }

    /* ---------- Teksty ---------- */

    static long dayStart(long t) {
        Calendar k = Calendar.getInstance();
        k.setTimeInMillis(t);
        k.set(Calendar.HOUR_OF_DAY, 0); k.set(Calendar.MINUTE, 0); k.set(Calendar.SECOND, 0); k.set(Calendar.MILLISECOND, 0);
        return k.getTimeInMillis();
    }

    /** „Dziś” / „Jutro” / „śr 3.12”. */
    static String dayLabel(long t, long now) {
        long dd = Math.round((dayStart(t) - dayStart(now)) / 86400000.0);
        if (dd <= 0) return "Dziś";
        if (dd == 1) return "Jutro";
        Calendar b = Calendar.getInstance(); b.setTimeInMillis(t);
        return DN[b.get(Calendar.DAY_OF_WEEK) - 1] + " " + new SimpleDateFormat("d.MM", Locale.getDefault()).format(new Date(t));
    }

    static String hm(long t) { return new SimpleDateFormat("HH:mm", Locale.getDefault()).format(new Date(t)); }

    /** „TRWA” / „za 45 min” / „za 2 h 15 min” / „za 14 h” / "" (dalej niż doba). */
    static String countdown(long start, long end, boolean allDay, long now) {
        if (start <= now && end > now) return "TRWA";
        if (allDay || start <= now) return "";
        long d = start - now;
        long min = (d + 59999) / 60000;
        if (min < 60) return "za " + min + " min";
        if (d >= 86400000L) return "";
        long h = min / 60, m = min % 60;
        if (h < 6 && m > 0) return "za " + h + " h " + m + " min";
        return "za " + h + " h";
    }

    /* ---------- Odświeżanie odliczania ----------
       Budzik RTC bez wybudzania: gdy ekran zgaszony, nic się nie dzieje (zero baterii); po włączeniu ekranu
       zaległe odświeżenie wpada od razu. Co minutę, gdy coś startuje w ciągu 6 h; co 5 min w ciągu doby;
       poza tym na najbliższą granicę (start/koniec wydarzenia, północ, doba przed startem). */
    private static void scheduleTick(Context c, boolean any) {
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return;
        PendingIntent pi = PendingIntent.getBroadcast(c, 903, new Intent(c, EventsWidget.class).setAction(ACTION_TICK),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        am.cancel(pi);
        if (!any) return;
        long now = System.currentTimeMillis();
        long next = dayStart(now) + 86400000L + 1000;   // północ: zmiana „Jutro” → „Dziś”
        JSONArray items = items(c);
        for (int i = 0; i < items.length(); i++) {
            JSONObject e = items.optJSONObject(i);
            if (e == null) continue;
            long s = e.optLong("start"), en = e.optLong("end");
            if (en <= now) continue;
            next = Math.min(next, en + 1000);
            if (s > now) {
                next = Math.min(next, s + 1000);
                if (!e.optBoolean("allDay")) {
                    long d = s - now;
                    if (d < 6 * 3600000L) next = Math.min(next, (now / 60000 + 1) * 60000 + 500);
                    else if (d < 86400000L) next = Math.min(next, now + 5 * 60000L);
                    else next = Math.min(next, s - 86400000L + 1000);
                }
            }
        }
        am.setWindow(AlarmManager.RTC, Math.max(next, now + 30000), 30000, pi);
    }
}
