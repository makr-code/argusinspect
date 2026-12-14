# ARGUS – Anlagen- und Genehmigungsüberwachungs-System

Native Android-Anwendung für die Offline-Erfassung bei Anlagenüberwachungen. Dieses Repository
enthält einen **unvollständigen MVP-Prototyp** und ist noch nicht für den produktiven Einsatz geeignet.

## Build

Android Studio mit JDK 17, Android SDK Platform 37.0 (`platforms;android-37.0`) und
Android SDK Build-Tools 37.0.0 (`build-tools;37.0.0`) installieren.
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
- `app/src/main/assets/demo_package`: importierbares Beispielpaket mit vorausgefüllten Prüfergebnissen,
  Abweichungsdetails und synthetischen Anlagenfotos zum direkten Ausprobieren.

Ein ZIP enthält die sechs YAML-Dateien, `package_data.sql` und optional Dateien direkt unter
`media/`. Zugelassen sind JPEG, PNG, WebP, HEIC, MP4, MOV, M4A, MP3, WAV, OGG, PDF, TXT und CSV. Andere Dateitypen,
Unterordner, absolute/relative Pfade, doppelte Dateien und zu große Einträge werden abgewiesen.
Ein leerer `media/`-Ordnereintrag ist zulässig. Alle sechs YAML-Dateien müssen YAML-Objekte
enthalten; Auswahlschemas benötigen eindeutige, nichtleere Antwortoptionen.
Doppelte YAML-Schlüssel und doppelte SQL-Antwortschlüssel werden abgewiesen.
Dateiendung und Dateisignatur müssen zusammenpassen. Diese Prüfung ist kein Virenscanner und
garantiert nicht, dass die Inhalte ungefährlich sind. Importierte Medien liegen im privaten
App-Speicher; die ZIP-Datei wird nicht in beliebige Pfade entpackt.

Paketversionen und die aus SQL geladenen Metadaten/Antwortwerte werden getrennt in Room gespeichert.
SQL wird als Datenquelle mit einer festen Grammatik eingelesen und niemals an SQLite übergeben.
Nichtleere Antwortwerte aus der SQL-Datei werden beim Start einer Kontrolle als initiale Antworten
übernommen. Kontrollantworten, Feststellungen, Fortschritt und Medienreferenzen werden lokal
gespeichert; eine bestehende Paketversion wird nicht überschrieben. Fotos, Videos, Sprachaufnahmen
und ausgewählte Dokumenttypen können lokal einer Frage oder Feststellung zugeordnet werden.
Abgeschlossene Kontrollen können als Datenexport-ZIP mit `inspection.sql` und zugehörigen Medien
über die Android-Dateiauswahl gespeichert werden. Dieser **unverschlüsselte** Export ist kein
importierbares Checklistenpaket; die Datei muss vor unbefugtem Zugriff geschützt werden.
Der Export wird zunächst im privaten App-Speicher erstellt. Schlägt das anschließende Schreiben
über den Dateianbieter fehl, kann die ausgewählte Zieldatei dennoch unvollständig sein.

## Stand und Einschränkungen

Vorhanden sind Paketimport, lokale Kontrolle, die unterstützten dynamischen Feldtypen,
Abweichungsdetails, Zusatzfeststellungen, Abschnittsvalidierung und ein Kontrollabschluss.
Die Paketformate des Prototyps sind durch das Demo-Paket und die Importtests dokumentiert.

Noch nicht umgesetzt sind die Auswertung konfigurierbarer UI-Regeln, ein echtes Backend und eine
tatsächliche Synchronisation. Für die Anzeige und fachliche Verwendung importierter Paketmedien
gibt es noch keine eigene Oberfläche. Der Mock markiert Kontrollen bewusst nicht als synchronisiert.
Handlungs- oder Prüfbedarf wird getrennt für Prüfpunkte und Zusatzfeststellungen als erfasste Angabe
gezählt; ein Bearbeitungsstatus für Maßnahmen und eine gesonderte Erfassung nachzureichender Unterlagen
fehlen noch. Unvollständige oder ungültige Antworten können nach ausdrücklicher Warnung und Bestätigung
dennoch abgeschlossen werden.
Gesamtbewertung und Nachkontrollbedarf können vor dem Abschluss ausdrücklich als Entwurf gespeichert
werden. Noch nicht gespeicherte Eingaben können bei Prozessende verloren gehen.
Medienergebnisse werden dem beim Start gewählten Prüfpunkt beziehungsweise der Feststellung
zugeordnet. Abgewiesene Aufnahmen bleiben im privaten Speicher, können aber noch nicht über die
Oberfläche wiederhergestellt werden. Laufende Sprachaufnahmen überstehen keinen Prozessabbruch;
offene Speichervorgänge werden nicht als dauerhaft ausstehend wiederhergestellt. Eine bei
Aufnahmeabbruch oder -fehler zurückgelassene Datei ist nicht zugeordnet und wird nicht exportiert.
Ein vollständiger End-to-End-Test auf Android-Geräten, eine Sicherheits- und Datenschutzfreigabe,
Zugriffskontrolle, Backup-/Wiederherstellungsstrategie und ein Betriebskonzept stehen aus.
Der Prototyp darf deshalb nicht für echte behördliche Kontrollen oder sensible Daten eingesetzt werden.
