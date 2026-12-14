# ARGUS – Anlagen- und Genehmigungsüberwachungs-System

Native Android-Anwendung für die Offline-Erfassung bei Anlagenüberwachungen. Dieses Repository
enthält einen **unvollständigen MVP-Prototyp** und ist noch nicht für den produktiven Einsatz geeignet.

## Build

Android Studio mit JDK 17, Android SDK Platform 37 und Android SDK Build-Tools 37 installieren.
Das Projekt öffnen, Gradle synchronisieren und die Konfiguration `app` starten. Alternativ:

```sh
./gradlew :app:assembleDebug
./gradlew :app:testDebugUnitTest
```

Für den ersten Build werden Zugriff auf Google Maven, Maven Central und die Gradle-Distribution benötigt.
Mindestens Android 8.0 (API 26) ist erforderlich.

## Aufbau

- `data/parser`: ZIP- und YAML-Import; nur die sechs benannten Dateien werden angenommen,
  mit Größenbegrenzung, Pflichtfeld- und ID-Prüfung.
- `domain/model`: Paket-, Abschnitts-, Frage- und Formularmodelle; die Fachinhalte liegen im Paket.
- `data/local`: Room-Entities und DAO für Pakete, Kontrollen, Antworten, Feststellungen,
  Abschnittsstatus und Medienmetadaten.
- `ui`: Compose-Oberfläche, Navigation und ViewModel mit StateFlow.
- `sync`: vorbereiteter WorkManager-Worker; die Fake-Synchronisation überträgt keine Daten.
- `app/src/main/assets/demo_package`: Beispielpaket mit zwei Abschnitten, über die Paketverwaltung importierbar.

Paketversionen werden getrennt gespeichert. Antworten und Feststellungen werden lokal in Room
gespeichert; eine bestehende Paketversion wird nicht überschrieben. ZIP-Dateien werden über die
Android-Dateiauswahl geöffnet und nicht in beliebige Dateipfade entpackt.

## Stand und Einschränkungen

Vorhanden sind Paketimport, lokale Kontrolle, einfache Text- und Optionsantworten,
Abweichungsbegründung, einfache Zusatzfeststellungen und Abschnittsbestätigung. Die Paketformate
des Prototyps sind durch das Demo-Paket dokumentiert.

Es fehlen insbesondere die vollständigen Feldtypen und dynamischen Formular-/UI-Regeln, vollständige
Kontrollstart- und Feststellungsdaten, Medienaufnahme und -zuordnung, vollständige Validierung und
Abschluss, Online-Status und eine tatsächliche Synchronisation. Auch die UI- und Vertragsdateien
werden bisher nur auf gültiges YAML geprüft und gespeichert, nicht ausgewertet. Der Mock markiert
Kontrollen bewusst nicht als synchronisiert.
