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

## CI und Releases

Die GitHub-Action `Android CI` prüft Pushes und Pull Requests mit Unit-, Lint- und
Pixel-9-Instrumentationstests. Täglich um 02:17 UTC veröffentlicht sie nach erfolgreicher Prüfung ein
datiertes **Debug-Prerelease** mit APK, parser-validierten Content-Paketen und SHA-256-Dateien. Ein
manuell aktivierter `publish_nightly`-Lauf ist ebenfalls möglich.

Tags nach dem Muster `v*` starten das signierte Produktionsrelease. Dafür müssen die
Repository-Secrets `ARGUS_KEYSTORE_BASE64`, `ARGUS_KEYSTORE_PASSWORD`, `ARGUS_KEY_ALIAS` und
`ARGUS_KEY_PASSWORD` gesetzt sein. Die Pipeline setzt VersionName aus dem Tag ohne `v` und einen
monoton steigenden VersionCode aus `10000 + GitHub-Run-Nummer`, verifiziert die APK-Signatur mit
`apksigner` und veröffentlicht
APK, Content-Pakete und Prüfsummen gemeinsam im GitHub-Release.
Der Veröffentlichungsjob verwendet die GitHub-Environment `production`; dort kann eine verpflichtende
Freigabe eingerichtet werden. Vor Veröffentlichung gleicht CI Paketname, VersionName und
VersionCode des erzeugten APK direkt gegen den Release-Tag und die Run-Nummer ab.

Die installierte App prüft stabile `v*`-Releases eigenständig. Nur Assets mit
`argus-<version>-<versionCode>.apk` und gleichnamiger `.sha256` werden akzeptiert. ARGUS erzwingt
höheren VersionCode, identischen Paketnamen/VersionName und dieselbe Release-Signatur wie die
installierte App. Das geprüfte APK wird über `PackageInstaller` an Android übergeben; die Installation
bleibt immer eine sichtbare Benutzerbestätigung. Nightly- und Debug-Releases werden nicht als
Produktiv-Update angeboten.

## Komponenteninstallation

Beim ersten Dashboard-Start prüft ARGUS ohne vollständigen Download, ob das unter
`installers/manifest.yaml` festgelegte LiteRT-LM-Modell und passende GitHub-Release-Pakete verfügbar
sind. Das bevorzugte Qwen3-0.6B-Modell ist revisionsgebunden, etwa 585 MiB groß, unter Apache-2.0
verfügbar und wird vor jeder
Installation per SHA-256 verifiziert. Der Download startet nie stillschweigend: Größe, mobile
Datennutzung und Modelllizenz müssen ausdrücklich bestätigt werden. „Später / offline weiter“
bleibt persistent und blockiert keine App-Funktion.

Teil-Downloads liegen als private `.part`-Dateien im App-Cache und können nach Abbruch über die
Verwaltungsseite „Installationen“ fortgesetzt werden. HTTPS-Ziele, exakte Größen, HTTP-Range-Antworten
und SHA-256-Prüfsummen werden erzwungen. Release-Pakete müssen als `*.arguspkg.zip` veröffentlicht
werden und eine gleichnamige `.sha256`-Begleitdatei besitzen. Sie durchlaufen nach dem Download den
regulären, strikt validierenden ARGUS-Paketimport. Ohne Netzwerk oder ohne veröffentlichtes Release
bleibt die App offline nutzbar; derzeitige Nichtverfügbarkeit wird als solches angezeigt.

Das stabile Content-Release `content-v1.0.0` enthält zwei parser-validierte Pakete:
`argus-agent-skills-1.0.arguspkg.zip` für lokale, zitationspflichtige Skill-Overlays und
`argus-bimschg-law-1.0.arguspkg.zip` für BImSchG, AwSV, DüV, 12. BImSchV, TA Luft 2021 und TRAS 120.
ARGUS erkennt und installiert mehrere passende Assets desselben GitHub-Releases.

Größere Modelle können zusätzlich über den SHA-256-gesicherten Modellimport für den Diagnosebenchmark
installiert werden. Der bevorzugte Erststartkandidat Qwen3-0.6B bleibt dabei unabhängig von bereits
installierten Vergleichsmodellen wie Gemma 4 E2B.

## LiteRT-LM-Diagnose (Phase 0)

