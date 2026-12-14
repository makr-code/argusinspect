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

- `data/parser`: ZIP- und YAML-Import; Paketmetadaten und optionale Antwortwerte kommen aus
  `package_data.sql`. Die SQL-Datei wird nicht ausgeführt: Der Importer akzeptiert nur ein eng
  definiertes Schema und festgelegte `INSERT`-Anweisungen.
- `domain/model`: Paket-, Abschnitts-, Frage- und Formularmodelle; die Fachinhalte liegen im Paket.
- `data/local`: Room-Entities und DAO für Pakete, Kontrollen, Antworten, Feststellungen,
  Abschnittsstatus und Medienmetadaten.
- `ui`: Compose-Oberfläche, Navigation und ViewModel mit StateFlow.
- `sync`: vorbereiteter WorkManager-Worker; die Fake-Synchronisation überträgt keine Daten.
- `app/src/main/assets/demo_package`: Beispielpaket mit zwei Abschnitten, über die Paketverwaltung importierbar.

Ein ZIP enthält die sechs YAML-Dateien, `package_data.sql` und optional Dateien direkt unter
`media/`. Zugelassen sind JPEG, PNG, WebP, HEIC, MP4, MOV, M4A, MP3, WAV, OGG, PDF, TXT und CSV. Andere Dateitypen,
Unterordner, absolute/relative Pfade, doppelte Dateien und zu große Einträge werden abgewiesen.
Dateiendung und Dateisignatur müssen zusammenpassen. Importierte Medien liegen im privaten
App-Speicher; die ZIP-Datei wird nicht in beliebige Pfade entpackt.

Paketversionen und die aus SQL geladenen Metadaten/Antwortwerte werden getrennt in Room gespeichert.
SQL wird als Datenquelle mit einer festen Grammatik eingelesen und niemals an SQLite übergeben.
Kontrollantworten, Feststellungen, Fortschritt und Medienreferenzen werden lokal gespeichert; eine
bestehende Paketversion wird nicht überschrieben. Fotos, Videos, Sprachaufnahmen und sichere
Dokumenttypen können lokal einer Frage oder Feststellung zugeordnet werden.

## Stand und Einschränkungen

Vorhanden sind Paketimport, lokale Kontrolle, die unterstützten dynamischen Feldtypen,
Abweichungsdetails, Zusatzfeststellungen, Abschnittsvalidierung und ein Kontrollabschluss.
Die Paketformate des Prototyps sind durch das Demo-Paket und die Importtests dokumentiert.

Noch nicht umgesetzt sind die Auswertung konfigurierbarer UI-Regeln, ein echtes Backend und eine
tatsächliche Synchronisation. Medien in ZIP-Paketen werden sicher übernommen; für die Anzeige und
fachliche Verwendung dieser Paketmedien gibt es noch keine eigene Oberfläche. Der Mock markiert
Kontrollen bewusst nicht als synchronisiert.
