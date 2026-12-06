# Hub Vertiport, Weather, and NOTAM Aviation Specification

> [Back to standards index](../README.md)

Target microservices: `hub`, `weather-ais`.

## Reference Sources

- [`FAA-AC-150-5390-2D-Heliport-Design.pdf`](../references/08-vertiport-hub-design/FAA-AC-150-5390-2D-Heliport-Design.pdf) (Chapters 1 and 2)
- [`FAA-EB-105A-Vertiport-Design.pdf`](../references/08-vertiport-hub-design/FAA-EB-105A-Vertiport-Design.pdf) (Sections 1.5, 2.0 to 4.3, Table 6-1)
- [`EASA-PTS-VPT-DSN-Vertiports.pdf`](../references/08-vertiport-hub-design/EASA-PTS-VPT-DSN-Vertiports.pdf) (Chapters A, C, D, E)
- [`FAA-H-8083-28B-Aviation-Weather-Handbook.pdf`](../references/09-weather-notam-ais/FAA-H-8083-28B-Aviation-Weather-Handbook.pdf) (Chapter 3)
- [`FAA-Order-JO-7930.2U-NOTAM.pdf`](../references/09-weather-notam-ais/FAA-Order-JO-7930.2U-NOTAM.pdf) (Changes 1 and 2, Chapters 4, 7, 8)
- [`EU-2021-664-U-Space-Framework.pdf`](../references/01-easa-uas-uspace/EU-2021-664-U-Space-Framework.pdf) (Article 12)
- [`TT-39-2025-TT-BQP-Tieu-Chuan-Ky-Thuat-UAV.pdf`](../references/07-vietnam-uav-regulations/TT-39-2025-TT-BQP-Tieu-Chuan-Ky-Thuat-UAV.pdf) (Annex I Sec. 2.6, 4.3)
- [`TT-146-2025-TT-BQP-Dao-Tao-Phan-Cap-UAV.pdf`](../references/07-vietnam-uav-regulations/TT-146-2025-TT-BQP-Dao-Tao-Phan-Cap-UAV.pdf) (Annex II Part II item 4)

## 1. Heliport and Vertiport Siting and Geometry (`FAA AC 150/5390-2D`)

### Required physical elements (Section 1.3, p. 12)
Every landing facility requires clear approach/departure paths, a clear ground maneuvering area, a Final Approach and Takeoff Area (`FATO`), a Touchdown and Liftoff Area (`TLOF`), a safety area, and a wind cone.

### Minimum dimensions by controlling aircraft dimension `D` (Table 2-1, p. 38)
| Element | General aviation / PPR | Transport | Hospital |
| :--- | :--- | :--- | :--- |
| TLOF length and width | `0.83 D` (at least `2x` undercarriage max dimension or `0.83 D` per Sec. 2.7.2.1) | `0.83 D`, minimum `50 ft` (`15.2 m`) | `0.83 D`, minimum `40 ft` (`12.2 m`) |
| FATO length and width | `1.50 D` | `1.66 D`, minimum `100 ft` (`30.5 m`) | `1.50 D` |
| Minimum separation between TLOF and FATO perimeters | `0.34 D` | `0.34 D` | `0.34 D` |
| Safety area width around FATO | See Table 2-4 | `0.42 D`, minimum `30 ft` (`9.1 m`) | See Table 2-4 |

- Dimensions above apply below `1,000 ft` MSL; elevations above `1,000 ft` MSL require Table 2-1 adjustment per paragraph 2.8.5 (p. 38).
- Static vs. dynamic load bearing (Sec. 2.7.1, p. 39): a TLOF inside a FATO is designed for dynamic loads, while parking TLOFs outside a FATO are designed for static loads.
- Siting turbulence and EMI hazards (Sec. 2.5.3, pp. 35 to 36): evaluate airflow turbulence from nearby buildings, trees, and terrain across the FATO and final approach/departure paths; elevated rooftop facilities generally benefit from at least a `6 ft` (`1.8 m`) air gap above roof level; mark electromagnetic interference (EMI) hazards near high-power electrical equipment or MRIs.