Debug-Builds enthalten unter „Verwaltung → LiteRT-LM-Benchmark“ eine ausschließlich lokale
CPU-Diagnose. Die App bündelt kein Modell und sendet weder Prompts noch ARGUS-Daten an einen Dienst.
Der gepinnte Installer lädt ein Modell ausschließlich nach Bestätigung herunter; alternativ kann ein
Betreiber über die Android-Dateiauswahl oder durch ADB ein `.litertlm`-Modell in
`filesDir/models` bereitstellen. Importierte Modelle bleiben im privaten
App-Speicher, werden auf 8 GiB begrenzt und vor dem atomaren Umbenennen gegen eine vom Betreiber
angegebene SHA-256-Prüfsumme verifiziert. Die geprüfte Prüfsumme wird als private, vertrauenswürdige
Sidecar-Datei `<modell>.sha256` gespeichert; Katalog und Benchmark lesen sie statt eine neue
Prüfsumme anzunehmen. Ein Modell kann den Benchmark ohne diese Sidecar nicht starten. Beim Löschen
werden Modell und Sidecar gemeinsam entfernt. Manuell per ADB bereitgestellte Modelle benötigen
ebenfalls eine dazugehörige Sidecar mit exakt 64 kleinen hexadezimalen Zeichen und optionalem
Zeilenumbruch.

Der Benchmark verwendet nur feste harmlose Testprompts. Er misst Initialisierung, Zeit bis zum
ersten Token und näherungsweise Tokenraten sowie einen synthetischen, nicht ausführenden
Tool-/JSON-Auswahltest. Jedes Ergebnis enthält außerdem Modell-SHA-256 und -Dateigröße, App-Version,
Gerät, Android-API, ABI, RAM-Freiraum, Laufzeit, Zeitstempel und Suite-Version. Ergebnisse werden nur
im privaten Verzeichnis `files/ai-benchmarks` als JSONL geführt. Der Verlauf ist auf 100 Einträge
und 2 MiB begrenzt und kann in der Debug-Oberfläche gelöscht oder als JSONL exportiert werden.

Die Rangmatrix vergleicht ausschließlich den jeweils jüngsten Lauf pro Modell auf dem aktuellen
Gerät mit derselben Suite-Version. Eine rein lokale, deterministische Policy vergibt Punkte nur,
wenn alle harten Gates erfüllt sind: vertrauenswürdige Prüfsumme, bekannte Modellgröße,
abgeschlossene Initialisierung, TTFT, positiver Decode-Durchsatz, gültiges JSON und Auswahl des
erwarteten Tools. Fehlen Läufe oder sind alle gesperrt, gibt es keinen Gewinner. Die Matrix ist nur
Diagnose und trifft ausdrücklich keine automatische Produktiv-Modellauswahl.

Auf einem verwalteten Pixel 9 API 36 wurden mit LiteRT-LM 0.20.1 vollständige Serienläufe des
Hugging-Face-Modells `gemma-4-E2B-it.litertlm` ausgeführt. Initialisierung und erster Token waren
verfügbar; die strikten End-to-End-Gates für exakte Ausgabe, strukturiertes JSON und Tool-Auswahl
wurden nicht erfüllt. Daher wurde keine automatische Produktiv-Modellauswahl aktiviert. Die
Ergebnisse des x86_64-Emulators sind Gerätebenchmarks und nicht auf physische arm64-Hardware
übertragbar.

Dieser Benchmark-Eintrag existiert nur in der Debug-Navigation. Die LiteRT-LM-Laufzeit und die
nativen Dateien werden auch in Release-Builds ausgeliefert, damit die persistente lokale
Assistenzfläche in der regulären App nutzbar ist.

Der Debug-Benchmark unterstützt ausschließlich `arm64-v8a` und `x86_64`. LiteRT-LM 0.20.1 wird
unter Apache-2.0 vertrieben; Hinweise zu Laufzeit- und Modelllizenzen stehen in
[`THIRD_PARTY_NOTICES.md`](THIRD_PARTY_NOTICES.md).

## Lokaler agentischer Assistent (Phase 1)

