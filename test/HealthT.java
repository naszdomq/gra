import pl.maciek.chlodnik.core.*;
import java.time.ZoneId;
import java.util.*;

public class HealthT {
  static int bad = 0;
  static void ok(boolean b, String m) { System.out.println((b ? "OK   " : "FAIL ") + m); if (!b) bad++; }
  static void eq(double a, double b, String m) { ok(Math.abs(a - b) < 1e-3 || Double.isNaN(a) && Double.isNaN(b), m + " = " + a + " (ma być " + b + ")"); }
  static final long M = 60_000;
  static final ZoneId Z = ZoneId.of("Europe/Warsaw");
  static Health.V v(Health.In i, String id) { return Health.judge(i).stream().filter(c -> c.id.equals(id)).findFirst().get().v; }
  static Detective.Row row(long min, double t, boolean screen, boolean plug, String app) {
    var r = new Detective.Row(); r.t = min * M; r.temp = t; r.screen = screen; r.charging = plug; r.app = app; return r;
  }

  static final String BAT = "9,0,i,vers,36\n9,h,5,Bl=88\n9,0,l,bt,0," + 300 * M + "," + 200 * M + "," + 330 * M + "," + 215 * M + ",1766900000000," + 200 * M + "," + 50 * M + ",5400,4391000,4400000,0\n"
      + "9,0,l,m," + 100 * M + ",0,0,1," + 60 * M + ",0,1,0,14,1,3," + 70 * M + ",2\n9,0,l,dc,26,27,22,4,1390,212\n"
      + "9,0,l,sgt," + 10 * M + "," + 30 * M + "," + 40 * M + "," + 10 * M + "," + 10 * M + "\n9,0,l,dct," + "0,".repeat(13) + 60 * M + ",0,0,0,0,0," + 20 * M + "," + 20 * M + ",0,0\n"
      + "9,0,l,kwl,\"a,b\"," + 31 * M + ",4021,0,900\n9,0,l,kwl,\"krotka\",10,1,0,0\n9,0,l,wr,\"214 qcom,glink\",1000,931\n"
      + "9,10222,l,wl,*sync*/com.fb.provider/com.fb.login/jan.kowalski@example.com,0,f,0,0,0,0," + 31 * M + ",p,55,0,900," + 31 * M + "," + 30 * M + ",bp,50,0,900," + 30 * M + ",0,w,0,0,0,0\n"
      + "9,10222,l,wl,a,7,p,3,b,0,f,0,0,0,0," + 9 * M + ",p,5,0,0,0,0,w,0,0,0,0\n"
      + "9,10222,l,wua,*walarm*:x,64\n9,10222,l,wua,*walarm*:y,6\n9,10222,l,jb,\"com.fb/.Job\"," + 16 * M + ",31," + 15 * M + ",30\n";

