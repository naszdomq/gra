# Chłodnik 10.0
Apka na OnePlusa 12 (Android 17, bez roota). Java 17, bez bibliotek interfejsu. Budowa i testy: `.github/workflows/apk.yml`.
- `app/` apka, `app/src/main/java/pl/maciek/chlodnik/core/` logika bez Androida i moduł z prawami powłoki (Daemon)
- `hog/` apka testowa, która celowo grzeje; `test/` testy logiki (*T.java) i na emulatorze (sz_*.py, e2e_*.py)
- `tools/sign_apk.py` podpisywanie. Klucza nie ma w tej paczce: bez niego nie da się zrobić aktualizacji tej samej apki.

## Zasady w kodzie
Bez ściemniania, obniżania klatek, VPN i udawania stanu cieplnego. Stary stan zapisywany przed zmianą, cofnięcie także po awarii apki i modułu.
Moduł słucha tylko na 127.0.0.1 i wymaga klucza sesji. Debugowanie bezprzewodowe jest wyłączane po uruchomieniu modułu. Moduł działa dalej bez Wi-Fi, ginie po restarcie telefonu.

## Audyt 9.8, co poprawiono w 10.0
Usunięte: udawany stan cieplny i ukryty tryb oszczędny (nieużywane), rady o ściemnianiu i klatkach, podwójne sprawdzanie gry co 30 s (teraz co 60 s).
Zmienione: działanie od prognozy 40 stopni w 10 minut, nie dopiero 43. Dodane: Outlook, Trial, Modem, pewność przyczyn, własne zużycie, podejrzenie usterki.
