package pl.maciek.chlodnik.core;

import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeSet;

/** Wątki: odczyt /proc, sumowanie i znaczenie nazw po polsku. Bez klas Androida i bez czekania. */
public final class Threads {
    private Threads() { }

    /** Od tylu procent rdzenia przez cały pomiar mówimy, że wątek kręci się na pełnych obrotach. */
    public static final double SPIN = 95;

    /** Rodzaj pracy: nazwa do raportu, zdanie, zdanie gdy apki nie widać, co z tym zrobić. */
    public enum Kind {
        VIDEO("obraz wideo", "Dekoduje obraz wideo", "Dekoduje obraz, którego nie widać", "zatrzymać film albo przełączyć na sam dźwięk"),
        DRAW("rysowanie", "Bez przerwy rysuje na ekranie", "Rysuje, choć jej nie widać", "sprawdzić animacje; w tle zatrzymać apkę"),
        SCRIPT("skrypty", "Pracują skrypty strony albo apki", "Skrypty pracują, choć jej nie widać", "uciszyć kartę albo skrypty"),
        WEB("grafika przeglądarki", "Przeglądarka bez przerwy odświeża stronę", "Przeglądarka odświeża stronę, której nie widać", "uciszyć animacje na stronie"),
        NET("sieć", "Pobiera albo wysyła dane", "Pobiera albo wysyła dane w tle", "ograniczyć pobieranie w tle"),
        GC("sprzątanie pamięci", "Bez przerwy sprząta swoją pamięć", "Bez przerwy sprząta swoją pamięć", "uruchomić apkę od nowa"),
        JIT("kompilacja w locie", "Przygotowuje swój kod w trakcie pracy", "Przygotowuje swój kod w trakcie pracy", "przygotować kod wcześniej (moduł kompilacja)"),
        SWAP("pakowanie pamięci", "System pakuje pamięć", "System pakuje pamięć", "mniej apek w pamięci, wyłączyć rozszerzenie RAM"),
        AUDIO("dźwięk", "Odtwarza dźwięk", "Odtwarza dźwięk", ""),
        SCREEN("ekran", "Składa obraz na ekranie", "Składa obraz na ekranie", "sprawdzić, która apka tak często odświeża ekran"),
        RADIO("modem i Wi-Fi", "Obsługuje modem albo Wi-Fi", "Obsługuje modem albo Wi-Fi", "sprawdzić, która apka wysyła dane"),
        COPY("kopia i zdjęcia", "Robi kopię albo przegląda zdjęcia", "Robi kopię albo przegląda zdjęcia", "zostawić to na noc pod ładowarką"),
        GAME("gra", "Pracuje silnik gry", "Silnik gry pracuje, choć jej nie widać", "zamknąć grę"),
        POOL("prace w tle", "Wykonuje własne prace", "Wykonuje własne prace w tle", ""),
        SYSTEM("obsługa systemu", "Obsługuje polecenia innych apek", "Obsługuje polecenia innych apek", "sprawdzić, która apka tak często pyta system"),
        MAIN("główny wątek", "Zajęty jest główny wątek apki", "Główny wątek pracuje, choć jej nie widać", ""),
        UNKNOWN("nieznany", "", "", "");

        public final String name, front, hidden, fix;
        Kind(String n, String f, String h, String x) { name = n; front = f; hidden = h; fix = x; }
    }

    public static final class T {
        public String proc = "", name = "", cluster = "";
        /** Procent jednego rdzenia; z tego w jądrze systemu. */
        public double cpu, sys;
        /** Taktowanie w GHz, NaN = nieznane. */
        public double ghz = Double.NaN;
        /** Ile razy na sekundę sam na coś czekał; -1 = nie wiadomo. Zero przy pełnych obrotach to pusta pętla. */
        public int core = -1, waits = -1;
        public boolean main;
        public boolean spin() { return cpu >= SPIN; }
        public Kind kind() { return mean(this).kind; }
        public String what() { return mean(this).what; }
    }

    public static final class Shot {
        public String app = "", state = "";
        public long t;
        public double temp = Double.NaN, skin = Double.NaN;
        /** Cała praca procesów, także wątków, które zdążyły zniknąć. */
        public double cpu, cost = Double.NaN;
        public int count, procs, adj = 1001;
        public List<T> list = new ArrayList<>();
    }

