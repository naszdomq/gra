package pl.maciek.sluchacz;
/** Tylko w wersji testowej: udawany TikTok, krótkie czasy i udawane logowanie. */
final class Hook {
    static boolean account;
    static void init() {
        Resolver.base = Resolver.webcast = "http://10.0.2.2:8099"; State.minute = 2000; LiveAudio.step = 300; State.echo = true;
        Resolver.cookies = () -> account ? "sessionid=proba" : null;
    }
    static void magic(String t) { if (t.contains("zaloguj_mnie")) account = true; }
}
