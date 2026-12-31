# TrajectoryMap user manual

This manual covers both ways to use TrajectoryMap: as a **portable Windows program** and as a **plugin inside
MeteoInfoMap**. It shows what to press, what you will see and how each number is calculated.

The pictures use synthetic demo data (an invented site at 45° N, 10° E), not a real study. They show the portable program;
inside MeteoInfoMap the same windows open, but buttons and fonts may look a little different.

1. [What TrajectoryMap does](#1-what-trajectorymap-does)
2. [Install and start](#2-install-and-start)
3. [First run: AQI & Transport Study](#3-first-run-aqi--transport-study)
4. [Save the results](#4-save-the-results)
5. [First map: Trajectory Map](#5-first-map-trajectory-map)
6. [Use your own data](#6-use-your-own-data)
7. [Every setting of the study](#7-every-setting-of-the-study)
8. [Every menu and button](#8-every-menu-and-button)
9. [How the calculations work](#9-how-the-calculations-work)
10. [Move, update or remove](#10-move-update-or-remove)
11. [Problems and answers](#11-problems-and-answers)

## 1. What TrajectoryMap does

| Tool | Use it when you want to |
|---|---|
| **AQI & Transport Study** | Link a daily air-quality series to HYSPLIT trajectories and get all figures, tables and numbers in one run. |
| **Trajectory Map** | Look at trajectories or concentration files on a map, analyse them step by step, animate them and make print-ready maps. |

## 2. Install and start

### Which way is right for you?

| | A. Portable program | B. Plugin in MeteoInfoMap |
|---|---|---|
| Choose it if | You only need TrajectoryMap, or you are not sure | You already work in MeteoInfoMap |
| You need | 64-bit Windows, about 200 MB of disk space | MeteoInfoMap 4.x and the Java it runs on (8 or newer) |
| Download | `TrajectoryMap-1.0.2-windows-portable.zip` | `trajectorymap-1.0.2.jar` |
| Install | Extract the zip | Copy the jar into the plugins folder |
| Start | `TrajectoryMap.exe` | **Plugin** menu |

Both have the same tools and give the same results. You can use both on one computer; they share the same saved settings.
All files are on the [Releases](https://github.com/Shahidccr/TrajectoryMap/releases) page. To follow this manual, also
download `TrajectoryMap-demo-data.zip` and extract it.

### A. Portable program for Windows

1. Right-click `TrajectoryMap-1.0.2-windows-portable.zip` and choose **Extract All…**. Any folder will do, for example
   `D:\TrajectoryMap`. Do not start the program from inside the zip. A folder name in Bangla or another script needs
   Windows 10 version 1903 or later.
2. Open the extracted `TrajectoryMap` folder and double-click **TrajectoryMap.exe**. Keep the `app` and `runtime` folders
   beside it.
3. Windows may say that the publisher is unknown. The program is not signed, because that needs a paid certificate. If you
   downloaded it from the page above, choose **More info → Run anyway**. With `SHA256SUMS.txt` from the same page you can
   check that the file was not changed on the way.
4. The start window opens. Press the tool you want.

![Start window of the portable program](images/manual/01-start.png)

For an icon on the desktop, right-click `TrajectoryMap.exe` and create a shortcut. Do not move the `.exe` itself.

### B. Plugin in MeteoInfoMap

1. Install MeteoInfoMap 4.x from [meteothink.org](http://www.meteothink.org/) and start it once to check that it opens. Then
   close it.
2. In the MeteoInfo folder, make the folder `plugins\TrajectoryMap` and copy the jar into it:

   ```
   MeteoInfo\
   └── plugins\
       └── TrajectoryMap\
           └── trajectorymap-1.0.2.jar
   ```

   Do not extract the jar, and keep no other jar in this folder. If the file arrived as `trajectorymap-1.0.2.jar.zip`, rename
   it to `trajectorymap-1.0.2.jar`.
3. Start MeteoInfoMap, choose **Plugin → Plugin Manager** and press **Update List**. Tick **TrajectoryMap on/off** and close the
   window. MeteoInfoMap remembers this, so you do it only once.
4. Choose **Plugin → AQI & Transport Study…** or **Plugin → Trajectory Map…**. The menu also has **TrajectoryMap on/off**, which
   only switches the plugin on and off.

### Linux, macOS or your own Java

With Java 8 or newer, `java -jar trajectorymap-1.0.2.jar` opens the same start window as the portable program. Only the
weather map cannot be used this way. macOS has not been tested.

> **From here on, everything is the same for A and B.**

## 3. First run: AQI & Transport Study

Use the demo data first, so you know what a good result looks like.

1. Open **AQI & Transport Study**. The window is empty at first.

   ![Study window before the first run](images/manual/02-study-window.png)

2. Press **Inputs & Settings…** and fill in the window. The **…** buttons let you pick files and folders, so your paths
   will be longer than in the picture.

   | Field | Demo value |
   |---|---|
   | Daily values (CSV or text) | the file `demo_AQI.csv` in the `demo-data` folder |
   | Backward trajectories | the `demo-data` folder; leave **only folders named** as `Backward` |
   | Forward trajectories, both cdump fields | empty |
   | Receptor (lat, lon) | `45` and `10` |
   | local day = UTC + | `0` |
   | Receptor name | `Demo site` |
   | Seasons | Northern Hemisphere |
   | Arrival sector | NE - northeast quadrant |

   Leave the other settings as they are.

   ![Inputs and Settings filled in for the demo data](images/manual/03-inputs.png)

3. Press **OK**. The analysis starts by itself. The demo takes less than a minute; real data can take several minutes.
4. Click a line in the list on the left to see that figure or table. Lines marked **(no data)** need forward
   trajectories or concentration files, which the demo does not have.

   ![Figure 5: weighted CWT of AQI by season](images/manual/04-figure.png)

   ![Table 2: cluster membership](images/manual/05-table.png)

5. Look at the line at the bottom. It should read `AQI: 731 days | backward 2924, forward 0 tracks`. If it does, everything
   works.
6. Press **Cluster layout (HYSPLIT style)…** and then **OK** to see the groups of similar paths, with their share and height.

   ![Cluster layout window](images/manual/14-cluster-layout.png)

The settings are remembered. **Run analysis** repeats the run with the last settings.

## 4. Save the results

| To save | Press |
|---|---|
| Only the figure or table you see | **Export selected…** |
| Everything | **Export all…**, then choose an empty folder. **PNG dpi** in that window sets the picture quality (300 suits most journals). |
| A table into Word or Excel | **Copy table (for Word/Excel)**, then paste |

If the folder already holds files with the same names, the program asks before it replaces them. Other files stay.

**Export all…** creates:

| Folder or file | Content |
|---|---|
| `figures` | Each figure as PNG, PDF and layered SVG, with a script for Adobe Illustrator |
| `tables` | Each table as CSV and HTML; `all_tables.html` holds all of them |
| `data` | Daily, trajectory, cell and mean-path values as CSV |
| `GIS` | Cells and cluster paths as GeoJSON; with concentration files also ASCII grids |
| `Study-Tables.xlsx`, `Study-Data.xlsx` | All tables and all data for Excel |
| `Key_numbers.txt` | The main numbers in sentences (also as `.html`) |
| `README.txt` | The settings you used; keep it with the results |
| `source` | The program's source code |

The figures cover the paths of the air, the daily values over time, the clusters, the WPSCF and WCWT maps by season, the arrival-sector
result, retention, and daily and monthly dispersion. The tables cover the daily values by season, the clusters, the regression, the map
cells, the paths and the checks described in section 9.8.

The same inputs and settings always give the same numbers, including the confidence intervals.

**Change titles or arrange a page.** Open the **Layout** tab, choose a figure or table, and press **Build page**.
Double-click a text to edit it and drag an item to move it. **Export…** saves the page as PNG, PDF, EPS, EMF or SVG.

![Layout tab with a figure page](images/manual/06-study-layout.png)

## 5. First map: Trajectory Map

1. Open **Trajectory Map**.
2. Choose **File → Open Trajectory Folder(s)…**. Open `demo-data\2024-01_Jan` and select its `Backward` folder. To load
   more months, repeat this step. If you select a folder with several trajectory folders inside, a list opens; tick the
   ones you want. Backward folders are ticked first, because one analysis needs one direction: **Only forward** changes to
   the forward runs.

   ![248 trajectories on the map](images/manual/08-map-loaded.png)

   This picture shows January and July 2024 together. The line at the bottom tells how many trajectories were loaded.
   Files that cannot be read are listed by name and left out. A copy of a trajectory that is in the folder twice is counted once.
   When you load other trajectories, the analysis map of the earlier ones is removed.

3. Use the **Map** list on the right to control the layers. Click a layer to show or hide it: `[X]` is shown, `[O]` is
   hidden. Drag a layer, or use **Up** and **Down**, to change which one is drawn on top.

   ![Layer list](images/manual/16-layers.png)

4. Choose **File → Import Concentration Data…** and pick `demo_AQI.csv`. The values are matched to the trajectories by
   date. All analyses except **Frequency** and clustering need this step. A window asks what the program cannot know from the
   file; for the demo data press **OK**.

   ![Questions about the file with the daily values](images/manual/18-import.png)

   | Question | Meaning |
   |---|---|
   | Which column … | Asked when the file has more than one column of values |
   | The days in this file are local time: UTC + | HYSPLIT times are UTC. A run that starts at 18 UTC on 1 January reaches Dhaka (UTC + 6) on 2 January, so it needs the value of 2 January. The program suggests the offset from the longitude; correct it if your clock differs. For hourly files it suggests 0. |
   | The date 01/02/2024 in this file means | Asked when every day in the file is 12 or less, so that day and month cannot be told apart |
   | Values below zero are missing values | Keep the tick when numbers such as -99 or -999 stand for "no data". Remove it for a quantity that can be negative. |

5. Press **CWT** on the right, or use the **Analysis** menu.

   ![Analysis menu](images/manual/09-analysis-menu.png)

6. The trajectory lines cover the result. Choose **View → Show Trajectory Lines** to hide them, and again to show them. The
   analysis stays the same. To leave a folder out of the analysis, click its **Trajectories** layer in the **Map** list.

   ![CWT map with the trajectory lines hidden](images/manual/10-cwt.png)

7. To look at one season, month or start height, use **Filter trajectories** at the top right. The map and the analysis
   then use only the trajectories that match, and the analysis on the map is calculated again. The panel shows how many
   trajectories are left. **Show all** removes the filter.

   ![January only, with the CWT map calculated from January](images/manual/17-filter.png)

   - Season and month are those of the start time in the file (UTC). A month is taken from every loaded year.
   - The three lists work together: **January** and **500 m** means January trajectories that start at 500 m.
   - A filter removes clusters from the map. Press **Cluster** again. A window asks whether to cluster only the selected
     trajectories, or all of them and report the selected ones.
   - Fewer trajectories make CWT and PSCF less certain. Check the number in the panel before you use the map.

8. For groups of similar paths, press **Cluster**, set **Number of clusters**, and press **Run Clustering**.
   **Help choose (TSV curve)** helps you pick the number.

   ![Cluster window with statistics](images/manual/11-cluster.png)

   **HYSPLIT-style Plots…** shows the mean path and height of each cluster.

   ![Mean cluster paths](images/manual/12-cluster-plots.png)

9. For a page with title, legend, north arrow and scale bar, choose **File → Page Layout…**, then **Export…**.

   ![Page layout](images/manual/13-page-layout.png)

## 6. Use your own data

You need two things: daily air-quality values and HYSPLIT backward trajectories. Everything else is optional and adds
figures.

**Daily values.** A CSV or text file for as many years as you have, with the column names in the first line:

```
date,AQI
2024-01-01,115
2024-01-02,127
```

- The columns may be separated by commas, semicolons or tabs. A number such as `"1,234.5"` in quotation marks is read as
  1234.5. Excel's "Unicode Text" files are read too.
- Dates may be written `2024-01-31`, `20240131`, `31/01/2024` or `01/31/2024`, also with `.` or `-` and with a time. When every
  day in the file is 12 or less, the day is taken first; set **date order** if that is wrong. `2024-01-31` is the safest form.
- Hourly files work: all rows of one date are averaged to a daily mean.
- Empty fields, `NA`, `-999` and all other negative values count as missing.
- Rows without a real date (such as a last row "Total", 31 February or the year 2204) are left out, and the program says how many.
- The value column may be called `AQI`, `value`, `cityaqi`, `archive_value` or like your quantity, for example `PM2.5`. If your
  columns have other names, write the name or the number of the column in **date** and **value** (the first column is 1).

Two more columns are optional: `status` (`matched`, `conflict` or `missing`), and `reported_date`, the date printed in the
bulletin. Days marked as a conflict or missing, or whose bulletin date differs from their own date, are left out of the
statistics.

**Which quantity?** The study works with any daily quantity. Choose it in **Quantity**:

| Your data | Choose | What happens |
|---|---|---|
| AQI | AQI | Limits 150 and 200, AQI colours. This is the default. |
| PM2.5 in µg/m³ | PM2.5 (µg/m³) | Results in µg/m³, limits 55.4 and 125.4. Map colours follow your data. |
| PM2.5 in µg/m³, but you want AQI | PM2.5 (µg/m³) and tick **convert to US AQI** | The US AQI of each day is computed first. All results are AQI, with limits 150 and 200. |
| PM10 in µg/m³ | PM10 (µg/m³); tick **convert to US AQI** if you want AQI | Limits 254 and 354 µg/m³, or 150 and 200 as AQI. |
| NO2, O3, SO2 or CO | the gas | The limits are empty: write your own, for example from your national standard. Map colours follow your data. |
| Something else | Write its name with the unit in brackets, such as `Black carbon (ng/m³)` | As for a gas. Every figure, table and file uses your name and unit. |

The unit in the list is only a name. If your NO2 is in µg/m³, write `NO2 (µg/m³)`.

**Trajectories.** Make them with NOAA's [HYSPLIT](https://www.ready.noaa.gov/HYSPLIT.php), which is a separate program:

- start at your site (the *receptor*), for example 500 m above ground;
- use a run time of **-72 hours** for backward trajectories (+72 for forward). Other lengths work too: the study uses the length
  that most of your trajectories have, and leaves out runs that ended earlier;
- keep HYSPLIT's normal output of one position per hour. If an hour is missing in a file, the study uses the path up to the gap
  and reports the run as too short; **Trajectory Map** draws all positions that are there;
- make at least one run per day; four (00, 06, 12 and 18 UTC) work well. One file may hold one or several trajectories.
  The study uses one height per start time, the first in the file; **Trajectory Map** uses all heights;
- keep the output files, whose names begin with `tdump`. Pictures and PDF files cannot be read.

**Concentration files (optional).** HYSPLIT writes them with names beginning `cdump`. Use one 72-hour run per day and, for
monthly maps, one run per month. TrajectoryMap tells them apart by length: up to 96 hours is daily, 600 hours or more is
monthly. All files must use the same concentration grid.

**Folders.** Arrange the files like this, and **Fill all from one folder…** finds them for you:

```
My-Study/
├── 00-Daily-AQI/              file with the daily values
├── 01-Trajectories/
│   ├── Backward/              sub-folders are allowed
│   └── Forward/               optional
├── 02-Daily-Concentration/    optional
└── 03-Monthly-Concentration/  optional
```

**Before you run,** change the receptor, its name, the UTC offset, the seasons and the arrival sector. The defaults are
those of a study in Dhaka, Bangladesh. **Fill all from one folder…** takes the receptor from your trajectories.

**After the run,** read the notes. If the trajectories start more than 25 km from the receptor in the settings, a window asks
you to check it; **Use detected point and run again** puts the right point in and repeats the run. Then correct the receptor
name and the UTC offset too. Other notes tell you when the UTC offset does not fit the longitude, and when fewer than 1% of the
days are above the high limit.

**Run time.** One year with four trajectories per day takes about half a minute with all exports. Ten years with backward and
forward trajectories and daily concentration files take about 7 minutes and 1.4 GB of memory. The first run is slower when Windows
has to check thousands of new files for viruses.

## 7. Every setting of the study

| Setting | What it does | Default |
|---|---|---|
| Fill all from one folder… | Fills the five paths from a folder arranged as in section 6 | |
| Daily values (CSV or text) | Your air-quality file | |
| Columns of this file: date, value | Name or number of the column; empty finds it | empty |
| date order | Order of dates such as `03/04/2024`: AUTO, DMY (day first), MDY (month first) or YMD (only dates that begin with the year) | AUTO |
| Quantity | What the file contains, with the unit in brackets | AQI |
| convert to US AQI | Computes the US AQI from PM2.5 or PM10 in µg/m³ | off |
| Limits: high, very high | Limits for PSCF and for counting high days | 150 / 200 |
| CWT colour classes from the data | Seven rounded classes up to your highest value, instead of 25, 50, … 200; ticked by itself for other quantities than AQI | off |
| Backward / Forward trajectories | Folders with `tdump` files; separate several with `;` | |
| only folders named | Reads only folders with this name; empty reads all | Backward / Forward |
| Daily 72 h / Whole-month cdump runs | Folders with concentration files | |
| Receptor (lat, lon) | Where the trajectories start; south and west are negative | 23.796, 90.4248 |
| local day = UTC + | Your time zone, in whole hours | 6 |
| Receptor name | Name written in figures and tables | Dhaka |
| Seasons | Bangladesh 4 or 3 seasons, Northern or Southern Hemisphere, or Custom | Bangladesh 4 seasons |
| Custom seasons | 2 to 4 seasons, every month once, such as `Dry: Nov-Apr; Wet: May-Oct` | |
| Clusters per direction | Number of trajectory groups | 5 |
| Clustering method | Ward, the HYSPLIT method, or HYSPLIT's own `cluster.exe` | Ward |
| PSCF / CWT cell (deg) | Size of a map cell | 0.5 |
| min dates | How many different days a cell needs before it is shown | 5 and 10 |
| PSCF / CWT weights | How cells with few positions are weighed down: by fixed counts, or relative to the mean count as in TrajStat. **Study default** and **TrajStat default** fill in the numbers. | above 80: 1, above 20: 0.72, above 10: 0.42, otherwise 0.05 |
| Arrival sector | Direction to test; choose it before you look at the results. AUTO picks it from the same data, so treat that result as exploratory. | NW |
| share at … h before arrival | When the direction is read | 48 |
| Block bootstrap | Repetitions, block length and seed of the confidence intervals | 3,000, 7 days, 4125 |
| Dispersion distances (km) | What counts as local and as far | 100 / 500 |

## 8. Every menu and button

**AQI & Transport Study**

| Button | What it does |
|---|---|
| Inputs & Settings… | Chooses the files and settings, then runs the analysis |
| Run analysis | Runs again with the last settings |
| Export selected… / Export all… | Saves one item / everything |
| Copy table (for Word/Excel) | Copies the table you see |
| Table style…, Figure 2 style…, Map style…, Chart colours… | Changes fonts, colours and shading |
| Cluster layout (HYSPLIT style)… | Opens the cluster page |
| Help & tutorial (F1) | Opens the built-in tutorial and the licence |

![Built-in help](images/manual/15-help.png)

**Trajectory Map, File menu**

| Item | What it does |
|---|---|
| Open Trajectory… | Opens one trajectory file (tdump, TGS, shapefile or CSV) |
| Open Multiple Trajectories… | Opens several files |
| Open Trajectory Folder(s)… | Opens all trajectory files in the folders you select |
| Open HYSPLIT Concentration (cdump) file(s)… / Open cdump Folder(s)… | Shows concentration on the map |
| Concentration (cdump) Settings… | Changes how the open concentration files are shown |
| Animate Concentration (cdump)… | Plays them, or saves GIF or MP4 |
| Import Concentration Data… | Adds measured values (AQI, PM and so on) to the trajectories. It asks for the column, the local time, the order of day and month and the negative values when the file leaves them open |
| Export Analysis Result… | Saves the grid as GeoTIFF, ASCII grid, shapefile or CSV |
| Export to Google Earth… | Saves KML or KMZ |
| Export Map for Adobe Illustrator… | Saves a layered SVG, and a script that opens it in Illustrator. Keep both files in one folder |
| Page Layout… | Opens the page for printing |
| Save as PNG… / Save High Resolution… | Saves the map as a picture |

**Trajectory Map, other menus**

| Item | What it does |
|---|---|
| Trajectory → Set Station… | Sets the station |
| Trajectory → Grid Settings… | Cell size, extent, weights and shading |
| Trajectory → Trajectory Plot (HYSPLIT style)… | Plot with a height panel |
| Trajectory → Weather Map… | Weather field and wind from a NetCDF or GRIB file |
| Trajectory → 3D View… | Trajectories with their height |
| Analysis → Frequency, CFA, CWT, PSCF, RTWC, SQRT-CWT | Grid statistics, explained in section 9.9 |
| Analysis → Seasonal Report… | Report for all loaded trajectories, or for those that match the filter. Backward trajectories: from which direction the air comes and which countries it passes over. Forward trajectories: in which direction the air goes from the receptor and over which countries. When both kinds are loaded, two reports open |
| Analysis → Selected Event… | Opens chosen trajectories in 3D and labels them on the map. **Highest** or **Lowest** with a **Number** picks the days with the highest or lowest values (import concentration data first); or click rows in the list yourself |
| Analysis → Emission Inventory… | Adds an emission file |
| Analysis → Cluster Analysis… / Cluster Plots… | Groups of similar paths |
| Analysis → Focus / Peak | Smooths the grid / finds its highest points |
| Analysis → Clear Grid Result / Clear Emission Inventory | Removes them from the map |
| View → Color Settings… | Colours of the map |
| View → Show Trajectory Lines | Hides or shows the lines only; the analysis still uses all trajectories |
| Help → Tutorial (F1) / Licence | Opens the built-in help |

Every **Save** and **Export** asks before it replaces a file that is already there.

**Filter trajectories** on the right limits the map, the analyses, the plots, the 3D view, the weather map and the Google
Earth file to one season, month or start height. Concentration (`cdump`) maps have their own season and height choice in
**File → Concentration (cdump) Settings…**.

**Reset**, **Pan** and **Zoom** above the map control the view. **Significance** on the right tests which cells are
statistically significant.

## 9. How the calculations work

Sections 9.1 to 9.8 describe the **AQI & Transport Study**. Section 9.9 lists what differs in **Trajectory Map**. The numbers
given are the defaults. The text says AQI; with another quantity, read its name and unit instead.

### 9.1 Linking AQI to arrivals

Each trajectory start is one *arrival*. Its start time (UTC) is shifted by the UTC offset to a local calendar day, and it gets
the AQI of that day. Days without a verified AQI are left out. The *monthly anomaly* of a day is its AQI minus the mean of
its year and month.

With **convert to US AQI**, the daily mean of PM2.5 is cut to one decimal and that of PM10 to a whole number. The AQI is then
read from the straight line between the ends of its class, and rounded. The table of the US AQI ends at 500. Above it the line of
the last class is continued, and a note names the number of such days:

AQI = (*Ihigh* − *Ilow*) / (*Chigh* − *Clow*) × (*C* − *Clow*) + *Ilow*

| AQI, *Ilow* to *Ihigh* | PM2.5 in µg/m³, *Clow* to *Chigh* | PM10 in µg/m³, *Clow* to *Chigh* |
|---|---|---|
| 0 to 50 | 0.0 to 9.0 | 0 to 54 |
| 51 to 100 | 9.1 to 35.4 | 55 to 154 |
| 101 to 150 | 35.5 to 55.4 | 155 to 254 |
| 151 to 200 | 55.5 to 125.4 | 255 to 354 |
| 201 to 300 | 125.5 to 225.4 | 355 to 424 |
| 301 to 500 | 225.5 to 325.4 | 425 to 604 |

These are the limits of the US EPA of 2024 (40 CFR Part 58, Appendix G). Above the last class its line is continued. An AQI from
one pollutant can be lower than a published AQI, which takes the worst of several pollutants.

### 9.2 Trajectory clustering

- **Ward (default).** Each trajectory is described by its hourly positions from 1 to 72 hours, relative to the receptor.
  Longitude is multiplied by the cosine of the receptor's latitude, so that a degree means about the same distance in both
  directions. At each step the two groups whose union adds the least within-group variance are merged, until the chosen
  number of clusters is left.
- **HYSPLIT method.** A Java version of HYSPLIT's own algorithm, with the same result as `cluster.exe`. It merges the pair that
  raises the total spatial variance (TSV) least. The cluster page shows the change in TSV, which helps you choose the number.

For each cluster you get the number of arrivals, its share, the mean AQI and the share of high days.

### 9.3 PSCF and CWT

The map is cut into cells of 0.5°. Every hourly position (1 to 72 hours) of every arrival with an AQI falls in one cell. For a
cell with *n* positions:

- **PSCF** = *m* / *n*, where *m* is the number of positions from days with AQI above the high limit. It is the probability that
  air through the cell arrives on a high day.
- **CWT** = the mean AQI of the *n* positions. It is the typical AQI of days whose air passed the cell. It needs no limit and
  separates moderate from strong source regions.

Few positions give unstable values, so both are multiplied by a weight:

| Positions in the cell | 10 or fewer | 11 to 20 | 21 to 80 | More than 80 |
|---|---|---|---|---|
| Weight | 0.05 | 0.42 | 0.72 | 1.00 |

With **Relative to the mean count (TrajStat style)**, the limits are multiples of the mean number of positions per cell that has
any: weight 1.00 above 3 times the mean, 0.70 above 1.5 times, 0.42 above the mean, otherwise 0.17. This suits short records or
few trajectories per day. You can change all limits and weights; the table notes and `README.txt` say which were used.

The results are called **WPSCF** and **WCWT**. A cell is shown only if its positions come from at least 5 different days (10 in
the stricter check), so one episode cannot create a hot spot.

### 9.4 Daily share of the arrival sector

For each arrival, the position 48 hours before arrival is compared with the receptor. NW means north of the receptor's
latitude and west of its longitude; the other sectors work the same way. A position exactly on the latitude of the receptor
counts as north, and one exactly on its longitude as east. The share of a day is the part of that day's
arrivals that came from the sector, from 0 to 1. Days with share 1 are called all-sector days and days with share 0
no-sector days.

**AUTO** takes the quadrant whose mapped cells have the highest mean CWT, weighted by the number of positions. The same data
then choose and test the sector, so treat the result as exploratory.

### 9.5 Within-month regression

The question is: within the same month, are days with more air from the sector more polluted? The model is:

AQI of a day = month level + *b1* × sector share + *b2* × local retention + error

- The month level is a separate constant for every year and month. It removes differences between seasons and months, so *b1*
  comes only from day-to-day differences inside each month.
- Local retention is used only when daily concentration files are given. The model is also fitted without it.
- The fit uses least squares. Results are given as AQI points per 25 percentage points of share (0.25 × *b1*).

The table also gives the slope without month levels, and checks at 24 and 72 hours, with UTC days and with all reports.

### 9.6 Confidence intervals

The AQI of one day resembles that of the day before, so drawing single days at random would give intervals that are too
narrow. The block bootstrap draws whole weeks. Within each year and month:

1. draw 5 random start days;
2. take 7 days in a row from each, continuing at the start of the month when its end is reached, and cut the total to the
   length of the month;
3. fit the regression again on these days.

This is repeated 3,000 times. The 2.5th and 97.5th percentiles of the slopes are the 95% interval. The random numbers come from
NumPy's PCG64 generator with seed 4125, so a Python analysis with the same method and seed gives the same intervals.

### 9.7 Retention and dispersion

For each daily 72-hour backward concentration run, the lowest-level field is added up over all periods, and the distance of
each cell from the receptor is measured along the Earth's surface:

- **Local retention** is the share within 100 km. High retention means that the air had stayed nearby, so local emissions could
  build up.
- **R50** and **R90** are the distances that contain 50% and 90% of the total.
- **Far share** is the part beyond 500 km.

Backward runs show where the air came from; forward runs show where it goes. The dispersion maps show daily runs by season and
the whole-month runs.

### 9.8 Checks on the results

The study repeats the maps with cells of 0.25°, 0.5° and 1°, with full weight from 61, 81 and 101 positions (2.5, 3 and 3.5 times the mean with relative weights), without weights, and
with at least 5 or 10 days per cell. It also gives the days and mean AQI by year, and the regression with other measures of
retention. Use these tables to see whether your conclusion depends on one choice.

### 9.9 What differs in Trajectory Map

- **Weights.** They depend on the average number of positions per cell: 1.00 from 3 times the average, 0.70 from 1.5 times, 0.42
  from the average, and 0.17 below it. You can change them or switch them off in **Trajectory → Grid Settings…**, so a CWT or PSCF
  map can differ from the one in the study.
- **Methods.** Some names are used in different ways in the literature. This is what the program calculates for each cell:

  | Method | Value of a cell |
  |---|---|
  | Frequency | Share of the trajectories that pass through it; each trajectory counts once |
  | PSCF | Share of its hourly positions that belong to high-concentration trajectories |
  | CWT | Mean concentration, weighted by the time the trajectories spend in it |
  | CFA | Mean concentration of the trajectories that cross it; each counts once. The published method averages the logarithm and weights it by time. |
  | RTWC | Mean concentration, weighted by the share of its travel time that each trajectory spends in it. The redistribution step of the published method is not included. |
  | SQRT-CWT | Square root of CWT, which brings out weaker areas. It is not SQTBA (Simplified Quantitative Transport Bias Analysis). |

  In a paper, describe the calculation and do not cite only the name.
- **Filter.** With a season, month or height chosen, every method uses only the matching trajectories. The grid and the PSCF
  limit (a percentile of the measured values) are still taken from all loaded trajectories, so maps of different seasons can be
  compared. The settings file saved with **Export Analysis Result…** names the filter.
- **Daily values.** The start time of a trajectory is shifted by the UTC offset that you confirm at the import, as in section 9.1.
  Several rows of one day are averaged.
- **Clustering.** Besides Ward and the HYSPLIT method, you can choose k-means by distance (Euclidean) or by direction (Angle).
- **Significance.** The measured values are shuffled among the trajectories many times. A cell is significant when its real
  value is higher than in almost all shuffles.

## 10. Move, update or remove

Close the program first. For the plugin, close MeteoInfoMap.

| | A. Portable program | B. Plugin in MeteoInfoMap |
|---|---|---|
| Move | Move or copy the whole `TrajectoryMap` folder, also to a USB drive | Copy the `plugins\TrajectoryMap` folder to the other MeteoInfo folder |
| Update | Extract the new version into a new folder and delete the old one | Replace the jar with the new one; never keep two |
| Remove | Delete the folder | Delete the `plugins\TrajectoryMap` folder |

Your last settings are kept for your Windows account in the registry, under `HKEY_CURRENT_USER\Software\JavaSoft\Prefs`.
They do not travel with the folder. TrajectoryMap works offline and sends your data nowhere.

## 11. Problems and answers

**Starting the portable program**

| Problem | Answer |
|---|---|
| It does not start | Extract the whole zip first, and keep `app` and `runtime` beside `TrajectoryMap.exe`. |
| Windows shows a warning | See step 3 of [section 2](#a-portable-program-for-windows). |

**Starting the plugin**

| Problem | Answer |
|---|---|
| It is not in the Plugin Manager | Press **Update List**. Check that the jar is in `plugins\TrajectoryMap`, that its name ends in `.jar`, and that no other jar is there. Then restart MeteoInfoMap. |
| The tools are missing from the menu | Click **TrajectoryMap on/off**, or tick it in **Plugin Manager**. |
| MeteoInfoMap runs out of memory | Start it with more memory, for example `-Xmx4G` in its start file `mimap.bat`. |

**Working with data (both)**

| Problem | Answer |
|---|---|
| "No backward trajectories found" | Select the folder that contains the `Backward` folders. If yours have another name, write it in **only folders named**, or empty that box. |
| The bottom line shows 0 tracks | The files are not HYSPLIT `tdump` files, or the folder name filter skipped them. |
| "The daily file has no … column" | Check **Quantity**. If it is right, write the name or number of your column in **value**; the message lists the columns. |
| The dates are read in the wrong order | Set **date order** to DMY or MDY. |
| "Please check the receptor" | The trajectories start more than 25 km from your receptor. Press **Use detected point and run again**, then correct the receptor name and the UTC offset. |
| "CHECK THE LOCAL TIME" | The UTC offset does not fit the longitude. Correct **local day = UTC +**. |
| "The limits probably do not suit …" | Fewer than 1% of the days are above the high limit. Choose limits that fit your quantity. |
| The high limit is empty | For gases and your own quantity you decide the limits. Write both numbers. |
| Titles or labels still say AQI | You wrote that text yourself before, and your own texts are kept. Type the new name, or press **Journal default** beside the figure. |
| "… needs about … GB of memory" | Clustering compares every pair of trajectories. Use fewer trajectories, or give Java more memory: `-Xmx6G` in `mimap.bat`. |
| Files were skipped | The note after the run gives the reason: the run ended early, the file is damaged, or another trajectory has the same start time. |
| "a position is outside the world" | A latitude above 90 or a longitude above 360 is in the file. It is damaged, or its columns are in another order. Run HYSPLIT again for that date. |
| "The dates in the first column cannot be read" | In Trajectory Map the date must be in the first column. Write it as `2024-01-31`. |
| The analysis disappeared from the map | You loaded other trajectories or other daily values, so the old result no longer fits. Press the analysis again. |
| "The model top of the … forward paths is not known" | Only a list made together with the HYSPLIT runs tells it: `File-Provenance.csv` with the columns `file` and `model_top_m_agl`, in the folder of the trajectories. Without that file the study is complete, and only this one number is missing. |
| Many days are missing | Read the notes after the run: they say which rows were skipped. The trajectories must also cover the same days. |
| Maps are empty or in the wrong place | Check the receptor coordinates and the UTC offset; a wrong offset links arrivals to the wrong days. |
| Few cells on the PSCF and CWT maps | Lower **min dates** or use a larger cell. |
| "No day is above the high limit" | PSCF counts only days above that limit. Lower **high** in **Inputs & Settings…**, for example to a value that one day in four exceeds. |
| Lines say (no data) | Those figures need forward trajectories or `cdump` files. |
| The weather map cannot open a file | Use the portable program or MeteoInfoMap; the jar on its own cannot read NetCDF or GRIB files. NcML and XML files are refused, because they can make a program read other files or web pages. |
| Custom seasons are refused | Every month must be in exactly one season, with 2 to 4 seasons in all. |
| "Please import concentration data first" | Do step 4 of [section 5](#5-first-map-trajectory-map). |
| No result is visible after an analysis | Hide the trajectory lines: step 6 of [section 5](#5-first-map-trajectory-map). |
| "No trajectory layer is ticked" | Click a **Trajectories** layer so that it shows `[X]`. |
| "No trajectory matches the filter" | The season, month and height do not occur together. Change one, or press **Show all**. |
| `cluster.exe` is not found | Install HYSPLIT in `C:\hysplit`; the program asks once before it starts anything from that folder. Or copy its `exec` programs into a folder named `hysplit` beside the jar (`plugins\TrajectoryMap\hysplit`, or `app\hysplit` in the portable program). Or choose Ward or the HYSPLIT method, which need no other program. |

Something else? Open an [issue](https://github.com/Shahidccr/TrajectoryMap/issues) and say what you did, what you expected
and what happened. Do not attach private data.

---

TrajectoryMap © 2026 Shahidul Islam (shahidccr@gmail.com). Free software under the GNU Lesser General Public License,
version 3 or later.