### FAA Vertiport Supplement (`FAA EB 105A`, December 27, 2024)
- Reference VTOL aircraft (`Table 1-1`, pp. 14 to 15): distributed electric propulsion with `>= 3` propulsive units and `>= 2` battery systems, MTOW `<= 12,500 lbs` (`5,670 kg`), controlling dimension `D <= 50 ft` (`15.2 m`), land-based VMC vertical takeoff/landing with hover out of ground effect (`HOGE`).
- Geometry based on propulsion dimension `RD` (`Sec. 2.1` to `2.4`, `Table 2-1`, pp. 2, 16 to 24): defines `RD` as the diameter of the smallest circle enclosing just the propulsion units; minimum dimensions are `TLOF = 1 RD`, `FATO = 2 RD`, and `Safety Area = 2.5 D`. Solid FATO surfaces prevent loose debris under downwash, maintain positive drainage (`1.5%` to `5.0%` gradient with a `10 ft` / `3 m` rapid-runoff shoulder at `3.0%` to `5.0%`, landing-area negative gradient `<= 2%`), limit frangible fixed-by-function nav-aids to `<= 2 in` (`51 mm`) above TLOF, and provide rooftop fall protection above `4 ft` (`1.2 m`; recommended `>= 30 in` / `0.8 m`) using `5 ft` (`1.5 m`) nets rated for `25 lbs/sq ft` (`122 kg/sq m`).
- Downwash/Outwash Caution Area (`DCA`, `Sec. 2.5`, pp. 24 to 25): operational control perimeter established wherever air velocity can meet or exceed `34.5 mph` (`55.5 kph`), extending beyond the safety area and accounting for taxi/parking movements plus nearby venturi channels.
- Parking, markings, and runway separation (`Sec. 3.1`, `4.2` to `4.3`, `Table 6-1`, pp. 31 to 35, 53): hover/air-taxi parking stands must match or exceed FATO size with dynamic load-bearing capacity and lithium-battery thermal-runaway firefighting clearance; TLOF displays `'H'` with `'VTL'` markings (`3 ft` to `5 ft` height, `5 ft` / `1.5 m` preferred) and an `RD` / weight box in thousands of pounds; recommended VFR FATO-center to runway-centerline distance is `500 ft` (`152 m`) for small/large airplanes and `700 ft` (`213 m`) for heavy airplanes (`> 300,000 lbs`).

### European VFR Vertiport Criteria (`EASA PTS-VPT-DSN`, March 2022)
- Controlling dimension `D` and certification link (`PTS VPT-DSN.A.020`, pp. 14 to 15): `D` is the diameter of the smallest circle enclosing the VTOL aircraft horizontal projection in takeoff/landing configuration with rotors turning (published rounded up to the next `0.1 m`; `D_taxiing`/`D_parking` apply if dimensions fold). Enhanced-category VTOL aircraft require continued safe flight and landing (`CSFL`) to destination or alternate vertiports.
- Core physical areas (`C.210`, `C.220`, `C.240`, `C.260`, pp. 26 to 32): `FATO` length matches AFM `RTODV` and width `>= max(AFM procedure width, 1.5 D)` (`<= 2%` slope, essential objects `<= 5 cm`); `TLOF` `>= max(0.83 D, AFM procedure)` (or containing a `>= 1 D` circle when in an elevated FATO, dynamic load-bearing); safety area (`SA`) extends outward `>= max(3 m, 0.25 D)` (`<= 4%` slope, `<= 25 cm` edge height with `5%` upward limit, no mobile objects during ops) plus a `45 deg` protected side slope extending `10 m` (`C.240`, p. 30).
- Downwash protection thresholds (`C.230` Table C-1, pp. 28 to 29): evaluate AFM radial outwash measured on a `2 D` circle in `1 m` no-wind hover against area speed caps: `50 km/h` (public roads `>= 80 km/h`), `60 km/h` (crew/passenger boarding zones, public congregation areas, roads `< 80 km/h`), `80 km/h` (non-congregating public areas, apron workers/equipment), and `100 km/h` (buildings).
- Obstacle-Free Volume (`OFV`, `D.445` to `D.475`, Tables D-1 to D-5, pp. 51 to 68): funnel-shaped obstacle-free air volume over `FATO`/`SA` rising vertically to low hover `h1` and widening to high hover `h2` (`TO_width + 1 D`), connecting to `4.5%` (Cat A, `3,386 m`), `8%`/`16%` (Cat B, `1,075 m`), or `12.5%` (Cat C, `1,220 m`) approach/departure surfaces up to `152 m` (`500 ft`) above FATO (or cylindrical omnidirectional volume adding `max(0.5 D, 6 m)` at FATO level and `1 D` at `h2`). Standard visual identification (`E.520`, pp. 83 to 84) displays a white `'V'` inside a blue circle aligned with preferred approach.
- Vietnam vertiport and wind/rain stability standards (`Circular 39/2025/TT-BQP` Annex I Sec. 2.6 and 4.3; `Circular 146/2025/TT-BQP` Annex II Part II item 4): `TT 39/2025/TT-BQP` adopts `ISO 5491:2023` (*Vertiports - Infrastructure and equipment for vertical take-off and landing (VTOL) of electrically powered cargo unmanned aircraft systems (UAS)*) starting `2027-07-01` and `ISO 5110:2023` (multi-copter stability under wind and rain) starting `2026-07-01`, while `TT 146/2025/TT-BQP` Annex II catalogs eVTOL (`Tắc xi bay`) vertiports (`bến đỗ VTOL`), ATM/UTM comms, and fleet management equipment for import control.

