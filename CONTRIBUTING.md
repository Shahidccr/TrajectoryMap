# Contributing to TrajectoryMap

Thank you for helping. Bug reports, corrections to the numbers, documentation fixes and new features are all welcome.
You do not need permission to take part: open an issue, or fork the repository and send a pull request.

## Reporting a problem

Open an issue and include:

- what you did (menu path or button, settings used),
- what you expected and what happened instead (numbers, a screenshot or the error message),
- MeteoInfoMap version, Java version and operating system,
- if possible, a small sample of the input files (a few `tdump` files, one `cdump` file, a few rows of the AQI CSV).
  Issues are public: attach only data you are allowed to share.

If a number looks wrong, say which table or figure, which value, and what you expected.

## Setting up for development

1. Install a Java 8 JDK (or newer, compiling for Java 8) and Apache Maven.
2. Fork and clone the repository, then build:
   ```
   mvn package
   ```
3. Copy `target/trajectorymap-1.0.1.jar` to `<MeteoInfo folder>/plugins/TrajectoryMap/` and restart MeteoInfoMap
   completely; a running MeteoInfoMap keeps the old jar.

The code is in `src/main/java/org/meteothink/trajmap/`:

| Files | Part |
|---|---|
| `TrajectoryMapPlugin`, `TrajectoryMapFrame`, `MapPanel`, `GridAnalysis`, … | Trajectory Map window and grid statistics |
| `TrajectoryCluster`, `HysplitMethod`, `HysplitCluster`, `ClusterDialog`, `ClusterPlotFrame` | Clustering and cluster plots |
| `Cdump*` | HYSPLIT concentration files, maps and animation |
| `Layout*`, `SvgGraphics2D`, `Fonts` | Page layout and export |
| `TrajectoryMapApp` | Start window when run without MeteoInfoMap |
| `StudyPlugin`, `StudyFrame`, `StudyEngine`, `StudyTables`, `StudyFigures`, `StudyExport` | AQI & Transport Study |
| `NumpyRng`, `XlsxWriter` | Reproducible bootstrap random numbers; Excel output |

`src/main/java/org/meteoinfo/geo/plugin/` holds compile-time stubs of MeteoInfoMap's plugin interfaces. Do not add
code there; MeteoInfoMap provides the real classes.

## Making a change

- Work on a branch, one fix or feature per branch.
- Keep the code compatible with Java 8 (no `var`, no newer library methods).
- Keep the plugin self-contained: no new runtime dependencies unless they can be bundled in the jar with a compatible
  licence (add the licence text under `src/main/resources/org/meteothink/trajmap/`).
- Do not change a default setting of the AQI & Transport Study without saying so in the pull request, because the
  defaults are the settings of the original Dhaka study.

### Checking results

Any change to a calculation must keep the numbers unless it fixes an error. Before a pull request, compare the plugin
before and after your change:

1. Make demo inputs with `python tools/make_demo_data.py`, or use your own.
2. With the current release, run the AQI & Transport Study and **Export all…**.
3. Do the same with your build, using the same inputs and settings.
4. Compare the CSV files and `Key_numbers.txt` of the two exports; they should be identical.
5. Say in the pull request what you compared. If a value changes on purpose, explain why.

The demo data has no forward or concentration runs. If you change that part and have no such data, say so in the pull
request; the maintainer will check it on the full study inputs.

## Pull requests

- Describe what changed and why, and link the issue.
- Add screenshots for changes to figures, layouts or dialogs.
- Update `README.md` if a menu item, button or setting is added or renamed.

## Code of conduct

See [CODE_OF_CONDUCT.md](CODE_OF_CONDUCT.md).

## Documentation

`docs/TUTORIAL.md` is also shown inside the plugin (**Help → Tutorial**). After editing it, rebuild the in-plugin copy:

```
pip install markdown
python tools/mk_tutorial_html.py docs/TUTORIAL.md src/main/resources/org/meteothink/trajmap/tutorial.html
```

`docs/USER-MANUAL.md` is also released as one HTML file with its pictures inside:

```
python tools/mk_manual_html.py TrajectoryMap-User-Manual.html
```

## Licence

By contributing you agree that your contributions are released under the GNU Lesser General Public License version 3
or later, the licence of this project.
New source files start with the same licence header as the existing ones.