    // --- /proc ---

    /** Wiersz stat: {czas w apce, czas w jądrze, start, rdzeń} w taktach po 10 ms. Nazwa może mieć spacje i nawiasy, więc liczymy od ostatniego nawiasu. */
    public static long[] stat(byte[] b, int n) {
        int i = n - 1;
        while (i >= 0 && b[i] != ')') i--;
        if (i < 0) return null;
        long[] out = new long[4];
        int f = -1, got = 0;
        while (++i < n && got < 4) {
            if (b[i] == ' ' || b[i] == '\n') continue;
            f++;
            long v = 0;
            boolean want = f == 11 || f == 12 || f == 19 || f == 36;
            for (; i < n && b[i] != ' ' && b[i] != '\n'; i++) if (want) {
                if (b[i] < '0' || b[i] > '9') return null;
                v = v * 10 + b[i] - '0';
            }
            if (want) out[got++] = v;
        }
        return got == 4 ? out : null;
    }

    public static String name(byte[] b, int n) {
        int a = 0, z = n - 1;
        while (a < n && b[a] != '(') a++;
        while (z > a && b[z] != ')') z--;
        return z <= a ? "" : new String(b, a + 1, z - a - 1, java.nio.charset.StandardCharsets.UTF_8);
    }

    /** Nazwa procesu z cmdline: bez argumentów i katalogu. Pusta = wątek jądra. */
    public static String proc(String cmdline) {
        int z = cmdline.indexOf('\0');
        String s = (z >= 0 ? cmdline.substring(0, z) : cmdline).trim();
        return s.startsWith("/") ? s.substring(s.lastIndexOf('/') + 1) : s;
    }

    /** Czarna skrzynka zapisuje nazwy procesów systemu z myślnikami zamiast kropek, więc porównujemy bez tej różnicy. */
    public static boolean same(String asked, String proc) {
        int c = proc.indexOf(':');
        return !proc.isEmpty() && (c > 0 ? proc.substring(0, c) : proc).replace('.', '-').equals(asked.replace('.', '-'));
    }

    // --- rdzenie ---

    public static final class Cluster {
        public String name = "";
        public final TreeSet<Integer> cores = new TreeSet<>();
        public long max;
    }

    /** Wejście: related_cpus i cpuinfo_max_freq każdej grupy. Jednakowe rdzenie zostają bez nazwy. */
    public static List<Cluster> clusters(List<String> cores, List<Long> max) {
        List<Cluster> l = new ArrayList<>();
        TreeSet<Long> all = new TreeSet<>(max);
        List<Long> order = new ArrayList<>(all);
        String[] names = {"mały", "średni", "duży", "najszybszy"};
        for (int i = 0; i < cores.size(); i++) {
            Cluster k = new Cluster();
            k.max = max.get(i);
            for (String x : cores.get(i).trim().split("[\\s,]+")) {
                String[] r = x.split("-");
                if (!r[0].matches("\\d{1,3}")) continue;
                for (int j = Integer.parseInt(r[0]); j <= Integer.parseInt(r[r.length - 1]); j++) k.cores.add(j);
            }
            int at = order.indexOf(k.max), n = order.size();
            if (n > 1) k.name = at == 0 ? names[0] : n == 2 || at < n - 1 && (n == 3 || at == n - 2) ? names[2] : at == n - 1 ? names[3] : names[1];
            l.add(k);
        }
        return l;
    }

    /** time_in_state wątku: numer pierwszego rdzenia grupy -> {suma taktów, suma takt × kHz}. */
    public static Map<Integer, double[]> freqs(String s) {
        Map<Integer, double[]> m = new LinkedHashMap<>();
        double[] now = null;
        for (String l : s.split("\n")) {
            if (l.matches("cpu\\d{1,3}")) m.put(Integer.parseInt(l.substring(3)), now = new double[2]);
            else if (now != null && l.matches("\\d+ \\d+")) {
                int i = l.indexOf(' ');
                double t = Double.parseDouble(l.substring(i + 1));
                now[0] += t;
                now[1] += t * Double.parseDouble(l.substring(0, i));
            }
        }
        return m;
    }

