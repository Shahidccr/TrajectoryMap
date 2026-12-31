# Tests

The tests are plain Java programs without a test library. They use invented data only.

| File | What it checks |
|---|---|
| `SmokeTest` | The built jar: all classes load, the plugin adds both tools, unusual trajectory files are read, the study runs on the demo data and every export format is written. It also runs `StudyTest`. |
| `StudyTest` | The study with other data: 1, 2 and 10 years, separators, date forms, hourly rows, missing codes, columns with other names, other quantities, the US AQI conversion at every class limit, endpoint weights, colour classes, warnings, and the Inputs & Settings page. |
| `DemoCdump` | Writes small invented concentration files, so the dispersion figures can be tested. |

## Run them

```
mvn install
python tools/make_demo_data.py
java -Djava.awt.headless=true -cp "target/trajectorymap-1.0.2.jar;target/test-classes;target/classes" org.meteothink.trajmap.SmokeTest target/trajectorymap-1.0.2.jar demo-data target/smoke
```

Use `:` instead of `;` on Linux and macOS. Run the last line with Java 8 and with Java 21. A test that fails stops with a
message; the exit code is then not 0. GitHub runs the same steps for every pull request (`.github/workflows/build.yml`).

## Demo data

`python tools/make_demo_data.py [folder] [first year] [last year]` writes invented backward trajectories (four per day) and daily AQI
values for a site at 45° N, 10° E. Without arguments the folder is `demo-data` and the years are 2024 and 2025. The same arguments
always give the same files, and `SmokeTest` expects the files made without arguments.

## Results must not change by accident

With the default settings, the same input must give the same output. Before you change a calculation, a figure or a table:

1. export everything with the old jar (**Export all…**) into one folder;
2. export again with the new jar, the same input and the same settings into another folder;
3. compare the two. Every CSV and HTML table, every pixel of the PNG figures and every value in the Excel files must be the same.
   Only descriptive text (`README.txt`, the sheet "About") and file dates may differ.

If a difference is intended, say in the pull request which numbers change and why.
