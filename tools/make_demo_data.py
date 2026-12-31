"""Synthetic demo data for TrajectoryMap: invented 72 h back trajectories (HYSPLIT tdump format) and a daily AQI CSV
for a demo site at 45 N, 10 E. No real data. Used for the README images.
Usage: python tools/make_demo_data.py [folder] [first year] [last year]
Without arguments: folder ./demo-data, years 2024 to 2025. The same arguments always give the same files.
"""
import math, random, os, sys, datetime as dt
random.seed(7)
LAT0, LON0 = 45.0, 10.0
out = sys.argv[1] if len(sys.argv) > 1 else 'demo-data'   # output folder
first = int(sys.argv[2]) if len(sys.argv) > 2 else 2024
last = int(sys.argv[3]) if len(sys.argv) > 3 else max(first, 2025)
if last < first: sys.exit('The last year must not be before the first year.')
os.makedirs(out, exist_ok=True)
def move(lat, lon, km, brg):
    b = math.radians(brg)
    lat2 = lat + km * math.cos(b) / 111.0
    lon2 = lon + km * math.sin(b) / (111.0 * math.cos(math.radians((lat + lat2) / 2)))
    return lat2, lon2
d0, d1 = dt.date(first, 1, 1), dt.date(last, 12, 31)
phi, stag, noise = 270.0, 0.0, 0.0
rows = []
day = d0
while day <= d1:
    doy = day.timetuple().tm_yday
    # regime: mostly westerly, sometimes NE continental or N, slow on stagnant days
    r = random.random()
    if r < 0.12: phi = random.choice([45, 60, 30]) + random.gauss(0, 15)
    elif r < 0.20: phi = random.choice([350, 0, 330]) + random.gauss(0, 15)
    elif r < 0.30: phi = random.choice([250, 270, 290, 220]) + random.gauss(0, 15)
    else: phi = phi + random.gauss(0, 18)
    winter = math.cos(2 * math.pi * (doy - 15) / 365.25)
    stag = 0.6 * stag + 0.4 * (random.random() < 0.25 + 0.15 * winter)
    speed = min(38.0, max(4.0, random.lognormvariate(math.log(20), 0.3) * (0.45 if stag > 0.5 else 1.0)))
    ne = 0
    for hh in (0, 6, 12, 18):
        start = dt.datetime(day.year, day.month, day.day, hh)
        p = phi + random.gauss(0, 14); k = random.uniform(-0.9, 0.9); v = speed * random.uniform(0.8, 1.2)
        lat, lon, z = LAT0, LON0, 500.0
        b = (p % 360); climb = 14 if 200 < b < 320 else (9 if b >= 320 or b < 20 else 2)
        pts = [(0, lat, lon, z)]
        for t in range(1, 73):
            lat, lon = move(lat, lon, v * (1 + 0.006 * t), p + k * t)
            z = max(20.0, z + random.gauss(climb, 25)); pts.append((t, lat, lon, z))
        if pts[48][1] >= LAT0 and pts[48][2] >= LON0: ne += 1
        d = f'{out}/{day.year}-{day.month:02d}_{start.strftime("%b")}/Backward'
        os.makedirs(d, exist_ok=True)
        with open(f'{d}/tdump{start:%y%m%d%H}', 'w') as f:
            f.write('     1     1\n    DEMO    %2d %5d %5d     0     0\n' % (start.year % 100, start.month, start.day))
            f.write('     1 BACKWARD OMEGA   \n')
            f.write('    %2d %5d %5d %5d %8.3f %8.3f %7.1f\n' % (start.year % 100, start.month, start.day, hh, LAT0, LON0, 500.0))
            f.write('     1 PRESSURE\n')
            for t, la, lo, zz in pts:
                tm = start - dt.timedelta(hours=t)
                f.write('     1     1 %5d %5d %5d %5d     0     0 %7.1f %8.3f %8.3f %8.1f %8.1f\n'
                        % (tm.year % 100, tm.month, tm.day, tm.hour, -float(t), la, lo, zz, 1013.0 - zz / 9.0))
    noise = 0.65 * noise + random.gauss(0, 16)
    aqi = 85 + 45 * winter + 55 * (ne / 4.0) + 35 * stag + noise
    if random.random() > 0.03: rows.append((day.isoformat(), int(round(min(400, max(15, aqi))))))
    day += dt.timedelta(days=1)
with open(f'{out}/demo_AQI.csv', 'w') as f:
    f.write('date,AQI\n'); [f.write(f'{a},{b}\n') for a, b in rows]
print(len(rows), 'AQI days')