    // --- zapis i odczyt, wspólne dla modułu i pliku na dysku ---

    public static String encode(Shot s) {
        StringBuilder b = new StringBuilder("@\t" + s.t + "\t" + s.app + "\t" + s.state + "\t" + r(s.temp) + "\t" + r(s.skin) + "\t" + r(s.cpu) + "\t" + s.count + "\t" + s.procs + "\t" + s.adj + "\t" + r(s.cost) + "\n");
        for (T t : s.list) b.append("W\t").append(t.proc).append('\t').append(t.name).append('\t').append(r(t.cpu)).append('\t').append(r(t.sys)).append('\t').append(t.core).append('\t')
                .append(t.cluster).append('\t').append(r(t.ghz)).append('\t').append(t.waits).append('\t').append(t.main ? 1 : 0).append('\n');
        return b.toString();
    }

    /** Uszkodzony wiersz (np. po nagłym wyłączeniu) jest pomijany. */
    public static List<Shot> decode(String s) {
        List<Shot> l = new ArrayList<>();
        for (String x : s.split("\n")) try {
            String[] f = x.split("\t", -1);
            if (f[0].equals("@")) {
                Shot o = new Shot();
                o.t = Long.parseLong(f[1]); o.app = f[2]; o.state = f[3]; o.temp = d(f[4]); o.skin = d(f[5]); o.cpu = d(f[6]);
                o.count = Integer.parseInt(f[7]); o.procs = Integer.parseInt(f[8]); o.adj = Integer.parseInt(f[9]); o.cost = d(f[10]);
                l.add(o);
            } else if (f[0].equals("W") && !l.isEmpty()) {
                T t = new T();
                t.proc = f[1]; t.name = f[2]; t.cpu = d(f[3]); t.sys = d(f[4]); t.core = Integer.parseInt(f[5]); t.cluster = f[6]; t.ghz = d(f[7]);
                t.waits = Integer.parseInt(f[8]); t.main = f[9].equals("1");
                l.get(l.size() - 1).list.add(t);
            }
        } catch (RuntimeException ignored) { }
        return l;
    }

    private static String r(double d) { return Double.isNaN(d) ? "" : String.format(Locale.ROOT, "%.2f", d); }
    private static double d(String s) { return s.isEmpty() ? Double.NaN : Double.parseDouble(s); }

    // --- nazwy ---

    /** Niektóre apki nazywają wątek adresem serwera (OkHttp) albo kontem. Takich nazw nie wypuszczamy z modułu. */
    public static String safe(String n, boolean main) {
        n = n.replaceAll("[\\p{Cntrl}]", " ").trim();
        if (!main && !n.startsWith("android.") && (n.contains("/...") || n.contains("://")
                || n.matches("(?i).*\\.(com|net|org|io|pl|eu|de|uk|co|app|dev|tv|me|info|ai|cn|ru|biz|xyz|cloud|goog)(:\\d*)?(/.*)?"))) return "(adres)";
        if (n.matches(".*[\\w.+-]@[\\w-]+\\.[A-Za-z].*")) return "(ukryta)";
        n = n.replaceAll("\\d{7,}", "");
        return n.length() > 24 ? n.substring(0, 24) : n.isEmpty() ? "(bez nazwy)" : n;
    }

    private static final class Mean { final Kind kind; final String what; Mean(Kind k, String w) { kind = k; what = w; } }