Der ARGUS-Assistent ist als persistente Eingabeleiste am unteren Rand in jeder Hauptansicht
integriert. Oberhalb davon erscheinen bei Bedarf Gesprächsblasen, Arbeitsanimation, recherchierte
Quellen und editierbare Entwürfe, ohne den laufenden Prüfprozess zu verdecken. Er arbeitet mit dem
Paket der aktuell ausgewählten Kontrolle. Die deterministische, embeddingfreie Suche nutzt
Paketwissen, Abschnitte, Fragen und Tag-Beschriftungen. LiteRT-LM erhält nur eine eng begrenzte
Tool-Liste: Wissenssuche, Fragensuche, Tag-Liste und eine datensparsame Kontrollübersicht.
Schreibzugriffe, Abschluss, Löschung, DAOs, Netzwerk und Cloud sind für diese Tools nicht vorhanden.
Für normale Rechercheantworten führt ARGUS erlaubte Read-only-Tools deterministisch vor der
Modellanfrage aus. Das Modell erhält nur begrenzte lokale Evidenz und formuliert unstrukturierte
Kurztexte; jeder Absatz muss anschließend durch die tatsächlich abgerufenen Quellen belegt sein.
Vorschlags- und Tool-Agent-Ausgaben bleiben dagegen im strikten JSON-/Tool-Gate.

Die Oberfläche importiert, löscht oder speichert über den Assistenten weder Modelle noch Antworten.
Prompts und Antworten bleiben nicht persistent. Ohne installiertes beziehungsweise nutzbares
Modell wird keine KI-Antwort erzeugt. Sachliche Antworten werden verworfen, wenn das Modell keine
oder eine nicht aus den tatsächlichen Tool-Ergebnissen stammende Zitier-ID liefert. Bei einer
Enthaltung bleiben Zitate leer. Die Ausgabe darf die lokale Wissensbasis nicht durch erfundene
Normen oder Quellen ergänzen; insbesondere ersetzt sie weder Genehmigungsbescheid noch fachrechtliche
Prüfung. Vorschläge werden erst nach bearbeitbarer Prüfung und separater Benutzerbestätigung
gespeichert.

## Aufbau

- `data/parser`: ZIP-Import nach einem YAML-definierten Paketvertrag. Paketmetadaten und optionale
  Antwortwerte kommen aus der im Manifest referenzierten `package_data`-Datei. Die SQL-Datei wird
  nicht ausgeführt: Der Importer akzeptiert nur ein eng definiertes Schema und festgelegte
  `INSERT`-Anweisungen.
- `domain/model`: Paket-, Abschnitts-, Frage- und Formularmodelle; die Fachinhalte liegen im Paket.
- `data/local`: Room-Entities und DAO für Pakete, Kontrollen, Antworten, Feststellungen,
  Abschnittsstatus und Medienmetadaten.
- `ui`: Compose-Oberfläche, Navigation und ViewModel mit StateFlow.
- `sync`: backendneutraler Synchronisationsvertrag, lokale Outbox und vorbereiteter
  WorkManager-Worker. Die gebundene Fake-Implementierung überträgt keine Daten.
- `app/src/main/assets/demo_package`: importierbares Beispielpaket mit vorausgefüllten Prüfergebnissen,
  Abweichungsdetails und synthetischen Anlagenfotos zum direkten Ausprobieren.
- `app/src/main/assets/demo_working`: eigenständiges, bearbeitbares Demo-Paket mit zwei Abschnitten,
  kompakten Prüfkarten und konfigurierten Prüfpunkt-Checkboxen. Es enthält Einfachauswahl, kurze
  und längere Mehrfachauswahl, eine fachliche Checkbox und Freitext sowie paketdefinierte
  Kategorien, Tags, Filter und Suche; die Antworten sind zunächst leer.

`manifest.yaml` ist der Einstiegspunkt des transportablen Paketcontainers. Ab Format `2` referenziert
das Manifest unter `structure`, `presentation` und `storage` sämtliche Vertragsdateien sowie den
Medien-Ablagepfad. Die App legt deren Namen und Ordner daher nicht selbst fest. Es wird ausschließlich
Format `2` akzeptiert; Pakete ohne deklarative Manifestpfade werden abgewiesen.

Das optionale Manifestfeld `structure.knowledge` kann eine paketgebundene `knowledge.yaml`
referenzieren. Die Datei enthält streng validierte, unveränderliche Wissensfakten mit Quelle,
Anwendbarkeit, Autoritätsstufe, Vertrauenskategorie, Nachweishinweisen und vorhandenen
Prüfpunkt-Referenzen. Externe HTTPS-Quellen sind nur Metadaten; ARGUS ruft sie weder ab noch
spiegelt sie. Vorhandene Pakete ohne Wissensbasis bleiben gültig. Die bearbeitbare Biogas-Demo
verwendet amtliche Primärquellen als Recherchebasis und kennzeichnet den Genehmigungsbescheid
explizit als standortspezifischen Platzhalter. Standortbezogene Genehmigungsbedingungen dürfen
nicht aus allgemeinen Fakten abgeleitet werden.

