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

- `data/parser`: ZIP-Import nach einem YAML-definierten Paketvertrag. Paketmetadaten und optionale
  Antwortwerte kommen aus der im Manifest referenzierten `package_data`-Datei. Die SQL-Datei wird
  nicht ausgeführt: Der Importer akzeptiert nur ein eng definiertes Schema und festgelegte
  `INSERT`-Anweisungen.
- `domain/model`: Paket-, Abschnitts-, Frage- und Formularmodelle; die Fachinhalte liegen im Paket.
- `data/local`: Room-Entities und DAO für Pakete, Kontrollen, Antworten, Feststellungen,
  Abschnittsstatus und Medienmetadaten.
- `ui`: Compose-Oberfläche, Navigation und ViewModel mit StateFlow.
- `sync`: vorbereiteter WorkManager-Worker; die Fake-Synchronisation überträgt keine Daten.
- `app/src/main/assets/demo_package`: importierbares Beispielpaket mit vorausgefüllten Prüfergebnissen,
  Abweichungsdetails und synthetischen Anlagenfotos zum direkten Ausprobieren.
- `app/src/main/assets/demo_working`: eigenständiges, bearbeitbares Demo-Paket mit zwei Abschnitten,
  kompakten Prüfkarten und konfigurierten Prüfpunkt-Checkboxen. Es enthält Einfachauswahl, kurze
  und längere Mehrfachauswahl, eine fachliche Checkbox und Freitext; die Antworten sind zunächst leer.

`manifest.yaml` ist der Einstiegspunkt des transportablen Paketcontainers. Ab Format `2` referenziert
das Manifest unter `structure`, `presentation` und `storage` sämtliche Vertragsdateien sowie den
Medien-Ablagepfad. Die App legt deren Namen und Ordner daher nicht selbst fest. Es wird ausschließlich
Format `2` akzeptiert; Pakete ohne deklarative Manifestpfade werden abgewiesen.

Das mitgelieferte v2-Demo-Dataset ist die abgeschlossene Beispielkontrolle
`ARGUS_INS_2026_0042` der Motocrossanlage Treuenbrietzen. Es enthält eine separate, referenzierte
Historie aus `ARGUS_INS_2025_0011`, einen Vorbereitungsauftrag für `b03_registerauszug` und ein neues
2026-Ergebnis, das nur die aktuelle Inspektionsakte befüllt. Die historische Maßnahme bleibt im
Demo unverändert mit ihrem damaligen Status `open`; der 2026-Nachweis ist kein Überschreiben der
2025-Akte.
Die abgeschlossene Demo-Akte bleibt unverändert; für eine neue Kontrolle kann stattdessen das
bearbeitbare Demo-Paket separat importiert werden. Bereits importierte Paketversionen werden nicht
überschrieben. Die aktualisierte bearbeitbare Demo trägt Paket- und Checklistenfassung `1.3` und kann
neben der bisherigen Fassung `1.0` importiert werden.
Die aktuelle Fassung `1.3` demonstriert Fragetexte mit Absätzen, Fettdruck, Kursivschrift,
einfachen Listen und einem eingebetteten Paketbild.

Zugelassen sind JPEG, PNG, WebP, HEIC, MP4, MOV, M4A, MP3, WAV, OGG, PDF, TXT und CSV. Die YAML-Dateien
können in beliebigen sicheren Unterordnern liegen. Nicht referenzierte Dateien müssen sich innerhalb
des im Manifest angegebenen Medienpfads befinden. Absolute oder traversierende Pfade, doppelte
Dateien, unzulässige Dateitypen und zu große Einträge werden abgewiesen. Alle Vertrags-YAML-Dateien
müssen YAML-Objekte enthalten; Auswahlschemas benötigen eindeutige, nichtleere Antwortoptionen.
Doppelte YAML-Schlüssel und doppelte SQL-Antwortschlüssel werden abgewiesen.
Dateiendung und Dateisignatur von Medien müssen zusammenpassen. Diese Prüfung ist kein Virenscanner
und garantiert nicht, dass die Inhalte ungefährlich sind. Importierte Medien liegen im privaten
App-Speicher; ZIP-Pfade werden niemals direkt in das Dateisystem übernommen.

`Question.question` bleibt ein String und unterstützt ausschließlich ein begrenztes,
HTML-freies Markdown-Subset: Absätze und Zeilenumbrüche, `**fett**`, `*kursiv*`, Listen mit
`- ` sowie Bilder `![Alt](package://media/datei.png)`. Externe URLs und HTML sind nicht erlaubt.
Jede Bildreferenz muss exakt einem Eintrag in `packagedMedia.archivePath` entsprechen; inline
werden nur JPEG, PNG und WebP gezeigt. Fehlende oder nicht darstellbare Referenzen werden in
der Oberfläche als Warnung ausgegeben und beim Paketimport abgewiesen. Bilddaten werden nur
nach bestehender Pfad- und Prüfsummenvalidierung begrenzt dekodiert und bleiben im privaten Speicher.