    /**
     * Wzorzec|znaczenie, pierwszy pasujący wygrywa. Gwiazdka = cokolwiek. Jądro przechowuje 15 znaków nazwy;
     * gdy nazwa ma kropkę, zostaje jej koniec, dlatego część wzorców zaczyna się gwiazdką.
     */
    private static final String[] WORDS = ("""
            =VIDEO
            dav1d*|dekoder AV1 na procesorze
            av:h26*|dekoder H.264/H.265 na procesorze (ffmpeg)
            av:hevc*|dekoder H.265 na procesorze (ffmpeg)
            av:vp*|dekoder VP8/VP9 na procesorze (ffmpeg)
            av:av1*|dekoder AV1 (ffmpeg)
            av:vvc*|dekoder H.266 na procesorze (ffmpeg)
            *bytevc*|dekoder wideo ByteDance na procesorze
            *ByteVC*|dekoder wideo ByteDance na procesorze
            *bvc1*|dekoder wideo ByteDance na procesorze
            *bvc2*|dekoder wideo ByteDance na procesorze
            ttmplayer*|odtwarzacz TikToka
            ttmp*|odtwarzacz TikToka
            TTVideo*|odtwarzacz TikToka
            *LivePlay*|odtwarzacz transmisji na żywo
            *vdec*|dekodowanie wideo
            *VDec*|dekodowanie wideo
            *video_dec*|dekodowanie wideo
            *ideoDec*|dekodowanie wideo
            *video_ref*|wyświetlanie klatek wideo
            *ideoRender*|wyświetlanie klatek wideo
            *video_render*|wyświetlanie klatek wideo
            ff_vout*|wyświetlanie klatek wideo (ijkplayer)
            ff_video*|dekodowanie wideo (ijkplayer)
            ff_read*|czytanie strumienia wideo (ijkplayer)
            *aac.decoder|=AUDIO dekoder dźwięku
            *opus.decoder|=AUDIO dekoder dźwięku
            *mp3.decoder|=AUDIO dekoder dźwięku
            *orbis.decoder|=AUDIO dekoder dźwięku
            *.decoder|dekoder wideo telefonu (Codec2)
            *.encoder|koder wideo telefonu (Codec2)
            MediaCodec*|kodek telefonu, obsługa z apki
            NDK MediaCodec*|kodek telefonu, obsługa z apki
            CodecLooper*|kodek telefonu
            CodecWorker*|kodek telefonu
            CCodec*|kodek telefonu
            NuPlayer*|odtwarzacz Androida
            ExoPlayer:Audio*|=AUDIO odtwarzacz ExoPlayer, dźwięk
            ExoPlayer:Load*|=NET odtwarzacz ExoPlayer, pobieranie
            ExoPlayer*|odtwarzacz ExoPlayer
            VideoCapture*|obraz z kamery lub ekranu
            ImageReader*|odbiór klatek wideo
            hw_dec*|dekoder sprzętowy
            msm_vidc*|układ dekodujący wideo
            =SCRIPT
            CrRendererMain*|skrypty i układ strony
            DedicatedWorker*|skrypt strony w tle (worker)
            ServiceWorker*|skrypt strony w tle (service worker)
            SharedWorker*|skrypt strony w tle (worker)
            Worklet*|skrypt strony
            V8*|silnik skryptów V8
            v8*|silnik skryptów V8
            mqt_v_js|skrypty React Native
            mqt_js*|skrypty React Native
            mqt_native*|moduły React Native
            mqt*|React Native
            hermes*|skrypty Hermes
            hades*|=GC sprzątanie pamięci skryptów Hermes
            *Lynx*|skrypty Lynx (TikTok)
            *lynx*|skrypty Lynx (TikTok)
            NapiLooper*|skrypty Lynx (TikTok)
            JavaScriptThrea*|skrypty
            JSThread*|skrypty
            JS*|skrypty
            =DRAW
            1.ui|kod apki Flutter
            1.raster|rysowanie Flutter
            1.io|=POOL obrazki i pliki
            2.ui|kod apki Flutter
            2.raster|rysowanie Flutter
            io.flutter*|Flutter
            RenderThread*|rysowanie okien apki
            hwuiTask*|rysowanie okien apki
            GPU completion*|czekanie na grafikę
            GrallocUpload*|wysyłanie obrazków do grafiki
            GLThread*|własne rysowanie apki (OpenGL)
            *GLThread*|własne rysowanie apki (OpenGL)
            *AmazingEngine*|efekty TikToka
            *effect*|efekty na obrazie
            mali*|sterownik grafiki Mali
            *adreno*|sterownik grafiki Adreno
            Lottie*|animacja Lottie
            lottie*|animacja Lottie
            Fresco*|obrazki
            glide*|obrazki
            Picasso*|obrazki
            SurfaceSync*|synchronizacja okien
            =WEB
            VizCompositor*|składanie strony w obraz
            VideoFrameCompo*|=VIDEO klatki wideo na stronie
            CompositorTile*|malowanie kawałków strony
            CompositorGpu*|grafika strony
            Compositor*|przewijanie i animacje strony
            CrGpuMain*|grafika przeglądarki
            Gpu*|grafika przeglądarki
            Chrome_InProcGp*|grafika przeglądarki
            ThreadPoolForeg*|prace pomocnicze Chrome
            ThreadPoolSingl*|prace pomocnicze Chrome
            ThreadPoolServi*|prace pomocnicze Chrome
            Chrome_IOThread*|rozmowa między częściami Chrome
            Chrome_ChildIOT*|rozmowa między częściami Chrome
            Chrome_DevTools*|podgląd kart Chrome
            Chrome_*|Chrome
            CrBrowserMain*|główny wątek Chrome
            CrUtilityMain*|pomocnik Chrome
            Media|=VIDEO odtwarzacz na stronie
            MemoryInfra*|pomiar pamięci Chrome
            =AUDIO
            AudioThread*|dźwięk strony
            AudioTrack*|odtwarzanie dźwięku
            AudioRecord*|nagrywanie dźwięku
            AudioOut*|wysyłanie dźwięku do głośnika lub słuchawek
            AudioIn*|odbiór dźwięku z mikrofonu
            FastMixer*|mieszanie dźwięku
            FastCapture*|odbiór dźwięku z mikrofonu
            NormalSink*|mieszanie dźwięku
            AAudio*|dźwięk apki
            OpenSL*|dźwięk apki
            SoundPool*|krótkie dźwięki
            offloadCallback*|dźwięk dekodowany przez układ audio
            AudioPortEvent*|zmiany wyjścia dźwięku
            *audio.service*|sterownik dźwięku
            *Audio*|dźwięk
            *audio*|dźwięk
            =GC
            HeapTaskDaemon*|sprzątanie pamięci apki
            Finalizer*|sprzątanie pamięci apki
            ernal.Finalizer*|sprzątanie pamięci apki
            ReferenceQueue*|sprzątanie pamięci apki
            GC Thread*|sprzątanie pamięci
            GC_*|sprzątanie pamięci
            tentative-gc*|sprzątanie pamięci
            =JIT
            Jit thread pool*|tłumaczenie kodu apki w trakcie pracy
            Verification th*|sprawdzanie kodu apki przy starcie
            Profile Saver*|zapis, które części kodu są używane
            Runtime worker*|przygotowanie kodu apki
            dex2oat*|przygotowanie kodu apek
            Compiler driver*|przygotowanie kodu apek
            BackgroundDexOp*|przygotowanie kodu apek
            =SWAP
            osense.compress*|OnePlus pakuje pamięć apek
            CachedAppOptimi*|Android pakuje i zamraża apki z pamięci
            hybridswapd*|OnePlus przenosi pamięć na dysk (rozszerzenie RAM)
            snapshotd*|OnePlus, rozszerzenie RAM
            kswapd*|odzyskiwanie pamięci
            kcompactd*|porządkowanie pamięci
            kcompressd*|pakowanie pamięci
            kshrink*|OnePlus odzyskuje pamięć
            zram*|pakowanie pamięci
            oplus_exit_mm*|zwalnianie pamięci zamkniętych apek
            ksmd*|szukanie powtórzeń w pamięci
            khugepaged*|porządkowanie pamięci
            oom_reaper*|zwalnianie pamięci
            lmkd*|zamykanie apek przy braku pamięci
            =SCREEN
            crtc_commit*|wysyłanie obrazu do wyświetlacza
            crtc_event*|zdarzenia wyświetlacza
            pp_event*|zdarzenia wyświetlacza
            TimerDispatch*|rytm odświeżania ekranu
            RenderEngine*|składanie okien przez grafikę
            REPrimeCache*|składanie okien przez grafikę
            surfaceflinger*|składanie okien na ekranie
            RegionSampling*|sprawdzanie kolorów pod paskami
            RegSampIdle*|sprawdzanie kolorów pod paskami
            BackgroundExecu*|składanie okien na ekranie
            app|rytm odświeżania apek
            appSf|rytm odświeżania ekranu
            android.display*|okna i wyświetlacz
            android.anim*|animacje systemu
            InputDispatcher*|dotyk
            InputReader*|dotyk
            kgsl*|sterownik grafiki Adreno
            gmu_*|sterownik grafiki Adreno
            *composer*|sterownik wyświetlacza
            SDM_*|sterownik wyświetlacza
            =NET
            (adres)|połączenie z serwerem, adres ukryty
            Cronet*|sieć (Cronet)
            ChromiumNet*|sieć (Cronet)
            NetworkService*|sieć Chrome
            *ttnet*|sieć TikToka
            *TTNet*|sieć TikToka
            OkHttp*|sieć (OkHttp)
            Okio*|sieć (OkHttp)
            Volley*|sieć
            grpc*|sieć (gRPC)
            *MQTT*|stałe połączenie z serwerem
            *Liger*|sieć Facebooka
            *liger*|sieć Facebooka
            DownloadManager*|pobieranie
            *ownload*|pobieranie
            *pload*|wysyłanie
            netd*|sieć systemu
            NetworkStats*|liczenie danych
            NetworkMonitor*|sprawdzanie internetu
            ConnectivityThr*|stan sieci
            ConnectivitySer*|stan sieci
            =RADIO
            scheduler_threa*|sterownik Wi-Fi
            wlan*|sterownik Wi-Fi
            wpa_supplicant*|Wi-Fi
            Wifi*|Wi-Fi
            OplusWifi*|Wi-Fi (OnePlus)
            *wifi*|Wi-Fi
            irq/*wlan*|Wi-Fi
            rild*|modem
            qrtr*|modem
            glink*|modem
            rmnet*|dane komórkowe
            *radio*|modem
            bt_*|Bluetooth
            *bluetooth*|Bluetooth
            *gnss*|GPS
            Sensor*|czujniki
            =COPY
            *ackup*|kopia zapasowa
            *Photos*|zdjęcia
            Media Scanner*|przeglądanie zdjęć i filmów
            MediaProvider*|przeglądanie zdjęć i filmów
            *mediaprovider*|przeglądanie zdjęć i filmów
            *mediapipe*|rozpoznawanie obrazu
            *tflite*|model AI
            SyncAdapter*|synchronizacja kont
            Sync*|synchronizacja kont
            =GAME
            UnityMain*|główny wątek gry Unity
            UnityGfx*|rysowanie gry Unity
            Unity*|gra Unity
            Job.Worker*|gra Unity
            GameThread*|główny wątek gry Unreal
            RHIThread*|rysowanie gry Unreal
            RenderThread 0*|rysowanie gry Unreal
            FMOD*|=AUDIO dźwięk gry
            =SYSTEM
            binder:*|odpowiadanie na polecenia innych apek
            HwBinder:*|odpowiadanie na polecenia systemu
            ActivityManager*|zarządzanie apkami
            OomAdjuster*|zarządzanie apkami
            batterystats*|liczenie zużycia baterii
            PowerManager*|zasilanie
            PackageManager*|lista apek
            android.*|usługi Androida
            watchdog*|nadzór systemu
            logd*|dziennik systemu
            statsd*|statystyki systemu
            traced*|pomiary systemu
            perfetto*|pomiary systemu
            kworker/*|prace jądra
            ksoftirqd*|przerwania sieci i dysku
            rcu*|porządki jądra
            irq/*|przerwania urządzeń
            sugov*|zmiana taktowania procesora
            migration/*|przenoszenie zadań między rdzeniami
            core_ctl*|włączanie rdzeni
            cb_task*|OnePlus, taktowanie procesora
            dmabuf*|bufory obrazu
            f2fs*|zapis na dysku
            jbd2*|zapis na dysku
            loop*|odczyt dysku
            =POOL
            pool-*|pula zadań apki
            AsyncTask*|pula zadań apki
            DefaultDispatch*|pula zadań apki (Kotlin)
            Rx*|pula zadań apki
            arch_disk_io*|baza danych apki
            WM.task*|zadania w tle (WorkManager)
            androidx.work*|zadania w tle (WorkManager)
            queued-work*|zapis ustawień apki
            BG Thread*|zadania w tle usług Google
            lowpool*|zadania w tle usług Google
            highpool*|zadania w tle usług Google
            GoogleApiHandle*|usługi Google
            Firebase*|statystyki i powiadomienia Google
            Measurement*|statystyki Google
            gads*|reklamy Google
            *npth*|wykrywanie awarii (ByteDance)
            *slardar*|statystyki ByteDance
            apm*|statystyki apki
            Thread-*|wątek bez nazwy
            """).split("\n");

