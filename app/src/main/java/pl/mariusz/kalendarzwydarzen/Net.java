package pl.mariusz.kalendarzwydarzen;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.webkit.WebView;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Wspólne pobieranie dla apki i synchronizacji w tle.
 * Treść odpowiedzi NIE jest wklejana do JavaScriptu (duże JSON-y ESPN potrafiły zabić renderer WebView):
 * strona dostaje tylko sygnał window.onHttp(id, status) i odbiera treść przez Android.body(id).
 */
final class Net {
    private static final ExecutorService POOL = Executors.newFixedThreadPool(6);
    /** Twardy limit na całe zapytanie: setReadTimeout liczy się na każdy odczyt, więc wolno sączący się
     *  serwer potrafił blokować wątek bez końca, a po zajęciu wszystkich wątków stawało całe pobieranie. */
    private static final java.util.concurrent.ScheduledExecutorService WATCHDOG =
            Executors.newSingleThreadScheduledExecutor();
    private static final long HARD_LIMIT_MS = 25000;
    private static final int MAX_BYTES = 12 * 1024 * 1024;
    private static final ConcurrentHashMap<Integer, String> BODIES = new ConcurrentHashMap<>();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private Net() { }

    static void get(final WebView web, final int id, final String url) {
        POOL.execute(() -> {
            int code;
            String body;
            HttpURLConnection c = null;
            java.util.concurrent.ScheduledFuture<?> guard = null;
            try {
                c = (HttpURLConnection) new URL(url).openConnection();
                final HttpURLConnection conn = c;
                guard = WATCHDOG.schedule(() -> { try { conn.disconnect(); } catch (Throwable ignored) { } },
                        HARD_LIMIT_MS, java.util.concurrent.TimeUnit.MILLISECONDS);
                c.setConnectTimeout(10000);
                c.setReadTimeout(15000);
                c.setInstanceFollowRedirects(true);
                c.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android) KalendarzWydarzen/0.1");
                c.setRequestProperty("Accept", "application/json, text/calendar, text/html, */*");
                code = c.getResponseCode();
                InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream();
                ByteArrayOutputStream bo = new ByteArrayOutputStream();
                if (in != null) {
                    byte[] buf = new byte[16384];
                    int n;
                    while ((n = in.read(buf)) > 0) {
                        bo.write(buf, 0, n);
                        if (bo.size() > MAX_BYTES) throw new java.io.IOException("odpowiedź za duża");
                    }
                    in.close();
                }
                body = bo.toString(StandardCharsets.UTF_8.name());
            } catch (Throwable e) {
                code = 0;
                body = String.valueOf(e.getMessage());
            } finally {
                if (guard != null) guard.cancel(false);
                if (c != null) c.disconnect();
            }
            BODIES.put(id, body);
            final String js = "window.onHttp&&window.onHttp(" + id + "," + code + ")";
            MAIN.post(() -> { try { web.evaluateJavascript(js, null); } catch (Throwable ignored) { } });
        });
    }

    /** Odbiór treści (jednorazowo). */
    static String take(int id) {
        String b = BODIES.remove(id);
        return b == null ? "" : b;
    }

    /** Zapis ostatniego błędu aplikacji — apka pokaże go po ponownym uruchomieniu. */
    static void installCrashLog(final Context app) {
        final Thread.UncaughtExceptionHandler prev = Thread.getDefaultUncaughtExceptionHandler();
        if (prev instanceof Logger) return;
        Thread.setDefaultUncaughtExceptionHandler(new Logger(app, prev));
    }

    static void note(Context c, String what) {
        Alarms.prefs(c).edit().putString("crash", what + "\n" + new java.util.Date()).commit();
    }

    private static final class Logger implements Thread.UncaughtExceptionHandler {
        private final Context app;
        private final Thread.UncaughtExceptionHandler prev;
        Logger(Context app, Thread.UncaughtExceptionHandler prev) { this.app = app.getApplicationContext(); this.prev = prev; }
        @Override
        public void uncaughtException(Thread t, Throwable e) {
            try {
                StringWriter sw = new StringWriter();
                e.printStackTrace(new PrintWriter(sw));
                String s = sw.toString();
                String txt = "[" + t.getName() + "] " + (s.length() > 3000 ? s.substring(0, 3000) : s);
                note(app, txt);
                // Pokaż błąd od razu w powiadomieniu — widać go nawet gdy apka nie da się otworzyć
                Alarms.notify(app, 199, "⚠ Błąd apki — zrób zrzut ekranu", txt.length() > 1500 ? txt.substring(0, 1500) : txt);
            } catch (Throwable ignored) { }
            if (prev != null) prev.uncaughtException(t, e);
        }
    }
}
