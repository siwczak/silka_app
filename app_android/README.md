# Strength Tracker na Androida

Samodzielna, natywna aplikacja Kotlin/Jetpack Compose. Nie wymaga połączenia z internetem, serwera Flask ani Raspberry Pi. Treningi, ćwiczenia i pomiary są przechowywane w lokalnej bazie SQLite na telefonie.

## Funkcje

- Rejestrowanie treningu z ćwiczeniami i seriami (powtórzenia, kg, notatka), z automatycznym zapisem roboczym
- Szablony treningów do ponownego użycia
- Przeglądanie, edycja i usuwanie treningów
- Kopia zapasowa danych w JSON, przywracanie z pliku oraz eksport CSV
- Wykresy ciężaru, szacowanego 1RM, objętości treningowej, masy ciała, tkanki tłuszczowej i masy mięśniowej
- Zapisywanie, przeglądanie i usuwanie pomiarów masy ciała, tkanki tłuszczowej i masy mięśniowej
- Działa offline, bez konta i konfiguracji serwera

Przywrócenie kopii JSON zastępuje wszystkie bieżące dane lokalne. Aplikacja prosi o potwierdzenie przed importem.

## Uruchomienie w Android Studio

1. Otwórz folder `app_android` w Android Studio i poczekaj na synchronizację Gradle.
2. Uruchom konfigurację `app` na telefonie lub emulatorze. Aplikacja działa od razu i nie wymaga dodatkowej konfiguracji.

Do kompilacji wymagane jest Android Studio z Android SDK 36 oraz JDK 17. Wybierz JDK 17 w `Settings > Build, Execution, Deployment > Build Tools > Gradle > Gradle JDK`.

## Przygotowanie wydania do Google Play

1. W Android Studio wybierz `Build > Generate Signed Bundle / APK > Android App Bundle`.
2. Utwórz klucz przesyłania albo wskaż istniejący. Zapisz plik keystore i hasła w bezpiecznym miejscu poza repozytorium — są potrzebne do publikowania aktualizacji.
3. Wybierz wariant `release` i wygeneruj AAB. Nie wysyłaj do Play Console debug APK.
4. W Play Console włącz Play App Signing, prześlij AAB na ścieżkę testową i uzupełnij wymagane informacje o aplikacji.

`versionCode` musi rosnąć przy każdej kolejnej wersji. Przed publikacją uzupełnij w Play Console politykę prywatności, formularz bezpieczeństwa danych i deklarację aplikacji zdrowotnej zgodnie z faktycznym działaniem aplikacji. Dla osobistych kont deweloperskich utworzonych po 13 listopada 2023 r. wymagany jest zamknięty test z co najmniej 12 testerami, którzy dołączą nieprzerwanie na 14 dni, zanim będzie można złożyć wniosek o dostęp do produkcji.

### Gdy Gradle zgłasza `OutOfMemoryError`

Projekt ustawia limit pamięci Gradle na 2 GB i ogranicza kompilację do dwóch workerów. Zamknij Android Studio i uruchom je ponownie, aby zakończyć daemony, które mogły pozostać po błędzie. Następnie wykonaj `Sync Project with Gradle Files` i ponów kompilację. Upewnij się, że komputer ma kilka GB wolnej pamięci.

Dane aplikacji są lokalne i nie synchronizują się automatycznie z wersją webową Strength Tracker.