    private static boolean fits(String pat, String s) {
        boolean a = pat.startsWith("*"), z = pat.endsWith("*") && pat.length() > 1;
        String p = pat.substring(a ? 1 : 0, pat.length() - (z ? 1 : 0));
        int mid = p.indexOf('*');
        if (mid > 0) return s.startsWith(p.substring(0, mid)) && s.indexOf(p.substring(mid + 1), mid) >= 0;
        return a && z ? s.contains(p) : a ? s.endsWith(p) : z ? s.startsWith(p) : s.equals(p);
    }

    private static final Mean MAIN = new Mean(Kind.MAIN, "główny wątek"), NONE = new Mean(Kind.UNKNOWN, "nieznany");

    private static Mean mean(T t) {
        // Główny wątek apki nosi nazwę pakietu, więc „*audio*" z nazwy apki nic by nie znaczyło.
        boolean pkg = t.main && (t.proc.endsWith(t.name) || t.name.contains(".") && t.proc.contains("."));
        if (pkg && !t.proc.matches("surfaceflinger|logd|lmkd|netd|statsd|dex2oat.*|wpa_supplicant|.*composer.*|.*audio.*service.*|.*bluetooth")) return MAIN;
        Kind k = Kind.UNKNOWN;
        for (String w : WORDS) {
            if (w.startsWith("=")) { k = Kind.valueOf(w.substring(1)); continue; }
            int i = w.indexOf('|');
            if (i < 0 || !fits(w.substring(0, i), t.name)) continue;
            String what = w.substring(i + 1);
            if (!what.startsWith("=")) return new Mean(k, what);
            int s = what.indexOf(' ');
            return new Mean(Kind.valueOf(what.substring(1, s)), what.substring(s + 1));
        }
        return t.main ? MAIN : NONE;
    }