Optional kann `structure.skills` auf eine paketgebundene `skills.yaml` mit Schema-Version `1.0`
verweisen. Diese Skills sind ausschließlich eingeschränkte Overlays zu einem vertrauenswürdigen,
app-eigenen Agent-Skills-Paket. Das Paket liegt unter
`app/src/main/assets/skills/`, besitzt ein versioniertes `manifest.yaml` und verwendet Ordner mit
`SKILL.md`-Frontmatter gemäß dem Agent Skills-Format. Es ist schreibgeschützt, offline und enthält
keine ausführbaren Skripte. Paket-Skills referenzieren ihren globalen Basisskill über `base_skill`.
Fehlt das Feld in einem älteren Paket, wird abhängig vom Ausgabeformat eine sichere bestehende
Basis gewählt.

Das daneben liegende versionierte `tool-manifest.yaml` definiert JSON-Schemata, Auth-Scope und
Side-Effect-Klasse für die registrierten Read-only- und Proposal-only-Tools. Skills dürfen nur diese
IDs verwenden; beliebige Funktionen, Skripte und Schreibwerkzeuge werden nicht registriert. Proposal-
Werkzeuge erzeugen ausschließlich zitationsgebundene Entwürfe im aktuellen Antwort-Snapshot und
rufen keine Datenbank an. Feststellungen und Nachbearbeitungen können erst nach Bearbeitung und
einer separaten Bestätigung durch die prüfende Person in bestehende Eingabemethoden übernommen
werden; ein Kontrollwechsel macht den Entwurf ungültig. Effektive
Tools sind die Schnittmenge aus globaler und paketlokaler Auswahl, Budgets werden auf Minimum
reduziert und Zitationspflicht bleibt bestehen. Ein Paket kann weder schreibende Werkzeuge noch
einen Proposal-Modus hinzufügen, wenn seine globale Basis dies nicht erlaubt. Global-Regeln werden
lazy geladen und globale sowie paketbezogene Richtlinien dem Modell in privilegierter bzw.
untrusted Reihenfolge übergeben. Kann das globale Paket nicht geladen werden, ist die Ausführung
fail-closed gesperrt. Bestehende Pakete ohne `skills.yaml` bleiben gültig.

Das mitgelieferte v2-Demo-Dataset ist die abgeschlossene Beispielkontrolle
`ARGUS_INS_2026_0042` der Motocrossanlage Treuenbrietzen. Es enthält eine separate, referenzierte
Historie aus `ARGUS_INS_2025_0011`, einen Vorbereitungsauftrag für `b03_registerauszug` und ein neues
2026-Ergebnis, das nur die aktuelle Inspektionsakte befüllt. Die historische Maßnahme bleibt im
Demo unverändert mit ihrem damaligen Status `open`; der 2026-Nachweis ist kein Überschreiben der
2025-Akte.
Die abgeschlossene Demo-Akte bleibt unverändert; für eine neue Kontrolle kann stattdessen das
bearbeitbare Demo-Paket separat importiert werden. Bereits importierte Paketversionen werden nicht
überschrieben. Die aktualisierte bearbeitbare Demo trägt Paket- und Checklistenfassung `1.4` und kann
neben der bisherigen Fassung `1.0` importiert werden.
Die aktuelle Fassung `1.4` demonstriert eine fiktive BImSchG-Biogasanlage mit Betriebsbereichen,
Genehmigung, Nebenbestimmungen, Nachweisen und Abweichungen. Fragetexte verwenden Absätze, Fettdruck,
Kursivschrift, Listen, ein eingebettetes Paketbild sowie Kategorien direkt in `checklist.yaml`.
Ihre Wissensbasis zeigt die verknüpften Rechts- und Fachquellen einklappbar in aktiven und
archivierten Kontrollen; der Tagfilter begrenzt aktive Wissenseinträge auf sichtbare Prüfpunkte.
Der Hinweis „Wissensbasis, keine Rechtsberatung; aktuellen Bescheid und Rechtsstand prüfen.“
ist Teil der Darstellung. Produktiv verwendete Bescheid- und Standortangaben müssen ersetzt und
fachrechtlich geprüft werden.

