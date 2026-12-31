# Changelog

Notable changes to TrajectoryMap. Versions follow [Semantic Versioning](https://semver.org/).

## [1.0.2] - 2026-12-31

- `THIRD-PARTY-NOTICES.md` now has the licence texts and versions of all bundled libraries, and the link to the source code of
  the bundled Java version. The same file is inside the jar.

Calculations, figures and tables are the same as in 1.0.1.

## [1.0.1] - 2026-12-31

- The Plugin Manager of MeteoInfoMap shows the author of the plugin; the field was empty.
- The guides and the tutorial name the menu as MeteoInfoMap does: **Plugin**, not "Plugins".
- New [installation guide](docs/INSTALL.md) with pictures.

Calculations, figures and tables are the same as in 1.0.

## [1.0] - first public release

Developed since August 2026. First published on GitHub on 31 December 2026.

- **Trajectory Map**: trajectory and cdump maps, filter by season, month and start height, grid statistics (frequency, PSCF, CWT, RTWC, SQRT-CWT, CFA),
  clustering (Ward, HYSPLIT method, k-means, `cluster.exe`), 3D view, animation, weather maps and page layout.
- **AQI & Transport Study**: daily air-quality values linked to trajectories and dispersion runs, within-month regression with block
  bootstrap, retention, sensitivity checks, and export of figures, tables, Excel files and GIS layers.
- Settings for any site: receptor name, arrival sector (including AUTO), hemisphere seasons and custom seasons.
- Any number of years: tables, key numbers and the timeline follow the period of the data.
- Any daily quantity: AQI, PM2.5, PM10, gases or your own name and unit, with limits and map classes that fit. PM2.5 and PM10 can be
  converted to the US AQI (EPA breakpoints of 2024).
- Flexible daily files: comma, semicolon or tab, the usual date forms, hourly rows, missing-value codes, and columns chosen by name or
  number. Rows that cannot be used are counted in the notes.
- PSCF and CWT weights as a setting: fixed endpoint counts, or relative to the mean count as in TrajStat.
- Warnings when the receptor, the UTC offset or the limits do not fit the data; one button corrects the receptor and runs again.
- Study maps draw coastlines and borders worldwide and fit their window to the trajectories of your site.
- Selected Event picks the days with the highest or lowest values. The Seasonal Report tells from which direction
  the air comes and which countries it passes over (backward trajectories), or where it goes (forward trajectories), for any site.
- Tutorial and licence inside the plugin (Help menu).
- Runs on its own as well as inside MeteoInfoMap: portable Windows edition with Java included, or `java -jar`.
- PDF, EPS and EMF export need no other program.
- Reads files from the year 2000, trajectories that cross the date line, and runs of any length. Damaged or shortened files are reported by name. Works on computers in any language.
- SQRT-CWT, the square root of CWT, was called SQTBA in earlier private builds. Medians of an even number of values in the
  Seasonal Report are now the mean of the middle two.
- Trajectory Map links daily values by local date: the import asks for the UTC offset, the column, the order of day and month and
  the meaning of negative values. Quotation marks and Excel's Unicode text files are understood; rows without a real date are left out and counted.
- An analysis map is removed when other trajectories or other daily values are loaded. A trajectory that is there twice counts once.
- Every save asks before it replaces a file. HYSPLIT's own `work` folder is no longer emptied.
- Long loading shows a "Please wait" window, and files that cannot be read are listed by name.
- View > Show Trajectory Lines hides the lines without changing the analysis.
- Starts from folders with names in any script (Windows 10 version 1903 or later).
- Safe with files from others: NcML and XML files are refused, text from files is never shown as HTML, no formulas in CSV exports,
  and `C:/hysplit` is used only after a question.
- User manual with pictures for the portable edition and the MeteoInfoMap plugin, and a demo data download.
