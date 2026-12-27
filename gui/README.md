# ArchX GUI

Compose Desktop. Alles ist in kleine Bausteine geteilt, damit man das Aussehen schnell umbauen kann.

## Starten

```
cd gui
./gradlew run --args="46100"      # mit Master bzw. tools/fake_master.py
./gradlew run --args="--demo"     # lokale Demo-Show, kein Master nötig
./gradlew run --args="--gallery"  # alle Bausteine einzeln
```

## Aufbau

- `ui/theme/Palette.kt` – alle Farben und Formen an einer Stelle. Die Oberfläche ist grau, bunt ist nur Licht: Kanalwerte über `Palette.attribute()`, Lampenfarben und Zustände (`Ok`, `Warn`, `Danger`). `Primary` ist die helle Fläche für Haupttasten und Auswahl, `Mixed` steht für unterschiedliche Werte
- Gestaltung: durchscheinende Karten (`Modifier.card()`) auf dunklem Grund mit schwachen Lichtflecken (`Backdrop`). Drei Formen: `CardShape`, `InnerShape` für Flächen in einer Karte, `ControlShape` (Pille) für Tasten und Eingaben. Schrift ist Geist (OFL, Lizenz liegt bei `resources/fonts`), Outfit nur im Schriftzug
- `ui/components/Icons.kt` – gezeichnete Symbole (`Glyph`) statt Schriftzeichen
- Aufbau wie an einem Lichtpult: `ui/TopBar.kt` oben mit Grand Master, Blackout und den ausklappbaren Teilen, `ui/ViewBar.kt` links mit nummerierten Ansichten (F1 bis F12), `ui/Belts.kt` rechts mit Reglern für die Auswahl, `ui/CommandBar.kt` und `ui/PlaybackBar.kt` unten. Nur die Mitte wechselt mit der Ansicht
- Pools (`components/Pool.kt`): feste, nummerierte Plätze für Fixtures, Gruppen und Presets. Tippen nimmt dazu oder heraus. Record oder Löschen vorwählen, dann auf den Platz tippen (`Verb` in `ui/Console.kt`, Verhalten der Gruppenplätze in `modules/Actions.kt`)
- Programmer (`panel/Programmer.kt`): jeder von Hand gesetzte Wert merkt sich, was vorher galt. Clear hebt erst die Auswahl auf, dann gibt es die Werte zurück. Alles in der Oberfläche setzt Werte über `ctx.programmer`, nie direkt am Model
- Presets (`panel/Presets.kt`) je Parametergruppe (Intensität, Position, Farbe, Beam). Gruppen und Presets leben nur bis zum Beenden
- Playback-Leiste: Gruppen-Master und Flash, Platz für Platz dieselben wie im Gruppen-Pool. Mehrere Master auf einer Fixture multiplizieren sich, Flash geht am Gruppen-Master vorbei
- Befehlszeile (`panel/CommandParser.kt`): `1 thru 10 - 8`, `group 2`, `@ 50`, `@ + 10`, `@ 0 thru 100`, `.` (alles im Programmer), `. 0` (alle), `/` (umkehren). Ziffern landen von überall dort
- Tabellen (`components/DataGrid.kt`): Zellen aufziehen, Pfeiltasten, lostippen, Enter setzt alle gewählten Zeilen, Entf gibt frei. Neue Tabellen beschreiben nur ihre Spalten (`GridCol`)
- Werte: Griff oder Regler ziehen, mit Shift fein. Klick auf die Zahl öffnet die genaue Eingabe (`VerticalFader`, `ValueText`)
- `ui/components/` – dumme Bausteine ohne Show-Wissen (Fader, Knob, XYPad, ColorPicker, PadButton, SplitPane, ...)
- `ui/modules/` – Panels, die sich selbst ins Layout hängen (`PanelModule`)
- `ui/Views.kt` – feste Ansichten (`BuiltinViews`), Vorlagen und die Dialoge zum Anlegen und Verwalten eigener Ansichten. Eigene liegen in `~/.config/archx/gui-workspaces.txt`; unveränderte Start-Workspaces älterer Versionen fallen beim Laden weg, angepasste bleiben
- `ui/Layout.kt`, `ui/LayoutCodec.kt` – Aufteilung als Baum und ihr Textformat. Die Aufteilung fester Ansichten gilt bis zum Beenden
- `ui/LayoutHost.kt` – zeichnet die Aufteilung. Umgebaut wird nur im Bearbeitungsmodus (Menü der Ansicht, "Felder bearbeiten"): Inhalt wählen, teilen, entfernen, ziehen. Mitte tauscht, an den Rändern wird geteilt (`ui/Dock.kt`). "Fertig" übernimmt, "Verwerfen" oder Esc nicht
- Aktionen laufen über Rechtsklick (`components/ContextMenu.kt`, gemeinsame Auswahl-Einträge in `modules/Actions.kt`); Fixtures lassen sich so auf die Fader-Fläche legen (`panel/FaderBank.kt`)
- Schnellzugriff (`MasterModule`): frei belegbares Kachel-Board (Grand Master, Blackout, Voll, Alles 0, Auswahl, Gruppen-Master, Tap, Uhr, Status), Rechtsklick oder Plus zum Anpassen, gespeichert in `~/.config/archx/gui-master.txt`. Grand Master und Blackout rechnet die GUI selbst und skaliert nur Dimmer; Werte, die ein Pult setzt, gelten erst beim nächsten Fader-Zug als neue Basis
- Patch: Tabelle mit Direktbearbeitung, rechts Typ-Filter und Aktionen für die Auswahl, Dialog für neue Fixtures mit Bibliothek und Belegung (`modules/AddFixturesDialog.kt`), Undo (Strg+Z) und DMX-Belegung. Funktioniert im Demo-Modus (`PatchService`); mit echtem Master ist es nur eine Anzeige, bis es dafür Protokoll gibt
- `panel/` – reine Logik ohne UI (Auswahl, Kommandozeile, Farbmathe), mit Tests. `ConsoleTest` bedient die ganze Oberfläche mit simulierter Maus und Tastatur

## Aussehen prüfen ohne Fenster

`RenderTest` zeichnet alle Ansichten und die Galerie. Mit Zielordner werden daraus PNGs:

```
ARCHX_RENDER_DIR=/tmp/archx ./gradlew test --tests '*RenderTest*'
```

## Neues Modul

1. `PanelModule` implementieren (`id`, `title`, `Content(ctx)`)
2. In `Modules.all` eintragen
3. Fertig, es taucht im Bearbeitungsmodus in der Auswahl jedes Feldes auf (feste Ansichten stehen in `BuiltinViews`)

## Wichtig

Das GUI-Protokoll kennt aktuell nur `SetValue`. Auswahl, Gruppen, Executors und die
Kommandozeile laufen deshalb nur lokal im GUI und sind nicht im Master gespeichert.
Ein Executor setzt zum Beispiel einfach den Dimmer der Gruppe.