Die optionale Liste `tag_categories` in `checklist.yaml` definiert Kategorien und Tags direkt am
Prüfkonzept; Fragen referenzieren sie als `kategorie.tag`. `multi_select` steuert, ob mehrere Tags
einer Kategorie erlaubt sind.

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
starten“ öffnet die Übersicht mit dem Filter für bearbeitbare Pakete. Mit „Leere Paketvorlage
exportieren“ lässt sich eine direkt importierbare v2-Vorlage erzeugen. Sie enthält eine
ausführliche Anleitung unter `media/ANLEITUNG.txt`; nach dem Ersetzen der dort markierten IDs und
Inhalte müssen die Dateien wieder als flaches ZIP verpackt und über den normalen Paketimport
validiert werden.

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
Zusatzfeststellungen müssen bei ihrer Erfassung einem Paketabschnitt zugeordnet werden. Solange
eine Kontrolle offen ist, können Feststellungen bearbeitet oder nach Bestätigung gelöscht werden.
Feststellungen mit verknüpften Medien oder Nachbearbeitungen werden vor versehentlichem Löschen
geschützt. Bei der Bearbeitung bleiben Erstellungsdatum und -person erhalten; der Änderungszeitpunkt
wird mit in die Inspektionsakte exportiert. Altbestände ohne Abschnitt bleiben zur Anzeige lesbar
und erhalten beim ersten Speichern eine gültige Abschnittszuordnung. Beim Anlegen, Bearbeiten,
Verschieben oder Löschen einer Feststellung wird die Bestätigung jedes betroffenen Abschnitts
zurückgesetzt und muss vor dem Abschluss erneut erfolgen.
Abgeschlossene Kontrollen können über die Android-Dateiauswahl als versiegelte Inspektionsakte
exportiert werden. Das kanonische ZIP enthält die ursprünglichen Paketdefinitionen, die Prüfergebnisse,
zugehörige Medien und Integritätsprüfsummen. Es kann wieder importiert, aber nicht als neue
Kontrolle gestartet werden. Neben der weiterhin ausdrücklich als **unverschlüsselt** bezeichneten
ZIP-Option steht der passwortgeschützte Export als portierbare `.argus`-Datei zur Verfügung.
Die `.argus`-Datei ist ein versionierter binärer Umschlag mit AES-256-GCM um das vollständig
validierte, unveränderte kanonische ZIP; das ZIP-Format selbst wird nicht verändert. Das Passwort
wird ausschließlich im Arbeitsspeicher verwendet und ist nicht wiederherstellbar. Auch geschützte
Dateien und ihre Passwörter müssen sicher verwahrt werden. Beim Import erkennt die App ZIP und
geschützte `.argus`-Pakete automatisch und fragt erst beim geschützten Format nach dem Passwort.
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
Aufnahmen werden vor dem Öffnen von Kamera, Video oder Sprachrekorder als offene Medienaktion
vorgemerkt. Nicht leere Dateien aus abgebrochenen oder unterbrochenen Aufnahmen bleiben dadurch
nach einem Neustart unter „Medienwiederherstellung“ auffindbar. Dort können sie erneut einem
vorhandenen Prüfpunkt ihrer ursprünglichen Kontrolle zugeordnet oder verworfen werden. Vor der
Zuordnung gelten dieselben Ziel-, Größen-, Dateityp- und Prüfsummenregeln wie bei regulären
Aufnahmen. Nicht zugeordnete Dateien werden nicht exportiert; abgeschlossene Kontrollen können
nur verworfen, aber nicht mehr verändert werden. Leere Abbruchdateien werden beim nächsten
Abgleich bereinigt. Foto- und Videoaufnahmen werden über die systemseitigen Android-Verträge
erfasst und benötigen deshalb keine Kamera-Berechtigung der App. Sprachnotizen benötigen die
Mikrofonberechtigung. Wird diese abgelehnt, bietet die App abhängig vom Android-Berechtigungszustand
eine erneute Anfrage oder den direkten Weg zu den App-Einstellungen an; Abbrechen bleibt möglich.
Ändert sich während der Berechtigungsabfrage die ausgewählte beziehungsweise schreibbare Kontrolle,
wird die alte Aufnahme ausdrücklich als veraltet verworfen und nicht gestartet.

## App-Sperre