Die in `presentation.ui_definition` referenzierte YAML-Datei ist ein strikt typisierter
Präsentationsvertrag. Sie steuert Abschnittslayouts, Container, sichtbare Zusammenfassungen,
einklappbare Behördendaten und Rechtsbezüge, Folgefelder, Medienaktionen sowie Badge und Priorität.
Abschnitts- und Prüfpunkt-Overrides werden gegen die IDs der Checkliste validiert. Die Oberfläche
übersetzt die YAML-Regeln in einen unveränderlichen Renderplan; fachliche Ergebnisse und
Medienreferenzen werden nicht durch Präsentationsregeln verändert.

Die App besitzt eine responsive Hauptnavigation auf Basis der Material-3-Window-Size-Klassen:
Bei kompakter und mittlerer Breite öffnet die Menüschaltfläche einen Drawer, bei expandierter
Fensterbreite steht die Navigation dauerhaft neben dem Inhalt. Die Sidebar übernimmt Dashboard,
Kontrolllisten sowie Paket-, Import- und Synchronisationsverwaltung. Während einer aktiven oder
importierten Kontrolle ergänzt sie dynamisch die Abschnittsnavigation. Ein Abschnittseintrag
springt zum entsprechenden Abschnitt und öffnet ihn bei Bedarf. Aufbau, Reihenfolge und
Darstellungsregeln der Prüfpunkte bleiben paketdefiniert. Die angezeigten
Abschnittseinträge markieren den aktuell sichtbaren Abschnitt; beim Scrollen wird die Markierung
entsprechend aktualisiert. Außerhalb der Abschnitte ist kein Eintrag markiert. Die angezeigten
Abschnittsstatus sind die vorhandenen Bearbeitungsstatus und keine Aussage über die fachliche
Konformität. Pakete können unter `inspection.review_field_id` im Präsentationsvertrag eine
zusätzliche Checkbox „Prüfpunkt bearbeitet“ aktivieren. Der deklarierte Feldname speichert einen
Boolean getrennt von der fachlichen Antwort in den paketdefinierten Antwortdaten. Ein Häkchen
bestätigt weder Konformität noch Pflichtangaben; vorhandene Pakete ohne diese Deklaration bleiben
unverändert. In der Sidebar wird die Anzahl abgehakter Prüfpunkte pro Abschnitt angezeigt.
Bei Einfach- und Mehrfachauswahl sowie Checkboxen ist die gesamte beschriftete Zeile bedienbar;
die Auswahl wird für Bedienungshilfen als Radio- beziehungsweise Checkbox-Element bereitgestellt.
Eingaben werden während der Bearbeitung automatisch gespeichert. Der zuletzt eingegebene Wert bleibt
auch beim Einklappen eines Abschnitts und bei einer verzögerten Speicherung sichtbar. Schlägt das
Speichern fehl, kann die betroffene Eingabe am Prüfpunkt erneut gespeichert werden; bis dahin sind
Abschnittsbestätigung und Abschluss gesperrt. Noch nicht gespeicherte Eingaben liegen nur im
Arbeitsspeicher und können beim Beenden des App-Prozesses verloren gehen.

Der Feldname darf nicht mit vorhandenen fachlichen Antwortfeldern kollidieren. Beispiel:

```yaml
inspection:
  review_field_id: reviewed
```

Prüfpunkte können über `questions.defaults.layout: compact` kompakt dargestellt werden;
ein `questions.overrides.<Prüfpunkt-ID>.layout` überschreibt die Vorgabe. Ohne Angabe bleibt
`expanded` das bisherige Layout. Abschnitte werden standardmäßig flach gruppiert; jeder Prüfpunkt
steht in einer eigenen Karte. Die fachliche Antwort und konfigurierte Medienaktionen bleiben
direkt bedienbar, während Behördendaten, Freitext, Folgefelder und Anhänge unter „Details“ stehen.
Radio- und Mehrfachauswahl wird im kompakten Layout ausschließlich anhand des Schematyps als
umlaufende Auswahl-Chips dargestellt; Textlänge oder Optionsanzahl beeinflussen die Auswahl des
Steuerelements nicht. Pflichtwarnungen, Speicherfehler und vorhandene Anhänge bleiben auch bei
geschlossenen Details sichtbar.

Die Startseite ist als lokales Dashboard aufgebaut. Sie zeigt den Arbeitsstand, laufende Kontrollen,
startbereite Pakete, zuletzt abgeschlossene Kontrollen und den derzeit nicht konfigurierten
Synchronisationsstatus. Direkte Aktionen bleiben kontextbezogen; die Hauptnavigation liegt
ausschließlich in der Sidebar. Die lokale Kontrollübersicht bietet Suche nach Aktenzeichen,
Kontroll- oder Paket-ID, Paketname,
Anlage und Ort sowie Filter für laufende, abgeschlossene und nicht synchronisierte Kontrollen.
Die Startseitenaktionen öffnen jeweils den passenden Filter; alle Filter lassen sich in der
Übersicht wechseln. Importierte abgeschlossene Paketakten bleiben unter „Checklistenpakete“
erreichbar und werden nicht als lokale Kontrollen ausgegeben. Der Synchronisationsfilter weist
darauf hin, dass die Synchronisation im Prototyp noch keine Daten überträgt.
In der Paketübersicht lassen sich vorbereitete Pakete und abgeschlossene Akten filtern sowie nach
Paket- oder Kontroll-ID, Name, Anlage, Ort und Genehmigung suchen. Nicht lesbare lokale Paketdaten
werden mit Paket-ID und Fehlerhinweis angezeigt statt stillschweigend ausgeblendet. „Neue Kontrolle
starten“ öffnet die Übersicht mit dem Filter für bearbeitbare Pakete.