    // --- wnioski ---

    public static Map<Kind, Double> kinds(Collection<T> l) {
        Map<Kind, Double> m = new EnumMap<>(Kind.class);
        for (T t : l) m.merge(t.kind(), t.cpu, Double::sum);
        return m;
    }

    /** Rodzaj pracy, który tłumaczy co najmniej 40% zużycia i 15% rdzenia. UNKNOWN = przyczyna nie jest jasna. */
    public static Kind cause(Shot s) {
        Kind best = Kind.UNKNOWN;
        double max = 0;
        Map<Kind, Double> m = kinds(s.list);
        // Kilka nieznanych wątków razem nie może zasłonić znanej przyczyny.
        for (Map.Entry<Kind, Double> e : m.entrySet()) if (e.getKey() != Kind.UNKNOWN && e.getValue() > max) { max = e.getValue(); best = e.getKey(); }
        // Strona i jej grafika to jedna sprawa: skrypt zmienia stronę, a reszta ją odmalowuje.
        double web = m.getOrDefault(Kind.SCRIPT, 0.0) + m.getOrDefault(Kind.WEB, 0.0);
        if (web > max) { max = web; best = m.getOrDefault(Kind.SCRIPT, 0.0) >= m.getOrDefault(Kind.WEB, 0.0) ? Kind.SCRIPT : Kind.WEB; }
        return max < 15 || max < 0.4 * s.cpu ? Kind.UNKNOWN : best;
    }