  public static void main(String[] x) {
    // --- oceny ---
    var e = new Health.In();
    for (var c : Health.judge(e)) if (!Set.of("access", "guard", "patch").contains(c.id)) ok(c.v == Health.V.BRAK, "bez pomiaru: " + c.line());
    var i = new Health.In();
    i.temp = 38; ok(v(i, "temp") == Health.V.UWAGA, "38 to już uwaga"); i.temp = 37.9; ok(v(i, "temp") == Health.V.OK, "37,9 dobrze"); i.temp = 42; ok(v(i, "temp") == Health.V.ZLE, "42 źle");
    ok(Health.judge(i).get(0).id.equals("temp"), "złe na początku");
    i.offRate = 9; i.offHours = 0.4; ok(v(i, "offdrain") == Health.V.BRAK, "spadek z 0,4 h niczego nie dowodzi"); i.offHours = 2; ok(v(i, "offdrain") == Health.V.ZLE, "spadek 9%/h");
    i.onWatts = 9; i.onCount = 4; ok(v(i, "onwatts") == Health.V.BRAK, "4 wpisy to za mało");
    i.health = 2; i.cycles = 300; i.capacity = 2700; ok(v(i, "battery") == Health.V.OK, "połowa pojemności to pewnie jedno ogniwo, nie awaria");
    i.capacity = 3500; ok(v(i, "battery") == Health.V.ZLE, "65% pojemności"); i.capacity = 5000; i.cycles = 1170; ok(v(i, "battery") == Health.V.UWAGA, "1170 cykli");
    i.netKnown = i.mobile = true; ok(v(i, "radio") == Health.V.BRAK, "zasięg nieznany"); i.signal = 1; ok(v(i, "radio") == Health.V.ZLE, "zasięg 1/4"); i.signal = 4; i.weak = 0.5; ok(v(i, "radio") == Health.V.UWAGA, "teraz dobrze, ale często słabo");
    i.powerKnown = i.charging = true; i.temp = 30; ok(v(i, "charge") == Health.V.OK, "chłodny kabel"); i.wireless = true; ok(v(i, "charge") == Health.V.UWAGA, "indukcja");
    i.patched = true; ok(v(i, "patch") == Health.V.BRAK, "łatka, stan nieznany"); i.patchKept = 0; ok(v(i, "patch") == Health.V.UWAGA, "łatka bez żadnej apki"); i.patchKept = 3; ok(v(i, "patch") == Health.V.OK, "łatka trzyma"); i.patchError = "x"; ok(v(i, "patch") == Health.V.ZLE, "łatka z błędem");
    i.rules = new int[]{2, 0, 0, 1, 1, 0}; ok(v(i, "rules") == Health.V.OK, "zasady działają"); i.rules[1] = 1; ok(v(i, "rules") == Health.V.UWAGA, "zasada nie weszła"); i.rules = new int[2]; ok(v(i, "rules") == Health.V.BRAK, "zła tablica zasad");
    i.hot = 0; i.hours = 0.2; ok(v(i, "hot") == Health.V.BRAK, "zero nagrzań z 12 minut to brak danych"); i.hours = 40; ok(v(i, "hot") == Health.V.OK, "zero nagrzań z 40 h");
    ok(Health.n(-0.04).equals("0") && Health.n(-0.11).equals("-0,1") && Health.n(3.05e0).startsWith("3") && Health.n(Double.NaN).equals("brak"), "liczby po polsku");

    // --- statystyki ---
    var b = Health.batt(BAT);
    eq(b.hours, 5, "godziny"); eq(b.awake, 0.25, "czuwanie"); eq(b.offPct, 4, "bez ekranu"); eq(b.radioMin, 60, "radio"); eq(b.weak, 0.4, "słaby zasięg"); eq(b.lte, 0.8, "lte"); eq(b.nr, 0.2, "5G"); eq(b.learned, 4400, "pojemność z uAh"); eq(b.dozeMin, 70, "głęboki sen");
    ok(b.wake.size() == 2 && b.wake.get(0).value == 30 && b.wake.get(0).name.equals("*sync*/com.fb.provider"), "blokada w tle, bez konta: " + b.wake.get(0).name);
    ok(b.wake.get(1).name.equals("a,7,p,3,b") && b.wake.get(1).value == 9, "nazwa z przecinkami");
    ok(b.kernel.size() == 1 && b.kernel.get(0).name.equals("a,b") && b.reasons.get(0).value == 931 && b.reasons.get(0).name.equals("214 qcom,glink"), "jądro i wybudzenia");
    ok(b.alarms.get(0).value == 70 && b.jobs.get(0).value == 16 && !b.torn, "budziki i zadania");
    ok(Health.batt(BAT.replace("\n", "\r\n") + "*** SERVICE 'batterystats' DUMP TIMEOUT (20000ms) EXPIRED ***").torn, "ucięty zrzut widać");
    for (String s : new String[]{null, "", "\n", "9,0,l,", "9,0,l,bt", "9,0,l,bt,,,,", "9,0,l,bt,0,-5,1", "9,0,l,dct,1,2", "9,0,l,sgt,x", "9,0,l,kwl,\"", "9,0,l,kwl,\"a\"", "9,0,l,wr,\"a\",1", "9,1,l,wua,", "9,1,l,wua,x", "9,1,l,jb,\"\",", "9,99999999999,l,cpu,1", "Can't find service"}) {
      var q = Health.batt(s); ok(Double.isNaN(q.hours) && Double.isNaN(q.awake) && Double.isNaN(q.weak) && q.wake.isEmpty() && q.alarms.isEmpty() && q.kernel.isEmpty(), "nic z: " + (s == null ? null : s.trim()));
    }
    var u = Health.split("x\n  Estimated power use (mAh):\n    Global\n      screen: 402\n  UID u0a240: 512 fg: 508 (48m 2s 100ms) bg: 1.2 (3m) cached: 0.4 (1h)\n   screen=1\n  UID 1000: 96.2\n  UID u0a5: . fg: 1\n  UID u0a: 5\n");
    ok(u.size() == 2 && u.get(10240)[1] == 508 && u.get(10240)[2] == 1.2 && u.get(10240)[3] == 0 && u.get(10240)[4] == 0.4 && Double.isNaN(u.get(1000)[1]), "podział zużycia na ekran i tło");
    ok(Health.split(null).isEmpty() && Health.split("UID 1000: 5").isEmpty(), "brak raportu zużycia");

    // --- sieć, czujniki, listy ---
    String tel = "mServiceState={mCellIdentity=CellIdentityLte:{ mCi=123456 } getRilDataRadioTechnology=14(LTE)} mLte=CellSignalStrengthLte: rssi=-71 rsrp=-104 mTelephonyDisplayInfo=TelephonyDisplayInfo {network=%s, overrideNetwork=%s}\nlocal logs:\n nrState=CONNECTED TelephonyDisplayInfo {network=NR, overrideNetwork=NONE}";
    ok(Health.radio(String.format(tel, "LTE", "NONE")).net.equals("LTE") && Health.radio(String.format(tel, "LTE", "NONE")).dbm == -104, "LTE, historia nie myli");
    ok(Health.radio(String.format(tel, "LTE", "NR_NSA")).net.equals("5G z LTE") && Health.radio(String.format(tel, "NR", "NONE")).net.equals("5G") && Health.radio(String.format(tel, "UNKNOWN", "NONE")).net.equals("LTE"), "5G i nieznana");
    ok(Health.radio(null).net.isEmpty() && Health.radio("").net.isEmpty() && Health.radio("śmieci").dbm == 0, "sieć: brak danych");
    var k = Health.buckets("com.a.b: 45\n  com.c.d:10  \nzla linia\ncom.e: x\n: 5\n"); ok(k.size() == 2 && k.get("com.a.b") == 45 && k.get("com.c.d") == 10 && Health.buckets(null).isEmpty(), "kubełki " + k);
    ok(Health.packages("system,com.g.ms,1\nuser,pl.a.b,10\nuser,\ncom.x.y\nNo operations.\nError: brak").equals(List.of("pl.a.b", "com.x.y")), "listy pakietów");
    double[] min = new double[1];
    var ci = Health.cpuinfo("CPU usage from 412000ms to 112000ms ago (a to b):\n  9.2% 933/surfaceflinger: 5% user\n  18% 1622/system_server: 11% user + 6.8% kernel\n +0% 9/kworker/u16:4: 0% user\n6.1% TOTAL: 3%\n", min);
    ok(ci.size() == 3 && ci.get(0).name.equals("system_server") && ci.get(2).name.equals("[kworker]") && min[0] == 5, "procesor z ostatnich minut");
    ok(Health.cpuinfo("", min).isEmpty() && Double.isNaN(min[0]), "procesor: pusto");
    String th = "IsStatusOverride: true\nThermal Status: 2\nCurrent temperatures from HAL:\n Temperature{mValue=46.3, mType=0, mName=c, mStatus=0}\n Temperature{mValue=33.4, mType=3, mName=s, mStatus=0}\nCurrent cooling devices from HAL:\n CoolingDevice{mValue=3, mType=2, mName=cpu0}\n CoolingDevice{mValue=0, mType=2, mName=cpu1}\n";
    ok(Health.sensors(th).equals("procesor 46,3°, obudowa 33,4°; stan cieplny Androida 2 z 6 (ustawiony sztucznie, nieprawdziwy); hamulce: cpu0=3"), Health.sensors(th));
    ok(Health.sensors("").isEmpty() && Health.sensors(null).isEmpty(), "czujniki: brak");
    ok(Health.thread("[kworker/u16:3-events]").equals("[kworker]") && Health.thread("[irq/214-qcom]").equals("[irq-qcom]") | Health.thread("[irq/214-qcom]").startsWith("[irq") && Health.thread("/system/bin/surfaceflinger").equals("surfaceflinger")
        && Health.thread("com.a:s0:org.x:4").equals("com.a:s0") && Health.thread(":").equals(":"), "nazwy procesów");

    // --- czarna skrzynka ---
    var r = new ArrayList<Detective.Row>();
    for (int m = 0; m < 60; m += 2) r.add(row(m, 33, false, false, ""));
    for (int m = 60; m < 120; m += 2) { var q = row(m, Math.min(41, 34 + (m - 60) * 0.25), true, true, "com.gra"); q.mobile = true; q.signal = 1; q.net = "LTE"; q.watts = 6; q.cpu.put("com.gra", 150.0); r.add(q); }
    for (int m = 120; m < 200; m += 2) r.add(row(m, 33, false, false, ""));
    var h = Health.hot(r, 0);
    ok(h.size() == 1 && h.get(0).peak == 41 && h.get(0).app.equals("com.gra 100%") && h.get(0).net.equals("LTE 100%") && h.get(0).cpu.equals("com.gra 150%") && h.get(0).signal == 1 && h.get(0).charging == 1 && Double.isNaN(h.get(0).watts), Health.line(h.get(0), Z));
    ok(Health.hot(r, 150 * M).isEmpty() && Health.hot(new ArrayList<>(), 0).isEmpty(), "bez nagrzań");
    var one = List.of(row(5, 40, true, false, "")); ok(Health.hot(one, 0).size() == 1 && Health.line(Health.hot(one, 0).get(0), Z).contains("brak danych"), "jeden samotny wpis");
    r.get(35).temp = Double.NaN; ok(Health.hot(r, 0).size() >= 1 && !Health.tempLines(r, 200 * M, 48, Z).isEmpty(), "uszkodzona temperatura nie przerywa");
    var tl = Health.tempLines(List.of(row(0, 30, false, false, ""), row(65, 39.6, true, true, "")), 100 * M, 48, ZoneId.of("UTC"));
    ok(tl.size() == 1 && tl.get(0).equals("1.01 00:00 | 30 . 40+ ."), "linia temperatury: " + tl);
    ok(Health.tempLines(r, 200 * M, 0, Z).size() <= 1 && Health.tempLines(new ArrayList<>(), 5, 48, Z).isEmpty(), "linia: pusto");
    var d = new ArrayList<Detective.Row>(); int[] lv = {80, 79, 78, 90, -1, 70}; for (int n = 0; n < 6; n++) { var q = row(n * 60L, 30, false, false, ""); q.level = lv[n]; d.add(q); }
    eq(Health.offDrain(d, 0)[0], 1, "spadek z zapisu, bez skoków i braków"); eq(Health.offDrain(d, 0)[1], 2, "godziny spadku"); ok(Double.isNaN(Health.offDrain(new ArrayList<>(), 0)[0]), "spadek: brak danych");
    var n1 = row(7, 36.5, true, true, "com.a"); n1.net = "5G z LTE"; n1.level = 64; n1.cpu.put("x;y=z", 12.0);
    var p1 = Detective.Row.parse(n1.line()); ok(p1.net.equals("5G z LTE") && p1.level == 64 && p1.cpu.size() == 1, "nowy wpis: " + n1.line());
    var p0 = Detective.Row.parse("1766900000;33.10;1.50;0.00;1001;3;16;com.a;com.b=12,"); ok(p0 != null && p0.net.isEmpty() && p0.level == -1 && p0.cpu.get("com.b") == 12, "stary wpis nadal czytelny");

    var w0 = Map.of("t", "1798466038", "stats_h", "17.74", "wake_min_h", "33.35", "off_h", "12.6", "off_pct", "35");
    var w1 = Map.of("t", "1798470189", "stats_h", "18.77", "wake_min_h", "31.51", "wake_pkg", "com.facebook.katana", "off_h", "12.8", "off_pct", "37");
    ok(Health.since(w0, w1).contains("com.facebook.katana: +0 min") && Health.since(w0, w1).contains("ubyło 2%"), "od poprzedniego: " + Health.since(w0, w1));
    ok(Health.since(w1, w0).isEmpty() && Health.since(new HashMap<>(), w1).isEmpty() && Health.since(w0, Map.of("t", "1798470189", "stats_h", "90")).isEmpty(), "od poprzedniego: brak podstaw");
    var k1 = new Detective.Row(); k1.t = 1798470000000L; k1.temp = 32; k1.skin = 39.7; k1.screen = true; k1.app = "a.b"; k1.cpu.put("com.tt", 85.0);
    var k2 = Detective.Row.parse(k1.line()); ok(k2.skin == 39.7 && Double.isNaN(Detective.Row.parse(k1.line().substring(0, k1.line().lastIndexOf(';'))).skin), "obudowa w zapisie " + k1.line());
    var k3 = new Detective.Row(); k3.t = k1.t + 60_000; k3.temp = 32; k3.skin = 39.5;
    ok(Health.skin(List.of(k3, k2), 0, java.time.ZoneId.of("Europe/Warsaw")).size() == 2 && Health.skin(List.of(k2), 0, java.time.ZoneId.of("Europe/Warsaw")).get(1).contains("com.tt 85%") && Health.skin(List.of(), 0, java.time.ZoneId.of("UTC")).isEmpty(), "najcieplejsza obudowa");

    var hid = Health.hidden("#dostepnosc\ncom.filtr/com.filtr.Usluga:com.b/.C\n#okna\n  Window #1 Window{a1 u0 StatusBar}:\n    mAttrs={(0,0)(fillx80) ty=STATUS_BAR}\n    isVisible=true\n"
            + "  Window #2 Window{b2 u0 com.filtr}:\n    mAttrs={(0,0)(fillxfill) sim={adjust=pan} ty=APPLICATION_OVERLAY fmt=TRANSLUCENT}\n    isOnScreen=true\n    isVisible=true\n  Window #3 Window{c3 u0 com.ukryta}:\n    mAttrs={ty=APPLICATION_OVERLAY}\n    isVisible=false\n"
            + "#okienka\n* Task{1f #9 type=standard A=10235:com.zhiliaoapp.musically U=0 visible=true mode=pinned translucent=false sz=1}\n#czujniki\n com.x.L | WakeLockRefCount 0 | uid 10135 | cache\n acc 0x1 | status: active | x\n gyro 0x2 | status: active | x\n"
            + "#bluetooth\n com.huawei.health (Registered)\n  LE scans (started/stopped) : 12 / 11\n com.b (Registered)\n  LE scans : 0 / 0\n#skladanie\n  5 | DEVICE |\n  1 | CLIENT |\n", uu -> "app" + uu);
    for (String hh : hid) System.out.println("     " + hh);
    ok(hid.get(0).endsWith("com.b, com.filtr") && hid.get(1).endsWith(": com.filtr (cały ekran)") && hid.get(2).contains("musically obraz w obrazie") && hid.get(3).endsWith("app10135 2") && hid.get(4).endsWith("com.huawei.health 12") && hid.get(5).contains("1 CLIENT"), "ukryte obciążenie");
    ok(Health.hidden("", uu -> "").isEmpty() && Health.hidden(null, uu -> "").isEmpty() && Health.hidden("#okna\n", uu -> "").size() == 6, "ukryte: brak danych");
    ok(Health.threads("  50.0 stary\n  1.0 x\n  12.3 InputDispatcher\n   0.0 cichy\n").equals("Co robi system_server (wątki): InputDispatcher 12.3%") && Health.threads("").isEmpty(), "wątki systemu");

    ok(Health.thread("  50.0 osense.compress\n  1.0 x\n  17.3 osense.compress\n   0.0 cichy\n", "osense.compress") == 17.3 && Health.thread(" 1.0 a\n 1.0 b\n", "osense.compress") == 0 && Double.isNaN(Health.thread("", "x")), "wątek osense");
    ok(Health.hidden("#pamiec\nMemTotal:  24000 kB\n[sys.nandswap]: [true]\n#okna\n", uu -> "").get(6).contains("MemTotal: 24000 kB, [sys.nandswap]: [true]"), "pamięć dodatkowa");

    // --- dziennik łatki ---
    var log = new StringBuilder("zla linia\n||\ncom.x|ODMOWA|telefon zostawił 10\n"); for (int n = 0; n < 60; n++) log.append("com.a" + n + "|SKIP|nieużywana od " + n + " dni\n");
    var w = Health.why(log.toString(), 25); ok(w.get(0).contains("61") && w.get(1).contains("60 x SKIP: nieużywana od N dni") && w.indexOf("Apki, które zużyły najwięcej, i co z nimi zrobiłem:") == 3 && w.get(4).contains("com.x | ODMOWA") && w.size() < 42, "powody łatki " + w.subList(0, 5));
    ok(Health.why("a.b|zwolniona|x\na.c|odmowa|y\na.d|chroniona|\na.e|odmowa|z", 25).get(12).contains("a.c | odmowa"), "odmowy na początku " + Health.why("a.b|zwolniona|x\na.c|odmowa|y\na.d|chroniona|\na.e|odmowa|z", 25));
    ok(Health.why(null, 25).isEmpty() && Health.why("", 25).isEmpty(), "powody: pusto");

    // --- prywatność i długość ---
    String dirty = "jan.k@gmail.com +48 600 700 800; +48600700800; 600-700-800 356789012345678 192.168.1.12 aa:bb:cc:dd:ee:ff fe80::1ff:fe23:4567:890a 2001:db8:85a3:0:0:8a2e:370:7334";
    ok(Health.clean(dirty).replaceAll("\\[ukryte\\]|;", "").isBlank(), "zakryte: " + Health.clean(dirty));
    String fine = "28.12 18:20, 45 min, 37,1° → 40,5° com.a.b2 31 32 33+ 34 17.0.2.300"; ok(Health.clean(fine).equals(fine), "zwykły tekst bez zmian");
    var data = new LinkedHashMap<String, String>(); data.put("temp", "31.2"); data.put("net", "5G z LTE"); data.put("bgcpu", ""); data.put("notok", "a:ZLE");
    for (int size : new int[]{0, 5, 400}) {
      var all = new ArrayList<Health.Section>(); var s0 = new Health.Section("PIERWSZA", 0, 99); all.add(s0); s0.add("zostaje");
      for (int n = 1; n < 5; n++) { var s = new Health.Section("S" + n, n, 3); for (int m = 0; m < size; m++) s.add("wiersz " + m + " " + "x".repeat(600)); all.add(s); }
      String t = Health.compose("nagłówek\n", all, data);
      ok(t.length() <= Health.HARD && t.contains("zostaje") && Health.data(t).get("temp").equals("31.2") && Health.data(t).get("net").equals("5G_z_LTE") && (size == 0) != t.contains("S1"), "długość przy " + size + ": " + t.length());
      if (size == 5) ok(t.contains("== S4 ==") && t.contains("ucięte"), "zwięzłość ucina, ale sekcja zostaje");
    }
    var many = new ArrayList<Health.Section>(); var huge = new Health.Section("X", 0, 9999); for (int m = 0; m < 5000; m++) huge.add("w" + m); many.add(huge);
    var big = new LinkedHashMap<String, String>(); for (int m = 0; m < 3000; m++) big.put("k" + m, "1"); big.put("dluga", "y".repeat(5000));
    ok(Health.compose("h".repeat(50_000), many, big).length() <= Health.HARD, "twardy limit przy absurdalnych danych");
    ok(Health.data(null).isEmpty() && Health.data("").isEmpty() && Health.data("== DANE ==\n=\nx\n").isEmpty(), "blok danych: śmieci");
    var c = Health.compare(Map.of("temp", "33.1", "bgcpu", "121", "notok", "bgcpu:ZLE,patch:UWAGA"), Map.of("temp", "28.4", "bgcpu", "", "notok", "patch:UWAGA,radio:ZLE"));
    ok(c.get(0).equals("bateria teraz 33,1° → 28,4°; procesor poza ekranem 121% → brak") && c.get(1).equals("Nowe uwagi: radio:ZLE") && c.get(2).equals("Zniknęły uwagi: bgcpu:ZLE"), "porównanie " + c);
    ok(Health.compare(new HashMap<>(), data).isEmpty() && Health.raw(1.50).equals("1.5") && Health.raw(100).equals("100") && Health.raw(Double.NaN).isEmpty(), "pierwszy raport i liczby surowe");

    // --- uszkodzone zrzuty ---
    var rnd = new Random(5); boolean good = true; String src = BAT + tel + th + "\n  Estimated power use\n UID u0a240: 512 fg: 508\ncom.a.b: 45\nuser,a.b,1\n  9.2% 933/x: 5%\n";
    try { for (int n = 0; n < 4000; n++) { var s = new StringBuilder(src); for (int j = 0; j < 15; j++) s.setCharAt(rnd.nextInt(s.length()), "09,.\"\n:|{=-%ł".charAt(rnd.nextInt(13)));
      String t = s.substring(rnd.nextInt(200)); Health.batt(t); Health.split(t); Health.radio(t); Health.buckets(t); Health.packages(t); Health.cpuinfo(t, min); Health.sensors(t); Health.why(t, 25); Health.data(t); Health.clean(t); Detective.Row.parse(t); }
    } catch (RuntimeException q) { good = false; q.printStackTrace(System.out); }
    ok(good, "4000 uszkodzonych zrzutów bez wyjątku");
    long t0 = System.nanoTime(); Health.batt(BAT.repeat(2500)); for (int n = 0; n < 200; n++) Health.clean("a.".repeat(100_000)); Health.radio("rsrp".repeat(100_000)); long ms = (System.nanoTime() - t0) / 1_000_000; ok(ms < 4000, "3 MB w " + ms + " ms");
    System.out.println(bad == 0 ? "WSZYSTKO OK" : "BLEDY: " + bad);
    if (bad > 0) System.exit(1);
  }
}
