package pl.maciek.chlodnik;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import pl.maciek.chlodnik.core.Detective;

/** Wejście dla testów na emulatorze. Nie ma go w wersji dla użytkownika. */
public class TestReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context x, Intent i) {
        Context c = x.getApplicationContext();
        PendingResult r = goAsync();
        // Osobny wątek, bo niektóre polecenia czekają na Link.WORK.
        new Thread(() -> {
            String out;
            try { out = run(c, i); } catch (Throwable e) { out = "BLAD " + android.util.Log.getStackTraceString(e); }
            r.setResultData(out);
            r.finish();
        }).start();
    }

    private static String work(java.util.concurrent.Callable<String> j) throws Exception { return Link.WORK.submit(j).get(50, TimeUnit.SECONDS); }

    private static String run(Context c, Intent i) throws Exception {
        String co = i.getStringExtra("co"), id = i.getStringExtra("id");
        Unit u = id == null ? null : Units.get(id);
        switch (co) {
            case "lacze": // moduł uruchomiony ręcznie z powłoki, bez parowania
                c.getSharedPreferences("link", 0).edit().putInt("port", i.getIntExtra("port", 0)).putString("key", i.getStringExtra("klucz")).putBoolean("paired", true).commit();
                return "ready=" + Link.ping(c);
            case "straznik":
                Engine.prefs(c).edit().putBoolean("watch", true).commit();
                WatchService.start(c);
                return "ok";
            case "paruj": PairService.start(c); return "ok";
            case "przebieg": return work(() -> { Prevent.now(); Prevent.watch(c); return "ok"; }); // jeden pełny obieg strażnika
            case "look": return work(() -> { u.look(c, i.getBooleanExtra("ekran", true), android.os.SystemClock.elapsedRealtime()); return "ok"; });
            case "screen": u.screen(c, i.getBooleanExtra("ekran", true)); return "ok";
            case "apply": return "" + Prevent.apply(c, id) + " " + Prevent.message(c, id);
            case "undo": return "" + Prevent.undo(c, id) + " " + Prevent.message(c, id);
            case "wylacz": Off.run(c); return "ok";
            case "restore": return "" + u.restore(c);
            case "state": {
                for (Prevent.Rule r : Prevent.rules(c)) if (r.id.equals(id)) return r.state + "|" + r.detail + "|" + r.refusal + "|" + r.ours;
                return "nie ma zasady";
            }
            case "act": u.act(c, i.getStringExtra("akcja"), i); return "ok";
            case "report": {
                List<String> l = new ArrayList<>(u.report(c));
                for (String[] d : u.data(c)) l.add("DANE " + d[0] + "=" + d[1]);
                return String.join("\n", l);
            }
            case "tips": {
                List<String> l = new ArrayList<>();
                for (Unit.Tip t : u == null ? Units.tips(c) : u.tips(c)) l.add(t.id + "|" + t.title + "|" + t.why + "|" + t.button + "|" + (t.open == null ? t.act : "ekran " + t.open.getAction()));
                return String.join("\n", l);
            }
            case "wpis": { // sztuczny wiersz czarnej skrzynki: aplikacja na ekranie, zużycie "pakiet=procent,pakiet=procent", minut temu
                Detective.Row r = new Detective.Row();
                r.t = System.currentTimeMillis() - (long) (i.getFloatExtra("temu", 0) * 60_000L);
                r.temp = i.getFloatExtra("temp", 35); r.screen = i.getBooleanExtra("ekran", true); r.app = i.hasExtra("app") ? i.getStringExtra("app") : "";
                r.level = 60; r.net = i.hasExtra("siec") ? i.getStringExtra("siec") : "Wi-Fi"; r.mobile = i.hasExtra("siec"); r.signal = i.getIntExtra("zasieg", -1);
                for (String s : String.valueOf(i.getStringExtra("cpu")).split(",")) if (s.contains("=")) r.cpu.put(s.split("=")[0], Double.parseDouble(s.split("=")[1]));
                BlackBox.keep(r);
                try (java.io.FileOutputStream o = new java.io.FileOutputStream(new java.io.File(c.getFilesDir(), "zapis.csv"), true)) { o.write((r.line() + "\n").getBytes("UTF-8")); }
                return r.line();
            }
            case "pamiec": { // plik, klucz, typ (s, i, l, b, usun), wartość; bez wartości odczyt
                SharedPreferences p = c.getSharedPreferences(i.getStringExtra("plik"), 0);
                String k = i.getStringExtra("klucz"), v = i.getStringExtra("wartosc"), t = i.hasExtra("typ") ? i.getStringExtra("typ") : "s";
                if (k == null) return "" + p.getAll();
                if (t.equals("usun")) p.edit().remove(k).commit();
                else if (v != null) switch (t) {
                    case "i": p.edit().putInt(k, Integer.parseInt(v)).commit(); break;
                    case "l": p.edit().putLong(k, Long.parseLong(v)).commit(); break;
                    case "b": p.edit().putBoolean(k, Boolean.parseBoolean(v)).commit(); break;
                    default: p.edit().putString(k, v).commit();
                }
                return "" + p.getAll().get(k);
            }
            case "gra": {
                String g = i.getStringExtra("gra");
                if (g.equals("stop")) c.startService(new Intent(c, RecordService.class).putExtra("stop", true)); else RecordService.start(c, g);
                return "ok";
            }
            case "modul": return Link.call(c, 40_000, i.getStringExtra("polecenie").split("\\|", -1));
            case "chwilowe": return "" + Temp.set(c, i.getStringExtra("klucz"), i.getStringExtra("wartosc")); // cofa "cofnij"
            case "ustawienie": return "" + android.provider.Settings.Global.getString(c.getContentResolver(), i.getStringExtra("klucz")); // tak jak widzi je apka
            case "cofnij": return "" + Temp.all(c);
            case "chlodzenie": { // początek i koniec, tak jak przycisk „Schłodź teraz"
                java.util.concurrent.CountDownLatch l = new java.util.concurrent.CountDownLatch(1);
                if (i.getBooleanExtra("wlacz", true)) Cool.start(c, l::countDown); else Cool.stop(c, l::countDown);
                return l.await(50, TimeUnit.SECONDS) + " " + Cool.steps(c);
            }
            case "debugowanie": // jak w połowie łączenia: apka włączyła debugowanie bezprzewodowe i ma je zaraz wyłączyć
                c.getSharedPreferences("link", 0).edit().putBoolean("wlaczone", true).commit();
                android.provider.Settings.Global.putInt(c.getContentResolver(), "adb_wifi_enabled", 1);
                return "ok";
            case "koniec_gry": c.startService(new Intent(c, RecordService.class).putExtra("stop", true)); return "ok";
            case "raport": // trwa do minuty, wynik czeka w pliku files/raport.txt
                Reporter.make(c, r -> { });
                return "ok";
            default: return "nie znam: " + co;
        }
    }
}
