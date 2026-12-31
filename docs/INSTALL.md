# Install TrajectoryMap

From the download page to the first run, in about five minutes. TrajectoryMap is free, and you need no GitHub account.

- [1. Download](#1-download)
- [2. Install](#2-install)
  - [A. Windows program](#a-windows-program)
  - [B. Plugin in MeteoInfoMap](#b-plugin-in-meteoinfomap)
  - [C. Linux, macOS or your own Java](#c-linux-macos-or-your-own-java)
- [3. Check that it works](#3-check-that-it-works)
- [4. Update or remove](#4-update-or-remove)
- [5. If something goes wrong](#5-if-something-goes-wrong)

## 1. Download

1. Open [github.com/Shahidccr/TrajectoryMap](https://github.com/Shahidccr/TrajectoryMap) and click **Releases** on the right. On a
   narrow screen it is further down the page.

   ![Releases on the right side of the project page](images/install/01-releases.png)

2. Under **Assets**, click the file you need. If **Assets** is closed, click it first.

   ![Files under Assets](images/install/02-assets.png)

   | You want | Download |
   |---|---|
   | **A.** A program for Windows. Choose this if you are not sure. | `TrajectoryMap-1.0.2-windows-portable.zip` |
   | **B.** A plugin in MeteoInfoMap | `trajectorymap-1.0.2.jar` |
   | **C.** Linux, macOS, or Windows with your own Java | `trajectorymap-1.0.2.jar` |
   | Data to try it with | `TrajectoryMap-demo-data.zip` |

   Do not use **Source code** or the green **Code** button. They hold the program text for developers, not a program you can start.

If the browser asks whether to keep the file, choose **Keep**. Later versions have a higher number in the file names.

## 2. Install

### A. Windows program

You need 64-bit Windows and about 200 MB of disk space. Java is inside, and no administrator rights are needed.

1. Right-click `TrajectoryMap-1.0.2-windows-portable.zip`, choose **Extract All…**, pick a folder such as `D:\TrajectoryMap` and press
   **Extract**. Do not start the program from inside the zip.
2. In the extracted folder, open `TrajectoryMap`. Keep these files and folders together:

   ```
   TrajectoryMap\
   ├── TrajectoryMap.exe     start this
   ├── app\
   └── runtime\
   ```

3. Double-click **TrajectoryMap.exe**.
4. The first time, Windows may show **Windows protected your PC**, because the program has no paid certificate. If you
   downloaded it from the page above, click **More info**, then **Run anyway**.
5. The start window opens. Press the tool you want.

   ![Start window](images/manual/01-start.png)

For an icon on the desktop, right-click `TrajectoryMap.exe` and create a shortcut. Do not move the `.exe` itself.

### B. Plugin in MeteoInfoMap

You need [MeteoInfoMap](http://www.meteothink.org/) 4.x. Start it once to see that it works, then close it.

1. Open the MeteoInfo folder, then its `plugins` folder. Make a new folder named `TrajectoryMap` and copy the jar into it. Do not
   extract the jar:

   ```
   MeteoInfo\
   └── plugins\
       └── TrajectoryMap\
           └── trajectorymap-1.0.2.jar
   ```

2. Start MeteoInfoMap and choose **Plugin → Plugin Manager**.
3. Press **Update List** (1), then tick **TrajectoryMap on/off** (2). Close the window. You do this only once.

   ![Plugin Manager](images/install/03-plugin-manager.png)

4. The two tools are now in the **Plugin** menu.

   ![Plugin menu with the two tools](images/install/04-plugin-menu.png)

### C. Linux, macOS or your own Java

1. Install Java 8 or newer, for example from [adoptium.net](https://adoptium.net/). `java -version` shows whether you have it.
2. Double-click the jar, or open a terminal in its folder and type:

   ```
   java -jar trajectorymap-1.0.2.jar
   ```

The same start window opens. Only NetCDF and GRIB weather files cannot be opened this way. macOS has not been tested.

## 3. Check that it works

1. Extract `TrajectoryMap-demo-data.zip`.
2. Open **AQI & Transport Study** and follow the first run in the
   [user manual](USER-MANUAL.md#3-first-run-aqi--transport-study). It takes a few minutes.
3. The line at the bottom should read `AQI: 731 days | backward 2924, forward 0 tracks`. Then everything works.

You can compare your download with the original. In PowerShell, in the download folder:

```
Get-FileHash TrajectoryMap-1.0.2-windows-portable.zip
```

The long number must be the one in `SHA256SUMS.txt` on the download page. Capital and small letters do not matter.

## 4. Update or remove

Close the program first. For the plugin, close MeteoInfoMap.

| | A. Windows program | B. Plugin |
|---|---|---|
| Update | Extract the new version into a new folder and delete the old folder | Replace the jar with the new one; never keep two |
| Remove | Delete the folder | Delete the folder `plugins\TrajectoryMap` |

## 5. If something goes wrong

| Problem | Answer |
|---|---|
| Nothing happens when you start `TrajectoryMap.exe` | Extract the whole zip first, and keep `app` and `runtime` beside the `.exe`. |
| Windows blocks it and there is no **Run anyway** | Your computer, or your organisation, allows only signed programs. Use way C, or ask your administrator. |
| The jar opens as a zip, or arrived as `trajectorymap-1.0.2.jar.zip` | Do not extract it. Its name must end in `.jar`. |
| Double-clicking the jar does nothing | Start it in a terminal (way C, step 2). The message there tells what is missing, usually Java. |
| TrajectoryMap is not in the Plugin Manager | Press **Update List**. Check that the jar is in `plugins\TrajectoryMap` and that no other jar is there. Then restart MeteoInfoMap. |
| The tools are not in the **Plugin** menu | Tick **TrajectoryMap on/off** in the Plugin Manager. |

More answers are in the [user manual](USER-MANUAL.md#11-problems-and-answers). Something else? Open an
[issue](https://github.com/Shahidccr/TrajectoryMap/issues) and say what you did and what happened.
