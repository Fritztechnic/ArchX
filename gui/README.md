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

- `ui/theme/Palette.kt` – alle Farben an einer Stelle
- `ui/components/` – dumme Bausteine ohne Show-Wissen (Fader, Knob, XYPad, ColorPicker, PadButton, SplitPane, ...)
- `ui/modules/` – Panels, die sich selbst ins Layout hängen (`PanelModule`)
- `ui/Layout.kt`, `ui/LayoutCodec.kt` – Layouts als Baum, frei editierbar (Panel-Menü "⋯": teilen, schließen, Modul wählen; Tab doppelt klicken: umbenennen). Gespeichert in `~/.config/archx/gui-workspaces.txt`
- Panels lassen sich an der Titelzeile greifen und per Drag & Drop umordnen: Mitte tauscht, an den Rändern wird geteilt (`ui/Dock.kt`)
- Aktionen laufen über Rechtsklick (`components/ContextMenu.kt`, gemeinsame Auswahl-Einträge in `modules/Actions.kt`); Fixtures lassen sich so auf die Fader-Fläche legen (`panel/FaderBank.kt`)
- Module Master (Blackout, Voll, Auswahl-Dimmer) und Patch (DMX-Adressen, Überlappungen rot)
- Workspaces: Doppelklick benennt um, Rechtsklick auf den Tab (Duplizieren, Verschieben, Löschen), "+ Neu" bietet Vorlagen
- `panel/` – reine Logik ohne UI (Auswahl, Kommandozeile, Farbmathe), mit Tests

## Neues Modul

1. `PanelModule` implementieren (`id`, `title`, `Content(ctx)`)
2. In `Modules.all` eintragen
3. Fertig, es taucht im Modul-Dropdown jedes Panels auf (Start-Layouts stehen in `DefaultWorkspaces`)

## Wichtig

Das GUI-Protokoll kennt aktuell nur `SetValue`. Auswahl, Gruppen, Executors und die
Kommandozeile laufen deshalb nur lokal im GUI und sind nicht im Master gespeichert.
Ein Executor setzt zum Beispiel einfach den Dimmer der Gruppe.
