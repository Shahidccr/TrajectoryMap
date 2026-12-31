# TrajectoryMap tutorial

A short guide to the plugin: what to prepare, which buttons to press, and how each number is calculated.

*The pictures show invented demo data (45° N, 10° E), not a real study. On your computer, keep the `images` folder beside this file, or the pictures stay empty.*

- [1. The two tools](#1-the-two-tools)
- [2. Prepare the inputs](#2-prepare-the-inputs)
- [3. Run the AQI & Transport Study](#3-run-the-aqi--transport-study)
- [4. What comes out](#4-what-comes-out)
- [5. How the calculations work](#5-how-the-calculations-work)
- [6. Trajectory Map in five minutes](#6-trajectory-map-in-five-minutes)
- [7. Reproducibility and troubleshooting](#7-reproducibility-and-troubleshooting)

---

## 1. The two tools

| Tool | Use it for |
|---|---|
| **AQI & Transport Study** | One-button analysis that links a daily air-quality series at a receptor (AQI, PM2.5, PM10, a gas or another quantity) to HYSPLIT trajectories and dispersion runs: clusters, PSCF/CWT maps, within-month regression with bootstrap intervals, local retention, figures, tables and Excel files. |
| **Trajectory Map** | Interactive work with any trajectory or cdump set: maps, filters, grid statistics (frequency, PSCF, CWT, RTWC, SQRT-CWT, CFA), clustering, animation and a print layout. |

In the program they are the first two buttons; in MeteoInfoMap they are in the **Plugins** menu
(see [README](../README.md#installation)).
This tutorial also opens inside the plugin: **Help → Tutorial** (F1) in Trajectory Map, or **Help & tutorial** in the
study window.

![Start window with the two tools](images/manual/01-start.png)

## 2. Prepare the inputs

Put everything in one folder. Names below are what **Fill all from one folder…** looks for; you can also pick each
folder by hand.

```
My-Study/
├── 00-Daily-AQI/              file with the daily values (CSV or text)
├── 01-Trajectories/
│   ├── Backward/              HYSPLIT backward tdump files (sub-folders allowed)
│   └── Forward/               HYSPLIT forward tdump files
├── 02-Daily-Concentration/    72 h cdump runs, one per day (backward and forward)
└── 03-Monthly-Concentration/  whole-month cdump runs (backward and forward)
```

**Daily values.** A text file with a header line, a date column and a value column. Any number of years is accepted.

| Part | What is accepted |
|---|---|
| Separator | Comma, semicolon or tab; found from the header line. With semicolons or tabs a decimal comma (`35,4`) is read too. |
| Date column | `date`, `day`, `archive_date`, `timestamp` or a name that begins with "date". Other names: write the name or number in **date**. |
| Value column | `AQI`, `value`, `cityaqi` or `archive_value`; for another quantity a column named like the quantity (`PM2.5`) or `value`. Other names: write the name or number in **value**. |
| Dates | `2024-01-31`, `20240131`, `2024/1/31`, `31/01/2024` or `01/31/2024`, also with `.` or `-`, and with a time after the date. |
| Hourly rows | Several rows of one date are averaged to a daily mean. |
| Missing values | Empty, `NA`, `NaN`, `-999`, `-9999` and every other negative value. |
| Quotation marks | `"1,234.5"` is read as 1234.5, and a comma inside quotation marks does not start a new column. |

For dates such as `03/04/2024` the order is found from the file: a first number above 12 means day/month, a second number above
12 means month/day. If no date decides it, day/month is used and a note asks you to set **date order**. Rows without a
real date (31 February, the year 2204, a last row "Total") are skipped, and the notes after the run say how many.

Two more columns are optional: `status` (`matched` / `conflict` / `missing`) and `reported_date`. A day whose bulletin date
differs from its own date counts as a conflict and is left out of the statistics.

**Trajectories.** Standard HYSPLIT tdump files, single or multi-trajectory, started at the receptor. The text below
assumes 72-hour runs; the study uses the length that most trajectories have and leaves out runs that ended earlier. Keep
HYSPLIT's hourly output. With several heights, the first height of each start time is used. Several start times per day are
fine; each start is one "arrival".

**Concentration runs.** HYSPLIT binary cdump files. The plugin sorts them by length: runs of up to 96 h are *daily*,
runs of 600 h or more are *monthly*. Backward runs give the source sensitivity; forward runs give the dispersion.

Only the daily file and backward trajectories are needed for the core analysis. Leave a field empty and the figures
that need it are skipped.

## 3. Run the AQI & Transport Study

1. **Plugins → AQI & Transport Study → Inputs & Settings.**
2. Press **Fill all from one folder…** and choose `My-Study`. Check the five paths.

   ![Inputs & Settings, filled in for the demo data](images/manual/03-inputs.png)
3. Check the settings:

   | Setting | Default | Meaning |
   |---|---|---|
   | Receptor (lat, lon), local day = UTC + | 23.796, 90.4248, +6 | Site and time zone. Arrivals are assigned to local calendar days. |
   | Receptor name | Dhaka | Name written in figures and tables. |
   | Columns of this file: date, value, date order | empty, empty, AUTO | Only for files whose columns or dates are not found by themselves. |
   | Quantity | AQI | What the file contains. Choose from the list or write your own name with the unit in brackets, such as `Black carbon (ng/m³)`. The name and unit are used in every figure, table and file. |
   | convert to US AQI | off | For PM2.5 or PM10 in µg/m³: computes the US AQI of each day (section 5.1) and analyses that. |
   | Limits: high, very high | 150 / 200 | Thresholds for PSCF and high-day counts. PM2.5 sets 55.4 / 125.4 and PM10 254 / 354 µg/m³, the same US AQI classes. For gases and your own quantity you write them. |
   | CWT colour classes from the data | off for AQI, on for others | Seven rounded class limits up to the highest value, instead of 25, 50, … 200. |
   | Seasons | Bangladesh 4 seasons | Or Bangladesh 3, Northern/Southern Hemisphere, or **Custom** (`Dry: Nov-Apr; Wet: May-Oct`). |
   | Clusters per direction | 5 | Number of trajectory clusters, backward and forward. |
   | Clustering method | Ward | Or the HYSPLIT method, or HYSPLIT's own `cluster.exe`. |
   | PSCF / CWT cell, min dates | 0.5°, 5 and 10 | Grid size; a cell is mapped only with arrivals from at least this many distinct days. |
   | PSCF / CWT weights | fixed counts 10, 20, 80 | Weights for cells with few endpoints (section 5.3). **Study default** and **TrajStat default** fill in the numbers. |
   | Arrival sector, share at | NW, 48 h | Sector tested by the regression, and the hour before arrival at which positions are read. |
   | Block bootstrap | 3,000 × 7-day, seed 4125 | Confidence intervals; the seed makes them repeatable. |
   | Dispersion distances | 100 / 500 km | "Local" and "far" radii for retention. |

4. Press **OK**; the analysis starts. A full two-year run takes a few minutes.
   Read the notes that appear at the end. If the trajectories start more than 25 km from the receptor in the settings, the
   button **Use detected point and run again** corrects the receptor. Other notes tell you when the UTC offset does not fit
   the longitude (more than 2 hours off), or when fewer than 1% of the days are above the high limit.
5. Browse figures and tables in the list on the left. Figures have style controls beside the preview (colours,
   fonts, texts); tables use **Table style…**. **Export selected…** saves only the item shown.

   ![Study window with a figure](images/manual/04-figure.png)
6. **Export all…** writes everything to a folder. **Cluster layout (HYSPLIT style)…** opens the four-panel cluster page.

## 4. What comes out

| Output | Content |
|---|---|
| Figures (PNG, layered SVG, PDF) | Residence maps, timeline of the daily values, cluster mean paths, WPSCF and WCWT maps by season, arrival-share association, retention estimates, daily and monthly dispersion maps, seasonal paths. |
| Tables (CSV, HTML, Excel) | Daily values by season, clusters, retention models, radii, cell summaries, sensitivity checks, path statistics. |
| `Study-Tables.xlsx`, `Study-Data.xlsx` | All tables, and the daily and per-trajectory data, one sheet each. |
| `data/` | Daily file (value, sector share, retention, R50) and trajectory file (cluster, distance, sector flags). |
| `GIS/` | Cells and cluster paths as GeoJSON, dispersion shares as ASCII grids. |
| `Key_numbers.txt` | The numbers quoted in a write-up, in sentences. |
| `source/` | The plugin source code used for the run. |

## 5. How the calculations work

The text says AQI, the default. With another quantity, read its name and unit instead.

### 5.1 Linking AQI to arrivals
Each trajectory start time (UTC) is shifted by the UTC offset to a **local calendar day** and gets that day's AQI.
Days without a verified AQI are dropped. The **monthly anomaly** of a day is its AQI minus the mean of its year–month.

![Daily AQI over two years. A dot is a day and a black line is the mean of a month: the anomaly is the distance of a dot from the line of its month](images/aqi_timeline.png)

**US AQI from PM2.5 or PM10.** With **convert to US AQI**, the daily mean *C* is first cut to one decimal (PM2.5) or to a whole
number (PM10). The AQI then follows from the class that contains *C*:

```
AQI = (Ihi - Ilo) / (Chi - Clo) x (C - Clo) + Ilo      rounded to a whole number
```

| AQI class (Ilo to Ihi) | PM2.5, µg/m³ (Clo to Chi) | PM10, µg/m³ (Clo to Chi) |
|---|---|---|
| 0 to 50 | 0.0 to 9.0 | 0 to 54 |
| 51 to 100 | 9.1 to 35.4 | 55 to 154 |
| 101 to 150 | 35.5 to 55.4 | 155 to 254 |
| 151 to 200 | 55.5 to 125.4 | 255 to 354 |
| 201 to 300 | 125.5 to 225.4 | 355 to 424 |
| 301 to 500 | 225.5 to 325.4 | 425 to 604 |

These are the EPA breakpoints of 2024 (40 CFR Part 58, Appendix G). Above the last class its line is continued. For example,
12.0 µg/m³ of PM2.5 gives an AQI of 56. The monthly anomalies are computed from the AQI, and the run notes and the README of the
export say that the AQI was computed. An AQI made from one pollutant is not the same as a published AQI that takes the worst
of several pollutants.

### 5.2 Trajectory clustering
- **Ward (default).** Each trajectory is the vector of its hourly positions at ages 1–72 h, relative to the receptor,
  with longitude multiplied by cos(receptor latitude) so that a degree means about the same distance in both
  directions. Ward's hierarchical method merges, at each step, the two groups whose union adds the least
  within-group variance; the tree is cut at *k* clusters.
- **HYSPLIT method.** A Java version of HYSPLIT's own algorithm (same result as `cluster.exe`): spatial variance on the
  sphere, merging the pair that raises the total spatial variance (TSV) least. The **Cluster layout** page shows the
  TSV change used to choose *k*.

For each cluster the plugin reports the number of arrivals, its share, mean AQI and the share of high days.

![Cluster layout: mean paths (a), their height (b), the paths of each cluster (c) and the TSV change (d)](images/cluster_layout.png)

### 5.3 PSCF and CWT
The map is cut into cells (default 0.5°). Every hourly endpoint (ages 1–72 h) of every linked arrival falls in one
cell. For a cell with *n* endpoints:

- **PSCF** = *m* / *n*, where *m* is the number of endpoints from days with AQI above the high threshold:
  the probability that air through the cell arrives on a high day.
- **CWT** = mean AQI of the *n* endpoints: the typical AQI of days whose air passed the cell. CWT needs no threshold
  and separates moderate from strong source regions.

Few endpoints give unstable values, so both are multiplied by a **weight**:

| Endpoints in cell | ≤ 10 | 11–20 | 21–80 | > 80 |
|---|---|---|---|---|
| Weight | 0.05 | 0.42 | 0.72 | 1.00 |

giving **WPSCF** and **WCWT**. The three limits and four weights can be changed. There are two ways to count:

- **Fixed endpoint counts** (default): the limits are numbers of endpoints, as in the table above.
- **Relative to the mean count (TrajStat style)**: the limits are multiples of the mean number of endpoints per occupied cell of
  the same map. The TrajStat default is 1.00 above 3 times the mean, 0.70 above 1.5 times, 0.42 above the mean and 0.17 for the
  rest. Choose this for short records or few trajectories per day, where fixed counts would weigh down every cell.

The weights used are written in the table notes and in the README of the export. A cell is shown only if its endpoints come from at least 5 distinct days (10 in the
stricter check), so a single episode cannot create a hot spot.

![WCWT maps by season](images/wcwt_maps.png)

### 5.4 Daily arrival-sector share
For each arrival, the position *h* hours before arrival (default 48) is compared with the receptor. Quadrants are
split at the receptor's latitude and longitude: NW means north of the receptor latitude and west of its longitude.
A position exactly on the latitude counts as north, one exactly on the longitude as east.
The **sector share** of a day is the fraction of that day's arrivals in the sector (0 to 1). Days with share 1 or 0
are reported as "all-sector" and "no-sector" days.

**AUTO** picks the quadrant whose mapped cells have the highest endpoint-weighted mean CWT. Because the same data
choose and test the sector, treat an AUTO result as exploratory.

### 5.5 Within-month regression
The question: *within the same month, are days with more air from the sector more polluted?* The model is

$$\text{AQI}_d = \alpha_{\text{year-month}(d)} + \beta_1\,\text{share}_d \;[+\; \beta_2\,\text{retention}_d] + \varepsilon_d$$

The year–month intercepts $\alpha$ remove seasonal and month-to-month differences (emissions, weather regime), so
$\beta$ comes only from day-to-day contrasts inside each month. It is fitted by least squares on values centred
within each year–month. Results are shown as AQI points per **25 percentage points** ($0.25\,\beta$).
The table also gives the unadjusted slope (no month terms) and checks at 24 h and 72 h, with UTC days, and with all
reports.

![Within-month estimates with their 95% intervals, and the number of days by share](images/within_month.png)

### 5.6 Block bootstrap
Daily AQI is autocorrelated: tomorrow resembles today. Resampling single days would break that and give intervals
that are too narrow. So, within each year–month:

1. draw ⌈31 / 7⌉ = 5 random start days;
2. take 7 consecutive days from each start, wrapping from the month's end to its start (circular blocks);
3. refit the regression on this resampled data.

This is repeated 3,000 times; the 2.5th and 97.5th percentiles of the slopes are the **95% interval**. Random draws
use NumPy's PCG64 generator seeded with 4125, so the plugin reproduces a Python analysis exactly. Seasonal models
reuse the same draws, restricted to their months.

### 5.7 Retention and dispersion
For each daily 72 h backward concentration run, the plugin sums the near-surface weight over all periods and
measures distances from the receptor (great-circle):

- **Local retention** = share of the weight within 100 km. High retention means the air that reached the city had
  stayed nearby, so local emissions accumulate.
- **R50 / R90** = radius containing 50% / 90% of the weight.
- Far share = weight beyond 500 km.

Retention enters the regression as the second predictor; the 500 km share and R50 are sensitivity variants.
Dispersion maps show the mean normalised field for daily runs by season and for whole-month runs.

### 5.8 Sensitivity checks
Grid size (0.25°, 0.5°, 1°), the endpoint count for full weight (61, 81, 101; with relative weights 2.5, 3 and 3.5 times the mean), unweighted CWT, minimum days
(5 or 10), days and mean AQI by year, and the alternative retention measures. These show whether the conclusions depend on one choice.

## 6. Trajectory Map in five minutes

1. **Plugins → Trajectory Map → File → Open Trajectory Folder(s)…** and pick the tdump folders.

   ![Trajectories of January and July on the map](images/manual/08-map-loaded.png)
2. Under **Filter trajectories** in the side panel, choose a season, month or start height. The map, the analyses and the
   exports then use only those trajectories; **Show all** brings the rest back. In the **Map** layer list, click a layer to show or hide
   it, and drag it (or use **▲ Up / ▼ Down**) to change the drawing order: the top of the list is drawn on top.
   For example, move **Boundaries** above the trajectory layers to see country borders over dense line bundles;
   **View → Color Settings…** sets their colour.

   ![Filter set to January](images/manual/17-filter.png)
3. **File → Import Concentration Data…** links daily values to the trajectories. A window asks for the column, the UTC offset of
   the days (suggested from the longitude), the order of day and month and the negative values when the file leaves them open.

   ![Questions about the file with the daily values](images/manual/18-import.png)
4. **Analysis** menu: frequency, PSCF, CWT, RTWC, SQRT-CWT, CFA (grid settings: cell size, weights, minimum days,
   significance test), **Cluster Analysis…** (Ward, HYSPLIT method, k-means, `cluster.exe`) and
   **Cluster Plots (HYSPLIT style)…**.
5. **View → Show Trajectory Lines** hides the lines so that the result can be seen; the analysis still uses all trajectories. To
   leave trajectories out, untick their layer.

   ![CWT map with the lines hidden](images/manual/10-cwt.png)
6. **File → Open cdump Folder(s)…** for concentration maps; **File → Animate Concentration (cdump)…** plays them or
   saves GIF/MP4.
7. **File → Page Layout…** adds title, legend, scale bar and north arrow; export PNG at any dpi, layered SVG, PDF,
   KML/KMZ, GeoTIFF or shapefile.

   ![Page layout](images/manual/13-page-layout.png)

## 7. Reproducibility and troubleshooting

- **Same inputs + same settings = same numbers**, including bootstrap intervals (fixed seed). Each export records the
  settings in `README.txt` and includes the source code.
- **"The daily file has no … column"**: check **Quantity**, or write the name or number of the column in **value**. The message
  lists the columns of your file.
- **Wrong dates**: if every day in the file is 12 or less, set **date order**.
- **"The limits probably do not suit …"**: fewer than 1% of the days are above the high limit. Choose limits that fit the quantity.
- **Not enough memory**: clustering keeps the distance of every pair of trajectories, about 0.9 GB for ten years with four
  starts per day. Use fewer trajectories or give Java more memory (`-Xmx`).
- **Empty maps**: check the receptor coordinates and the UTC offset; a wrong offset links arrivals to the wrong days.
- **Too few mapped cells**: lower *min dates* or use a larger cell.
- **HYSPLIT `cluster.exe` not found**: put HYSPLIT in `C:/hysplit` (the program asks once before it uses it) or copy its `exec` programs to
  `plugins/TrajectoryMap/hysplit`. Ward and the HYSPLIT method need no external program.
- **Weather map cannot open a file**: use the portable edition or run inside MeteoInfoMap; the jar on its own has no
  NetCDF/GRIB reader. NcML and XML files are refused.
- **"The model top … is not known"**: put the file `File-Provenance.csv` (columns `file`, `model_top_m_agl`) into the folder of
  the trajectories. Nothing else depends on it.

---

TrajectoryMap © 2026 Shahidul Islam (shahidccr@gmail.com). Free software under the GNU Lesser General Public License,
version 3 or later.