    public static final String FRONT = "na ekranie", HIDDEN = "niewidoczna", OFF = "ekran zgaszony", SYS = "system";

    /** Jedno krótkie zdanie dla użytkownika. Pusty napis, gdy nic nie pracuje. */
    public static String say(Shot s) {
        if (s.list.isEmpty() || s.cpu < 10) return "";
        Kind k = cause(s);
        List<T> l = new ArrayList<>();
        for (T t : s.list) if (k == Kind.UNKNOWN || t.kind() == k) l.add(t);
        l.sort((a, b) -> Double.compare(b.cpu, a.cpu));
        T top = l.get(0);
        int n = 0, spin = 0;
        double sum = 0;
        for (T t : l) if (t.cpu >= top.cpu * 0.7) { n++; sum += t.cpu; if (t.spin()) spin++; }
        boolean hid = s.state.equals(HIDDEN) || s.state.equals(OFF);
        String what = k != Kind.UNKNOWN ? hid ? k.hidden : k.front
                : spin > 0 ? "Nieznana część apki kręci się na pełnych obrotach" : top.cpu < 0.3 * s.cpu ? "Pracuje wiele drobnych części naraz" : "Pracuje część apki, której nie rozpoznaję";
        String core = top.cluster.isEmpty() ? "" : " na " + (n == 1 || top.cluster.equals("najszybszy") ? where(top.cluster) + " rdzeniu" : many(top.cluster) + " rdzeniach");
        String out = what + ": " + n + " " + form(n, "wątek", "wątki", "wątków") + (n > 1 ? " po " : ", ") + Math.round(sum / n) + "%" + core + ".";
        return k != Kind.UNKNOWN && spin > 0 && spin == n ? out.replace(".", "") + ", na pełnych obrotach." : out;
    }