Die Oberfläche startet gesperrt und wird nach mindestens zwei Minuten im Hintergrund erneut durch
Android BiometricPrompt beziehungsweise die Geräteanmeldung geschützt. Kurze Unterbrechungen durch
Kamera-, Dokument- oder Systemdialoge bleiben innerhalb dieses Zeitfensters nutzbar. Vor dem Export
einer Inspektionsakte oder des Diagnoseberichts ist jeweils eine neue Gerätebestätigung erforderlich.
Ohne eingerichtete Geräte- oder biometrische Anmeldung bleibt die App gesperrt und verweist auf die
Android-Sicherheitseinstellungen. Das Aktivitätsfenster wird für Screenshots, Bildschirmaufnahmen
und Vorschauinhalte im App-Umschalter als sicher markiert. Abbruch und fehlgeschlagene Erkennung
legen die Anwendung nicht offen.

Nur in Debug-Builds ist die App-Sperre standardmäßig deaktiviert und kann unter
„Verwaltung → Diagnose“ persistent ein- oder ausgeschaltet werden. Release-Builds ignorieren diese
Entwicklereinstellung und erzwingen die Sperre.

Diese App-Sperre ist ausschließlich ein Zugriffsgate vor der Oberfläche. Phase 4A verschlüsselt
Room-Daten, Medien oder temporäre Dateien nicht. Nur der ausdrücklich gewählte geschützte
Export wird verschlüsselt; die unverschlüsselte ZIP-Option bleibt verfügbar. Die Sperre verändert
weder die Android-Backupliste noch ersetzt sie Gerätesicherheit, sichere Entwicklung oder einen
produktiven Sicherheitsnachweis.

## Datensicherung und Wiederherstellung

Unter „Verwaltung → Datensicherung“ kann eine verschlüsselte `.argusbackup`-Datei erstellt oder
wiederhergestellt werden. Sie enthält einen konsistenten SQLite-Snapshot der Room-Daten sowie die
kanonischen Paket-ZIPs und Paket-/Kontrollmedien. Manifest, Größen, Prüfsummen, ZIP-Pfade,
Room-Schema und SQLite-Integrität werden vor dem Wiederherstellen geprüft. Der Container wird mit
dem versionierten AES-256-GCM-Envelope und einem nutzerseitig vergebenen Passwort geschützt;
Passwörter können nicht wiederhergestellt werden.

Die Wiederherstellung wird in privaten, ziel-dateisystemnahen Staging-Bereichen vorbereitet und
erst beim nächsten Prozessstart atomar übernommen. Originale werden bis zum erfolgreichen Abschluss
als Rollback erhalten. Bei unterbrochener oder fehlerhafter Installation bleibt die App im
Sicherheitszustand und die nächste Prüfung versucht weder eine unvollständige noch eine still
teilweise Wiederherstellung zu akzeptieren. Cache, Diagnosen und temporäre Exportdateien sind nicht
Teil der Sicherung.

## Stand und Einschränkungen

Die App speichert begrenzte lokale Betriebsdiagnosen für ausgewählte Import-, Speicher-, Medien-,
Abschluss- und Exportvorgänge. Unter „Verwaltung → Diagnose“ können diese eingesehen, gelöscht oder
ausdrücklich als ZIP exportiert werden. Der Bericht enthält ausschließlich betriebliche Metadaten,
keine Antworten, Nutzer-, Kontroll- oder Paket-IDs, Medieninhalte oder Dateipfade. Er umfasst nur
allgemeine Versions-, Datenbankschema-, Android-API- und ABI-Angaben. Der Export erfolgt nur nach
bewusster Auswahl eines Ziels durch die nutzende Person.

Vorhanden sind Paketimport, lokale Kontrolle, die unterstützten dynamischen Feldtypen,
Abweichungsdetails, Zusatzfeststellungen, Abschnittsvalidierung und ein Kontrollabschluss.
Die Paketformate des Prototyps sind durch das Demo-Paket und die Importtests dokumentiert.

Beim Kontrollabschluss werden versiegelte Revision und eine stabile lokale Outbox-Operation
atomar erzeugt. Der Worker kann eine solche Operation explizit verarbeiten, es gibt aber keine
automatische Zeitplanung. Die Nutzlast ist ausschließlich das kanonische, versiegelte ARGUS-ZIP;
Metadaten enthalten Versions-, Hash-, Größen- und Medienangaben, keine externen Servermeldungen.
Versuche, typisierte Ablehnungs- und Konfliktergebnisse sowie Wiederholungszeitpunkte bleiben lokal.
`accepted` setzt die Kontrolle auf synchronisiert; `not_configured` bleibt lokal ausstehend und wird
nicht in einer Schleife wiederholt.

