# Security

TrajectoryMap runs inside MeteoInfoMap on your own computer. It reads trajectory, concentration and AQI files that
you choose and writes output only to folders that you choose. It does not connect to the internet, collect data or
send anything anywhere. The optional HYSPLIT `cluster.exe` route starts HYSPLIT's own programs from the HYSPLIT
folder on your computer; before it uses `C:/hysplit` it asks you once.

Input files are treated as data only: text from them is never shown as HTML, NcML and XML files are refused, file names and
column names cannot become Excel formulas in the exported CSV files, and damaged sizes are checked before memory is reserved.

## Supported versions

| Version | Security fixes |
|---|---|
| 1.0.2 (latest release) | Yes |
| Older builds | No – please update to the latest release |

## Reporting a problem

Please do not describe a security problem in a public issue.

- Use GitHub's private form: [Report a vulnerability](https://github.com/Shahidccr/TrajectoryMap/security/advisories/new). Only the maintainer sees it.
- If you cannot use the form, write to the address in the copyright line of the [README](README.md#licence).
- Include what you found, how to reproduce it (for example a file that triggers the problem) and the plugin and
  MeteoInfoMap versions.

The maintainer aims to reply within one week. If the problem is confirmed, it will be fixed in a new release, and
you will be credited in the release notes unless you prefer not to be.

## Good practice for users

- Download the jar only from this repository's Releases page.
- Open input files only from sources you trust.
