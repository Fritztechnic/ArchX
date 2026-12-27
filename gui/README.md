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
- `ui/Sidebar.kt` – Navigation: feste Ansichten nach Aufgabe, darunter die eigenen (F1 bis F12), unten immer sichtbar Grand Master und Blackout. Strg+B klappt sie ein, in schmalen Fenstern ist sie es von selbst
- `ui/CommandLine.kt` – Zeile mit Befehlen und Aktionen für die Auswahl (Strg+K)
- `ui/StatusBar.kt` – Statuszeile mit Verbindung, DMX-Belegung und Uhr, dazu die Übersicht aller Tastenkürzel
- Werte: Griff oder Regler ziehen, mit Shift fein. Klick auf die Zahl öffnet die genaue Eingabe (`VerticalFader`, `ValueText`)
- `ui/components/` – dumme Bausteine ohne Show-Wissen (Fader, Knob, XYPad, ColorPicker, PadButton, SplitPane, ...)
- `ui/modules/` – Panels, die sich selbst ins Layout hängen (`PanelModule`)
- `ui/Views.kt` – feste Ansichten (`BuiltinViews`), Vorlagen und die Dialoge zum Anlegen und Verwalten eigener Ansichten. Eigene liegen in `~/.config/archx/gui-workspaces.txt`; unveränderte Start-Workspaces älterer Versionen fallen beim Laden weg, angepasste bleiben
- `ui/Layout.kt`, `ui/LayoutCodec.kt` – Aufteilung als Baum und ihr Textformat. Die Aufteilung fester Ansichten gilt bis zum Beenden
- `ui/LayoutHost.kt` – zeichnet die Aufteilung. Umgebaut wird nur im Bearbeitungsmodus (Menü der Ansicht, "Felder bearbeiten"): Inhalt wählen, teilen, entfernen, ziehen. Mitte tauscht, an den Rändern wird geteilt (`ui/Dock.kt`). "Fertig" übernimmt, "Verwerfen" oder Esc nicht
- Aktionen laufen über Rechtsklick (`components/ContextMenu.kt`, gemeinsame Auswahl-Einträge in `modules/Actions.kt`); Fixtures lassen sich so auf die Fader-Fläche legen (`panel/FaderBank.kt`)
- Schnellzugriff (`MasterModule`): frei belegbares Kachel-Board (Grand Master, Blackout, Voll, Alles 0, Auswahl, Gruppen-Master, Tap, Uhr, Status), Rechtsklick oder Plus zum Anpassen, gespeichert in `~/.config/archx/gui-master.txt`. Grand Master und Blackout rechnet die GUI selbst und skaliert nur Dimmer; Werte, die ein Pult setzt, gelten erst beim nächsten Fader-Zug als neue Basis
- Patch: Liste nach Universe gruppiert, Direktbearbeitung per Doppelklick, Patchen-Dialog mit Vorschau, Neu adressieren/nummerieren, Duplizieren, Undo (Strg+Z) und Universe-Raster. Funktioniert im Demo-Modus (`PatchService`); mit echtem Master ist es nur eine Anzeige, bis es dafür Protokoll gibt
- `panel/` – reine Logik ohne UI (Auswahl, Kommandozeile, Farbmathe), mit Tests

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