Noch nicht umgesetzt sind Endpunkte, Zugangsdaten, Retrofit-Dienste, ein echtes Backend und eine
tatsächliche Übertragung. Abschnitts-,
Prüfpunkt- und Medienaktionen werden dagegen aus dem paketdefinierten Präsentationsvertrag ausgewertet.
Andere Paketmedien als JPEG, PNG und WebP werden extern geöffnet;
eine fachliche Bearbeitung von Paketmedien gibt es noch nicht. Der Mock markiert Kontrollen bewusst nicht als synchronisiert.
Maßnahmen und nachzureichende Unterlagen werden als strukturierte Nachbearbeitungen mit Status,
Verantwortlichen, Frist und Nachweis erfasst. Offene oder eingereichte Nachbearbeitungen erscheinen
als Abschlusswarnung. Unvollständige oder ungültige Antworten können nach ausdrücklicher Warnung
und Bestätigung dennoch abgeschlossen werden; nicht zugeordnete Medien müssen dagegen vorher
zugeordnet oder verworfen sein.
Gesamtbewertung und Nachkontrollbedarf können vor dem Abschluss ausdrücklich als Entwurf gespeichert
werden. Prüfpunkteingaben werden vor der Übernahme in die kanonischen Antwortdaten dauerhaft in
Room vorgemerkt. Nach einem Prozessabbruch werden solche Werte wieder angezeigt und automatisch
erneut gespeichert; schlägt die Übernahme fehl, bleibt die Eingabe sichtbar und kann erneut
gespeichert werden. Kontrollen mit noch journalisierten Eingaben können nicht abgeschlossen werden.
Journalisierte Entwürfe werden nicht in die versiegelte Inspektionsakte exportiert. Ein Prozessabbruch
vor Abschluss des ersten lokalen Journal-Schreibvorgangs kann weiterhin zum Verlust der letzten
unmittelbar eingegebenen Änderung führen.
Aktenzeichen, Kontrollanlass, kontrollierende Person, Behörde beziehungsweise Organisation,
Betriebszustand, Betreibervertretung und verantwortliche Person vor Ort können bis zum Abschluss
in der Kontrollübersicht korrigiert werden. Kennungen von Kontrolle, Paket, Checkliste, Anlage und
Gerät sowie Status und fachliche Bewertung bleiben dabei unverändert. Nach dem Abschluss ist die
Inspektionsakte versiegelt und diese Metadaten sind unveränderlich. Das Speichern schützt mit dem
ursprünglichen Änderungszeitpunkt gegen gleichzeitige oder zwischenzeitliche Änderungen.
Medienergebnisse werden dem beim Start gewählten Prüfpunkt beziehungsweise der Feststellung
zugeordnet. Bis zum Kontrollabschluss kann die Zuordnung eines gespeicherten Anhangs korrigiert
werden; Dateiinhalt, Dateiname, Prüfsumme, Aufnahmezeit, Person und Gerät bleiben unverändert.
Dabei werden die Bestätigungen der bisher und neu betroffenen Abschnitte zurückgesetzt.
Vorübergehend abgewiesene oder unterbrochene Aufnahmen können unter
„Medienwiederherstellung“ erneut einem Prüfpunkt der ursprünglichen, noch offenen Kontrolle
zugeordnet oder verworfen werden. Technisch unvollständige Video- oder Audiodateien nach einem
harten Prozessabbruch sind nicht automatisch in eine abspielbare Datei rückführbar. Offene
Speichervorgänge werden nicht als dauerhaft ausstehend wiederhergestellt. Noch nicht zugeordnete
Dateien werden nicht exportiert.
Ein vollständiger End-to-End-Test auf Android-Geräten, eine Sicherheits- und Datenschutzfreigabe,
Zugriffskontrolle, organisationsseitige Schlüssel-/Passwortverwaltung, at-rest-Verschlüsselung der
aktiven Room-/Medien-Arbeitskopie und ein Betriebskonzept stehen aus.
Der Prototyp darf deshalb nicht für echte behördliche Kontrollen oder sensible Daten eingesetzt werden.
