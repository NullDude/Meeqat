# Meeqat calculation parameters and sources

Everything is computed on the device from the coordinates and the date. No API, no network, no bundled timetable.

## Times

| Item | Rule |
|---|---|
| Fajr (الفجر) | sun 19.5° below the horizon (Egyptian General Authority of Survey convention) |
| Fajr Sadiq (الفجر الصادق) | sun 16.3° below the horizon, an angle of its own |
| Sunrise / Maghrib | centre of the sun 0.833° below the horizon |
| Dhuhr | solar noon + 1 minute (ihtiyat) |
| Asr | shadow factor 1 (Shafii, default) or 2 (Hanafi), from the settings |
| Isha | sun 17.5° below the horizon |

Both Fajr rows are always calculated and always shown. The «أذان الفجر» setting only chooses which of them raises the
adhan or the reminder; it never changes a time and never hides a row. Default: both.

The Sadiq angle is stored as `SadiqMode.angleBelowHorizon` (default -16.3°) so a stored value from an older build
keeps working; `PrayerCalculator` uses its absolute value with the same hour-angle helper as the other twilight times.
The earlier 36-value deduction table is gone, and nothing reads it any more.

## Engine

Low-precision solar position (Astronomical Almanac style), evaluated at local solar noon for the given coordinates;
declination and equation of time are recomputed there rather than at 00:00 UT. Every time is rounded to the nearest
minute, and latitude outside -66°..66° is rejected. Time zone `Africa/Cairo` through `java.time` (Android tzdata);
no hardcoded UTC offset.

## Sources

Checked on 2026-12-02: salaahdaily.com/methods/egyptian (Isha 17.5, Dhuhr +1 ihtiyat), quranonlineread.com/prayer-times/methods/egyptian
(Maghrib at sunset, Isha 17.5), praytimes.org/docs/calculation (formulae).

## Validation done

Compared with the AlAdhan API (method 5, Cairo) for 21 Dec 2026 and 15 Jun 2026: all non-Fajr times within 2 minutes
(Dhuhr compared after the +1 minute precaution). The 19.5° Fajr was checked the same way on sample dates and came
within 2 minutes. Whether these match every printed Egyptian timetable to the minute was not independently confirmed;
the app does not claim official equivalence, and the README says a minute or two of difference from a mosque table is
expected.

## Locations

`data/EgyptLocations.kt`: 27 governorates, 154 cities/centres with approximate city-centre coordinates compiled for
this app (not survey-grade). Villages are not invented: use the nearest city, GPS, or manual coordinates.

## Alert delivery

The plan is recomputed at fire time and every due event is delivered, including two in the same minute (Fajr and Fajr
Sadiq). Delivered keys are remembered so nothing repeats. If two adhans are due together, only the later one plays
audio and the other becomes a normal notification. Exact alarms can be denied by the user or delayed by battery
optimisation on some vendors, and a missing or deleted audio file falls back to a normal notification; no guarantee is
claimed without real-device testing.