## 2. Aviation Weather Standards (`EU 2021/664` and `FAA-H-8083-28B`)

### Mandatory U-Space weather payload (`EU 2021/664` Article 12, pp. 10 to 11)
A U-Space weather information service must collect data from trusted sources and supply:
- Height of the lowest broken or overcast cloud layer in hundreds of feet AGL.
- Visibility in meters and kilometers.
- Temperature and dew point.
- Indicators of convective activity and precipitation.
- Observation location and time, or forecast valid times and locations.
- Applicable QNH with the geographical area where it applies.

### Weather flight categories (`FAA-H-8083-28B` Chapter 3, p. 51)
| Category | Map color | Ceiling | Visibility |
| :--- | :--- | :--- | :--- |
| `LIFR` (Low IFR) | Purple | `< 500 ft` | and/or `< 1 SM` |
| `IFR` | Red | `500 ft` to `< 1,000 ft` | and/or `1 SM` to `< 3 SM` |
| `MVFR` | Blue | `1,000 ft` to `3,000 ft` | and/or `3 SM` to `5 SM` |
| `VFR` | Green | `> 3,000 ft` | and `> 5 SM` |

- `FAA-H-8083-28B` notes that Weather Flight Categories are situational awareness aids and are distinct from legal VFR weather minimums in `14 CFR 91.155`.
- Light variable surface winds (`<= 6 kt`) in METAR may be encoded as `VRB` followed by speed (for example, `VRB03KT`).

## 3. NOTAM Classification and UAS Temporary Flight Restrictions (`FAA Order JO 7930.2U`)

- NOTAM D (Chapter 4): aerodrome and en-route facility status changes, subject to accountability and cancellation/extension rules.
- FDC NOTAM (Chapter 7): regulatory notices including `7-1-3` IFR procedures, `7-1-4` high barometric pressure warnings, and `7-1-5` Temporary Flight Restrictions (TFR).
- UAS-specific TFRs: Change 1 (effective August 10, 2025, p. 9) added TFR procedures and examples for unmanned aircraft (`49 U.S.C. section 44812`) to Chapter 7 (`7-1-5`) and Appendix A.
- FDC expiration/cancellation (Change 1, `7-2-1`, p. 9): a separate cancellation NOTAM is no longer required when an original FDC NOTAM is canceled.
- International NOTAMs (Chapter 8 and Appendix B): follow ICAO Q-code structures and cross-border request procedures.

## 4. Current Codebase Gaps (`hub` and `weather-ais`)

1. `hub` ([`03-hub.md`](../../../docs/api/03-hub.md#L15-L31)) models `altitude_msl`, `airspace_radius`, `max_simultaneous_drones`, `airspace_floor`, and `airspace_ceiling`, but does not store controlling aircraft dimension `D`, `TLOF`/`FATO`/safety-area dimensions, approach/departure path bearings, or turbulence/EMI hazard metadata.
2. `weather-ais` ([`15-weather-ais.md`](../../../docs/api/15-weather-ais.md#L40-L89)) returns METAR `tempC`, `dewpointC`, `windDirDeg`, `windSpeedKt`, `windGustKt`, `visibilityMeters`, and `flightCategory`, plus `HubWeatherCurrentVm`, without exposing `QNH` and lowest broken/overcast cloud layer height AGL required by `EU 2021/664` Article 12.
3. `weather-ais` ingests NOTAMs into [`NotamFeedVm.java`](../../../weather-ais/src/main/java/com/utm/weatherais/viewmodel/notam/NotamFeedVm.java) but does not classify UAS TFRs separately from general aerodrome/instrument NOTAMs or filter by ICAO Q-code impact altitude.

## 5. Missing Reference Gaps

- `ICAO Annex 3` (Meteorological Service), `ICAO Annex 15 / AIXM` (Aeronautical Information Services), and `ISO 5491:2023` (Cargo UAS vertiports adopted by `Circular 39/2025/TT-BQP`): paywalled standards outside FAA/EASA public orders (`FAA AC 150/5390-2D`, `FAA EB 105A`, `EASA PTS-VPT-DSN`, `FAA-H-8083-28B`, `FAA-Order-JO-7930.2U`, and the Vietnam circular texts are all on disk).