    private static String where(String c) { return c.equals("najszybszy") ? "najszybszym" : c.equals("mały") ? "małym" : c.equals("duży") ? "dużym" : "średnim"; }
    private static String many(String c) { return c.equals("mały") ? "małych" : c.equals("duży") ? "dużych" : "średnich"; }

    static String form(int n, String one, String few, String many) {
        return n == 1 ? one : n % 10 >= 2 && n % 10 <= 4 && (n % 100 < 12 || n % 100 > 14) ? few : many;
    }

    /** Wiersz raportu: wątki tej samej rodziny razem, najmocniejsze pierwsze. */
    public static String line(Shot s, String date, int max) {
        Map<String, List<T>> by = new LinkedHashMap<>();
        for (T t : s.list) if (t.cpu >= 1) by.computeIfAbsent(t.name.replaceAll("\\d+", "N") + "|" + t.kind(), k -> new ArrayList<>()).add(t);
        List<List<T>> l = new ArrayList<>(by.values());
        l.sort((a, b) -> Double.compare(sum(b), sum(a)));
        StringBuilder b = new StringBuilder(date + " " + s.app + ", " + s.state + ": " + Math.round(s.cpu) + "% w " + s.count + " wątkach");
        if (!Double.isNaN(s.temp)) b.append(", bateria ").append(Health.n(s.temp)).append('°');
        if (!Double.isNaN(s.skin)) b.append(", przy procesorze ").append(Health.n(s.skin)).append('°');
        Kind k = cause(s);
        if (k != Kind.UNKNOWN) b.append(". Główna przyczyna: ").append(k.name).append(k.fix.isEmpty() || k == Kind.VIDEO && s.state.equals(FRONT) ? "" : " (" + k.fix + ")");
        b.append(". ");
        double seen = 0;
        int n = 0;
        for (List<T> g : l) {
            T t = g.get(0);
            String x = (n > 0 ? "; " : "") + t.name + (g.size() > 1 ? " ×" + g.size() : "") + " " + Math.round(sum(g)) + "%"
                    + " [" + t.what() + (t.cluster.isEmpty() && t.core < 0 ? "" : ", " + (t.cluster + (t.core >= 0 ? " rdzeń " + t.core : "")).trim()) + (Double.isNaN(t.ghz) ? "" : " " + Health.n(t.ghz) + " GHz")
                    + (t.spin() ? ", pełne obroty" + (t.waits == 0 ? " bez czekania (pętla)" : t.waits > 0 ? ", czeka " + t.waits + "/s" : "") : t.waits == 0 && t.cpu >= 50 ? ", bez czekania (pętla)" : "")
                    + (t.cpu >= 10 && t.sys > t.cpu / 2 ? ", głównie w jądrze" : "") + "]";
            if (b.length() + x.length() > max - 30) break;
            b.append(x);
            seen += sum(g);
            n++;
        }
        if (s.cpu - seen >= 10) b.append("; reszta ").append(Math.round(s.cpu - seen)).append('%');
        return b.toString();
    }

    private static double sum(List<T> l) { double d = 0; for (T t : l) d += t.cpu; return d; }
}
