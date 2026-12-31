package pl.maciek.chlodnik;

import android.app.Notification;
import android.app.NotificationManager;
import android.content.Context;

import java.util.ArrayList;
import java.util.List;

import pl.maciek.chlodnik.core.Detective;
import pl.maciek.chlodnik.core.Silent;

/** Łatka na cały telefon: apki i strony dostają prośbę o brak ozdobnego ruchu, a niewidoczny TikTok nie pracuje przy włączonym ekranie. */
final class Whole extends Unit {
    private static final String MOVE = "animator_duration_scale";

    Whole() { super("calosc", "Łatka na cały telefon", "Zatrzymuje ozdobne animacje we wszystkich apkach i na stronach. TikToka, którego nie widać ani nie słychać, a mocno pracuje, wyłącza po kilku minutach.", false, true); }

    @Override void state(Context c, Prevent.Rule r, boolean ready) {
        r.state = on(c) ? Prevent.State.ON : Prevent.State.OFF;
        if (on(c) && !Temp.active(c, MOVE)) r.detail = ready ? "Włączy się za chwilę." : "Czeka na pełny dostęp.";
    }

    @Override boolean apply(Context c) throws Exception {
        super.apply(c);
        if (RecordService.running || Temp.set(c, MOVE, "0")) return true;
        super.undo(c);
        return Prevent.fail(c, id, "Telefon nie przyjął zmiany. Włącz pełny dostęp i spróbuj jeszcze raz.");
    }

    @Override boolean restore(Context c) { return Temp.back(c, MOVE); }

    @Override void look(Context c, boolean screen, long now) throws Exception {
        if (!Temp.active(c, MOVE)) Temp.set(c, MOVE, "0"); // start usługi i gra cofają zmiany na chwilę
        if (!screen || !Link.ready) return;
        List<Detective.Row> l = BlackBox.recent();
        if (l.size() < 3) return;
        l = l.subList(l.size() - 3, l.size());
        for (String pkg : new ArrayList<>(l.get(2).cpu.keySet())) {
            if (!Feeds.feed(c, pkg)) continue;
            boolean hot = System.currentTimeMillis() - l.get(0).t < 10 * 60_000L;
            for (Detective.Row r : l) hot &= r.screen && r.app != null && !r.app.isEmpty() && !r.app.equals(pkg) && r.cpu.getOrDefault(pkg, 0.0) >= 60;
            if (!hot || pkg.equals(Usage.foreground(c)) || Silent.playing(Link.call(c, 8000, "raport", "dzwiek")).contains(pkg) || !Feeds.stop(c, pkg, false).startsWith("ok")) continue;
            String name = Engine.label(c, pkg), text = "Pracowała niewidoczna: " + Math.round(l.get(2).cpu.get(pkg)) + "% rdzenia. Otwórz ją, gdy chcesz wrócić.";
            Engine.log(c, name + ": zatrzymana przez łatkę, niewidoczna brała " + Math.round(l.get(2).cpu.get(pkg)) + "%");
            p(c).edit().putInt("calosc_ile", p(c).getInt("calosc_ile", 0) + 1).commit();
            c.getSystemService(NotificationManager.class).notify(26, new Notification.Builder(c, "watch").setSmallIcon(R.drawable.ic_stat).setGroup("calosc").setAutoCancel(true)
                    .setContentTitle("Zatrzymałem: " + name).setContentText(text).setStyle(new Notification.BigTextStyle().bigText(text)).build());
        }
    }

    @Override List<String> report(Context c) {
        List<String> l = new ArrayList<>();
        if (on(c)) l.add("włączona, animacje " + (Temp.active(c, MOVE) ? "zatrzymane" : "jeszcze działają") + ", zatrzymane niewidoczne apki: " + p(c).getInt("calosc_ile", 0));
        return l;
    }
}