Das Manifest kann unter `structure.section_contexts` pro Abschnitt separat referenzierte
`history`- und `pre_assignment`-YAML-Dateien definieren. Ihre Abschnitts- und Prüfpunkte-IDs
werden gegen die Checkliste validiert. Historische Feststellungen und Maßnahmen bleiben explizit
`historical_only`; vorbereitete Prüfschwerpunkte erzeugen keine initialen Antworten. In der
Oberfläche erscheinen sie als auffälliger, konfigurierbar einklappbarer Hinweis.
Optional kann das Manifest unter `structure.measure_updates` eine Maßnahmenfortschreibungsdatei
referenzieren. Fortschreibungen sind eigenständige Ereignisse mit stabiler ID; sie verändern weder
die ursprüngliche Maßnahme noch ihren historischen Status. `verified_closed` benötigt einen Nachweis.
Bei Paketverweisen (`package://...`) wird zusätzlich geprüft, dass die referenzierte Mediendatei im ZIP
vorhanden ist. Die UI zeigt historischen und abgeleiteten aktuellen Status nebeneinander an.

Das importierte ZIP wird unverändert und schreibgeschützt im privaten App-Speicher abgelegt. Sein
SHA-256-Hash und Pfad werden in Room indiziert; die Room-Daten sind lediglich eine abgeleitete
Arbeitskopie. Paketversionen und die aus SQL geladenen Metadaten/Antwortwerte werden getrennt in Room
gespeichert.
Beim Upgrade vorhandene Room-Pakete ohne Original-ZIP werden nicht mehr als importierbare Pakete
angeboten und müssen über ihr originales ZIP erneut importiert werden.
SQL wird als Datenquelle mit einer festen Grammatik eingelesen und niemals an SQLite übergeben.
Nichtleere Antwortwerte aus der SQL-Datei werden beim Start einer Kontrolle als initiale Antworten
übernommen. Kontrollantworten, Feststellungen, Fortschritt und Medienreferenzen werden lokal
gespeichert; eine bestehende Paketversion wird nicht überschrieben. Fotos, Videos, Sprachaufnahmen
und ausgewählte Dokumenttypen können lokal einer Frage oder Feststellung zugeordnet werden.
Abgeschlossene Kontrollen können über die Android-Dateiauswahl als versiegelte Inspektionsakte
exportiert werden. Das ZIP enthält die ursprünglichen Paketdefinitionen, die Prüfergebnisse,
zugehörige Medien und Integritätsprüfsummen. Es kann wieder importiert, aber nicht als neue
Kontrolle gestartet werden. Der Export ist **unverschlüsselt** und muss vor unbefugtem Zugriff
geschützt werden.
Importierte abgeschlossene Akten lassen sich in der Paketverwaltung schreibgeschützt ansehen;
Abschnitte, Antworten, Prüfstatus, Zusatzfeststellungen und Mediennamen sind dort sichtbar.
JPEG-, PNG- und WebP-Bilder aus Paketmedien und lokalen Kontrollanhängen können nach
Integritätsprüfung direkt in der App angesehen werden. Andere Dateien und Bilder können nach
ausdrücklicher Bestätigung über eine andere App geöffnet werden. Für Anhänge ohne gespeicherte
Prüfsumme ist das Öffnen nicht möglich.
Diese App erhält Lesezugriff und kann den Inhalt kopieren oder weitergeben; Dateiinhalt und
empfangende App sind daher entsprechend zu prüfen.
Ist bei der Kontrolle keine prüfende Person angegeben, bleibt diese Angabe auch im Export leer;
sie wird nicht durch einen erfundenen Namen ersetzt.
Der Export wird zunächst im privaten App-Speicher erstellt. Schlägt das anschließende Schreiben
über den Dateianbieter fehl, kann die ausgewählte Zieldatei dennoch unvollständig sein.

## Stand und Einschränkungen

Vorhanden sind Paketimport, lokale Kontrolle, die unterstützten dynamischen Feldtypen,
Abweichungsdetails, Zusatzfeststellungen, Abschnittsvalidierung und ein Kontrollabschluss.
Die Paketformate des Prototyps sind durch das Demo-Paket und die Importtests dokumentiert.

Noch nicht umgesetzt sind die Auswertung konfigurierbarer UI-Regeln, ein echtes Backend und eine
tatsächliche Synchronisation. Andere Paketmedien als JPEG, PNG und WebP werden extern geöffnet;
eine fachliche Bearbeitung von Paketmedien gibt es noch nicht. Der Mock markiert Kontrollen bewusst nicht als synchronisiert.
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
