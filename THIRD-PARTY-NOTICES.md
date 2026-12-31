# Third-party notices

TrajectoryMap is licensed under LGPL-3.0-or-later. It contains or uses the following work of others.

## Included in the released jar

**JCodec 0.2.5** (http://jcodec.org), relocated to `org.meteothink.trajmap.lib.jcodec`:

```
MP4 (H.264) video export uses JCodec 0.2.5 (http://jcodec.org), bundled under the
package org.meteothink.trajmap.lib.jcodec. JCodec is distributed under the FreeBSD
(2-clause BSD) licence:

Copyright 2008-2019 JCodecProject. All rights reserved.
Redistribution and use in source and binary forms, with or without modification, are
permitted provided that the following conditions are met:
1. Redistributions of source code must retain the above copyright notice, this list of
   conditions and the following disclaimer.
2. Redistributions in binary form must reproduce the above copyright notice, this list of
   conditions and the following disclaimer in the documentation and/or other materials
   provided with the distribution.
THIS SOFTWARE IS PROVIDED BY THE COPYRIGHT HOLDERS AND CONTRIBUTORS "AS IS" AND ANY EXPRESS
OR IMPLIED WARRANTIES ARE DISCLAIMED. IN NO EVENT SHALL THE COPYRIGHT HOLDER OR CONTRIBUTORS
BE LIABLE FOR ANY DAMAGES ARISING IN ANY WAY OUT OF THE USE OF THIS SOFTWARE.
```

**JAAD** (http://jaadec.sourceforge.net), package `net.sourceforge.jaad`, comes inside JCodec. Its source files state
that it is distributed under the Public Domain license, and that changes by the JCodec project are under the FreeBSD
licence above.

**FreeHEP VectorGraphics 2.4** and freehep-io 2.2.2 (https://github.com/freehep/freehep-vectorgraphics), packages
`org.freehep`, unmodified, two unused classes left out. Copyright 2000-2009 CERN, SLAC and the University of California Santa Cruz. Licensed under
the LGPL 2.1 or the Apache License 2.0.

**Natural Earth** coastlines, borders, countries and administrative areas (https://www.naturalearthdata.com), public domain,
partly obtained through world-atlas (countries: `countries-50m.json` of world-atlas 2.0.2, some short names written in full):

```
Copyright 2013-2019 Michael Bostock

Permission to use, copy, modify, and/or distribute this software for any purpose
with or without fee is hereby granted, provided that the above copyright notice
and this permission notice appear in all copies.

THE SOFTWARE IS PROVIDED "AS IS" AND THE AUTHOR DISCLAIMS ALL WARRANTIES WITH
REGARD TO THIS SOFTWARE INCLUDING ALL IMPLIED WARRANTIES OF MERCHANTABILITY AND
FITNESS. IN NO EVENT SHALL THE AUTHOR BE LIABLE FOR ANY SPECIAL, DIRECT,
INDIRECT, OR CONSEQUENTIAL DAMAGES OR ANY DAMAGES WHATSOEVER RESULTING FROM LOSS
OF USE, DATA OR PROFITS, WHETHER IN AN ACTION OF CONTRACT, NEGLIGENCE OR OTHER
TORTIOUS ACTION, ARISING OUT OF OR IN CONNECTION WITH THE USE OR PERFORMANCE OF
THIS SOFTWARE.
```

## Added in the portable edition only

These are unmodified and stay separate files, so each can be replaced. Licence texts are inside the jars or at the links.

- **NetCDF-Java 5.11.0** (cdm-core, grib, httpservices, udunits, libaec-jna), BSD 3-Clause, UCAR/Unidata:
  https://github.com/Unidata/netcdf-java
- Its dependencies in the `app` folder, among them Guava 33.7.2, Apache HttpComponents, Commons, Joda-Time and JCommander
  (Apache 2.0), Protocol Buffers and RE2/J (BSD 3-Clause), SLF4J (MIT), JNA (LGPL 2.1 or Apache 2.0), JDOM (JDOM licence)
  and JJ2000 (JJ2000 licence).
- **Eclipse Temurin / OpenJDK 21** runtime, GPL 2 with Classpath Exception; notices in `runtime/legal`, source code at
  https://github.com/adoptium/jdk21u

## Used but not included

- **MeteoInfo / MeteoInfoMap** (http://www.meteothink.org/), LGPL. The two files in
  `src/main/java/org/meteoinfo/geo/plugin/` only declare its plugin interfaces for compiling and are left out of the jar.
- **HYSPLIT** (NOAA Air Resources Laboratory). Obtain it from NOAA under NOAA's own terms.

## Algorithms written anew in Java

- Clustering as done by HYSPLIT's `cluster.exe` (`HysplitMethod.java`).
- NumPy's `default_rng` random numbers: SeedSequence and PCG64 (`NumpyRng.java`).
