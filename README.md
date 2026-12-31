# TrajectoryMap

![Java 8+](https://img.shields.io/badge/Java-8%2B-blue)
![MeteoInfoMap 4.x](https://img.shields.io/badge/MeteoInfoMap-4.x-green)
![Licence: LGPL v3](https://img.shields.io/badge/licence-LGPL%20v3-orange)
[![Build](https://github.com/Shahidccr/TrajectoryMap/actions/workflows/build.yml/badge.svg)](https://github.com/Shahidccr/TrajectoryMap/actions/workflows/build.yml)

TrajectoryMap is a program and a plugin for [MeteoInfoMap](http://www.meteothink.org/) that analyses NOAA HYSPLIT trajectory
(`tdump`) and concentration (`cdump`) output: grid statistics (PSCF, CWT and more), cluster analysis, dispersion maps
and animation, and publication layouts. Its **AQI & Transport Study** tool links a daily air-quality series at one
receptor (AQI, PM2.5, PM10, a gas or any other daily quantity, for any number of years) to backward and forward trajectories and dispersion runs, and produces every figure, table and number of a
seasonal transport study with one button.

![Cluster layout](docs/images/cluster_layout.png)

*Example images in this README are made from synthetic demo data (invented trajectories and AQI at a demo site,
45° N 10° E), not from any real study.*

## Status

Version 1.0.1; see [CHANGELOG.md](CHANGELOG.md). Developed since August 2026 and first published on GitHub on
31 December 2026. The default settings are those of a Dhaka
2024–2025 study. The same inputs and settings always give the same numbers, including the bootstrap intervals.
Interfaces and file formats may still change in later versions.

## Installation

Step by step with pictures: **[installation guide](docs/INSTALL.md)**.

Download one of these from the [Releases](https://github.com/Shahidccr/TrajectoryMap/releases) page:

| You want | Download | You need |
|---|---|---|
| To run it on its own (Windows) | `TrajectoryMap-1.0.1-windows-portable.zip` | Nothing. Unzip it anywhere and start `TrajectoryMap.exe`; Java is inside. |
| To run it on its own (Linux, macOS, Windows) | `trajectorymap-1.0.1.jar` | Java 8 or newer: double-click the jar, or `java -jar trajectorymap-1.0.1.jar`. |
| To use it inside MeteoInfoMap | `trajectorymap-1.0.1.jar` | [MeteoInfoMap](http://www.meteothink.org/) 4.x. |

**Inside MeteoInfoMap:** copy the jar to `<MeteoInfo folder>/plugins/TrajectoryMap/`, start MeteoInfoMap, open
**Plugin → Plugin Manager**, press **Update List** and tick **TrajectoryMap on/off**. The **Plugin** menu then has
**Trajectory Map…** and **AQI & Transport Study…**.

**What works where:** everything works in the portable edition and inside MeteoInfoMap. The jar on its own does everything
except open NetCDF/GRIB weather files, because those libraries are not in the jar. macOS has not been tested.
Windows may warn about an unknown publisher the first time: the program is not signed, because that needs a paid certificate.
Check the download with `SHA256SUMS.txt` from the same release.

HYSPLIT is not bundled. You need it only to create the `tdump` and `cdump` files, or for the optional route that runs
HYSPLIT's own `cluster.exe` (the program looks in `plugins/TrajectoryMap/hysplit`, and in `C:/hysplit/exec` after asking you once).

### Building from source

```
mvn package
```

The jar is written to `target/trajectorymap-1.0.1.jar` and works on Java 8 and newer whichever JDK builds it. The
portable edition is built by the steps in [build.yml](.github/workflows/build.yml). The folder `src/main/java/org/meteoinfo/geo/plugin` holds
compile-time stubs of MeteoInfoMap's plugin interfaces; MeteoInfoMap supplies the real classes at run time, so they are
left out of the jar.

## Quickstart

New here? The **[user manual](docs/USER-MANUAL.md)** shows both ways to use TrajectoryMap, as a portable
Windows program and inside MeteoInfoMap, step by step with pictures. The Releases page has it as PDF and HTML.

A step-by-step guide with the method behind every number is in **[docs/TUTORIAL.md](docs/TUTORIAL.md)**. The same
tutorial opens inside the plugin: **Help → Tutorial** (F1) in Trajectory Map, or **Help & tutorial** in the study window.

**AQI & Transport Study**

1. Put the inputs in one folder:
   ```
   00-Daily-AQI/              file with the daily values (date column + value column; optional bulletin date or status)
   01-Trajectories/Backward/  HYSPLIT backward tdump files (any sub-folders)
   01-Trajectories/Forward/   HYSPLIT forward tdump files
   02-Daily-Concentration/    72-hour cdump runs (backward and forward)
   03-Monthly-Concentration/  whole-month cdump runs (backward and forward)
   ```
2. **Plugin → AQI & Transport Study → Inputs & Settings → Fill all from one folder…**, choose the folder.
3. Check the receptor, its name, the local-time offset, the seasons, the arrival sector and the other settings, then
   press **Run analysis**.
4. Browse the figures and tables on the left. **Export all…** writes figures (PNG, layered SVG, PDF), tables
   (CSV, HTML, Excel), derived data, GIS layers and the source code into a folder.
5. **Cluster layout (HYSPLIT style)…** opens the four-panel cluster page (mean paths, height profile, individual
   clusters, change in total spatial variance).

**Using another city or region**

The defaults reproduce the Dhaka study, but nothing in the analysis is tied to Dhaka, to AQI or to two years of data. In
**Inputs & Settings**:

| Setting | What to change |
|---|---|
| Daily values and Columns of this file | Any text file with a header line, a date column and a value column, separated by commas, semicolons or tabs. The usual date forms are read, and hourly rows are averaged to daily means. Columns with other names are chosen by name or number. |
| Quantity | AQI, PM2.5, PM10, NO2, O3, SO2, CO, or your own name with its unit in brackets. Figures, tables and file names then use this name and unit. PM2.5 and PM10 in µg/m³ can be converted to the US AQI (EPA breakpoints of 2024). |
| Limits: high / very high | Thresholds for PSCF and the high-day counts. AQI uses 150 and 200, the US AQI *Unhealthy* and *Very Unhealthy* limits; PM2.5 (55.4 and 125.4 µg/m³) and PM10 (254 and 354 µg/m³) use the same classes. For gases and your own quantity you set them. |
| Receptor (lat, lon) and local day = UTC + | Your site's coordinates and time zone; the daily values are matched to local calendar days. |
| Receptor name | The name written in figure and table text (default Dhaka). |
| Seasons | Bangladesh 4 seasons (as in the Dhaka study), Bangladesh 3 seasons, or meteorological seasons DJF/MAM/JJA/SON with Northern or Southern Hemisphere names, or **Custom**: 2 to 4 seasons of your own, written as `Name: months; ...`, e.g. `Dry: Nov-Apr; Wet: May-Oct` (months as 1–12 or Jan–Dec; `12-2` runs across the new year; every month exactly once). |
| PSCF / CWT weights | Fixed endpoint counts (default 10, 20, 80), or limits relative to the mean count per cell as in TrajStat. Limits and weights can be edited. |
| Arrival sector | Sector tested by the within-month regression: a quadrant (NW, NE, SE, SW) or a half (N, E, S, W), split at the receptor's latitude and longitude, using each arrival's position the set number of hours before arrival. |

After a run the study checks the settings. It warns when the trajectories start more than 25 km from the receptor, and one
button repeats the run with the point it found. It also warns when the UTC offset does not fit the longitude, and when fewer
than 1% of the days are above the high limit.

Any number of years works. On a PC with 8 processor cores, one year (1,460 backward trajectories) takes about half a minute with
all exports. Ten years (14,612 backward and as many forward trajectories, 7,546 concentration files) take about 7 minutes and
1.4 GB of memory, which fits into the 2 GB of MeteoInfoMap. Reading thousands of new files for the first time can take longer.

PSCF, CWT, clustering, retention and the dispersion statistics need no direction and work for any site. Only the
regression asks about one sector. Pick that sector from prior knowledge or an earlier period, or let the plugin
choose it with **AUTO**, which takes the quadrant whose mapped cells have the highest endpoint-weighted mean CWT.
AUTO chooses and tests the sector on the same data, so treat its regression as exploratory; the choice and the
mean CWT of each quadrant are written to the run notes. Figure texts can use `{city}`, `{dir}` and `{dirword}`.

**Trajectory Map**

**Plugin → Trajectory Map → File → Open Trajectory Folder(s)…**, then use the **Analysis** menu for frequency, PSCF,
CWT, RTWC, SQRT-CWT or cluster analysis, and **File → Page Layout…** for a print-ready map.

## Features

| Area | What it does |
|---|---|
| Trajectories | Read tdump (single or multi-trajectory), TGS, shapefile or CSV; filter by season, month or start height |
| Grid statistics | Frequency, PSCF, CWT, RTWC, SQRT-CWT, CFA with endpoint weights, minimum distinct dates and significance tests |
| Clustering | Ward (cos-latitude scaled), the HYSPLIT method (same result as `cluster.exe`), Euclidean or angle k-means, or HYSPLIT's own `cluster.exe` |
| Concentration | HYSPLIT binary cdump maps, animation (play, GIF, MP4), series PDF |
| Study statistics | Daily values matched to local days, within-month (year–month fixed-effects) regression, circular moving-block bootstrap (NumPy PCG64 random draws, so intervals are reproducible), local retention, R50/R90 radii, sensitivity analysis |
| Output | Page layout with editable texts and legends, PNG at any dpi, layered SVG for Illustrator, PDF, KML/KMZ, GeoTIFF/ASCII grid, shapefile, CSV, Excel |

![WCWT maps (synthetic demo data)](docs/images/wcwt_maps.png)
![Within-month estimates (synthetic demo data)](docs/images/within_month.png)

## Try it without your own data

Download `TrajectoryMap-demo-data.zip` from the [Releases](https://github.com/Shahidccr/TrajectoryMap/releases) page and
extract it, or run `python tools/make_demo_data.py` (another folder and other years: `python tools/make_demo_data.py my-demo 2016 2025`). Either way you get `demo-data/` with invented backward trajectories and a daily AQI file (no
packages needed). In **Inputs & Settings** choose `demo-data/demo_AQI.csv` and the `demo-data` folder as backward
trajectories, set the receptor to 45, 10 and UTC + 0 (or UTC + 1), and run the analysis. Figures that need forward or concentration
runs are skipped.

## Help and contributing

- Questions, bug reports and ideas: open an [issue](https://github.com/Shahidccr/TrajectoryMap/issues). Support is given as time allows.
- Code and documentation changes: see [CONTRIBUTING.md](CONTRIBUTING.md) and the [Code of Conduct](CODE_OF_CONDUCT.md).
- Security problems: do not open an issue; see [SECURITY.md](SECURITY.md).

## Terms of use

These notes explain the use of the software. They add no conditions to the licence below.

- **No warranty.** You use the plugin at your own risk. Check results before you publish them or act on them.
- **For research and education.** It is not a health-warning, forecasting or regulatory-compliance system.
- **Statistical association, not proof.** PSCF, CWT, clusters and the regression show where air came from on polluted
  days. They do not by themselves prove which source caused the pollution.
- **Your data.** The plugin works on your computer and sends nothing anywhere. You are responsible for having the right
  to use your input data and for following the terms of HYSPLIT and of your meteorological and AQI data providers.
- **Map borders** come from Natural Earth and imply no opinion on the legal status of any territory.
- **Independent project.** It is not affiliated with or endorsed by NOAA or the MeteoInfo project.

## Licence

Copyright (C) 2026 Shahidul Islam <shahidccr@gmail.com>

TrajectoryMap is free software: you can redistribute it and/or modify it under the terms of the **GNU Lesser General
Public License** as published by the Free Software Foundation, either version 3 of the License, or (at your option)
any later version (see `COPYING.LESSER` and `COPYING`; also in the plugin under **Help → Licence**). It is distributed WITHOUT ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS
FOR A PARTICULAR PURPOSE.

HYSPLIT is not covered by this licence. NOAA asks that publications using HYSPLIT results acknowledge the NOAA Air
Resources Laboratory and cite the [HYSPLIT paper](https://doi.org/10.1175/BAMS-D-14-00110.1). Publications using the PSCF/CWT methods
may also cite the [TrajStat paper](https://doi.org/10.1016/j.envsoft.2009.01.004).

The program includes free libraries and map data under their own licences; the notices these licences require are in
[THIRD-PARTY-NOTICES.md](THIRD-PARTY-NOTICES.md).

## Citing

If you use TrajectoryMap in your work, please cite it as:

> Islam, S. (2026). TrajectoryMap: a MeteoInfoMap plugin for HYSPLIT trajectory and dispersion analysis (version 1.0.1)
> [Computer software]. https://github.com/Shahidccr/TrajectoryMap

GitHub's **Cite this repository** button gives the same reference as BibTeX (from [CITATION.cff](CITATION.cff)).
