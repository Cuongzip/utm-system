# Airspace Service Aviation Specification

> [Back to standards index](../README.md)

Target microservices: `airspace`, plus pre-flight and runtime enforcement in `flight`, `conflict`, and `emergency`.

## Reference Sources

- [`eurocae_ed269.py`](../references/02-eurocae-ed269-geozones/eurocae_ed269.py) and [`test_eurocae_ed269.json`](../references/02-eurocae-ed269-geozones/test_eurocae_ed269.json)
- [`EU-2019-947-UAS-Operations.pdf`](../references/01-easa-uas-uspace/EU-2019-947-UAS-Operations.pdf) (Article 15) and [`EASA-Easy-Access-Rules-UAS-2026.pdf`](../references/01-easa-uas-uspace/EASA-Easy-Access-Rules-UAS-2026.pdf) (`AMC`/`GM` to Article 15)
- [`EU-2019-945-UAS-Technical-GeoAwareness.pdf`](../references/01-easa-uas-uspace/EU-2019-945-UAS-Technical-GeoAwareness.pdf) (geo-awareness and geofencing requirements)
- [`EU-2021-664-U-Space-Framework.pdf`](../references/01-easa-uas-uspace/EU-2021-664-U-Space-Framework.pdf) and [`EASA-Easy-Access-Rules-U-Space-2024.pdf`](../references/01-easa-uas-uspace/EASA-Easy-Access-Rules-U-Space-2024.pdf) (Articles 4, 9, 10 AMC/GM)
- [`EU-923-2012-SERA-Rules-of-the-Air.pdf`](../references/05-icao-faa-separation-row/EU-923-2012-SERA-Rules-of-the-Air.pdf) and [`EASA-Easy-Access-Rules-SERA-2025.pdf`](../references/05-icao-faa-separation-row/EASA-Easy-Access-Rules-SERA-2025.pdf) (`SERA.3145`)
- [`ICAO-UTM-Framework-Edition-4.pdf`](../references/05-icao-faa-separation-row/ICAO-UTM-Framework-Edition-4.pdf) (Appendix C)
- [`astm_f3548_v21_api.py`](../references/03-astm-f3548-interuss/astm_f3548_v21_api.py) and [`astm_f3548_v21_constants.py`](../references/03-astm-f3548-interuss/astm_f3548_v21_constants.py)
- [`Luat-49-2024-QH15-Chuong-IV-Quan-Ly-UAV.txt`](../references/07-vietnam-uav-regulations/Luat-49-2024-QH15-Chuong-IV-Quan-Ly-UAV.txt) and [`Luat-49-2024-QH15-Phong-Khong-Nhan-Dan.pdf`](../references/07-vietnam-uav-regulations/Luat-49-2024-QH15-Phong-Khong-Nhan-Dan.pdf) (Articles 30, 34)
- [`ND-288-2025-ND-CP-Quan-Ly-UAV.pdf`](../references/07-vietnam-uav-regulations/ND-288-2025-ND-CP-Quan-Ly-UAV.pdf) (Articles 3, 19, 21, 23, 25, 26, Forms 06 and 11)
- [`QD-18-2020-QD-TTg-Khu-Vuc-Cam-Bay-Han-Che-Bay.pdf`](../references/07-vietnam-uav-regulations/QD-18-2020-QD-TTg-Khu-Vuc-Cam-Bay-Han-Che-Bay.pdf) (Articles 2 to 5)
- [`TT-146-2025-TT-BQP-Dao-Tao-Phan-Cap-UAV.pdf`](../references/07-vietnam-uav-regulations/TT-146-2025-TT-BQP-Dao-Tao-Phan-Cap-UAV.pdf) (Articles 9, 11)
- [`TT-39-2025-TT-BQP-Tieu-Chuan-Ky-Thuat-UAV.pdf`](../references/07-vietnam-uav-regulations/TT-39-2025-TT-BQP-Tieu-Chuan-Ky-Thuat-UAV.pdf) (Annex I Sec. 1.5)

## 1. Two-Axis UAS Geographical Zone Model (EUROCAE ED-269)

In `eurocae_ed269.py`, a geographical zone separates its operational access rule (`Restriction`) from its underlying justification (`Reason`) rather than collapsing both into one enum.

### Access restriction (`Restriction`)

| Enum value | Normative meaning | System handling rule |
| :--- | :--- | :--- |
| `PROHIBITED` | Entry forbidden under standard operations | Reject flight authorizations that intersect this volume unless a statutory authority exemption applies |
| `REQ_AUTHORISATION` | Entry requires prior operational or ATC authorization | Block automatic approval and require explicit authority clearance (`UASZoneAuthority`) |
| `CONDITIONAL` | Entry permitted when declared `ConditionExpressionType` criteria match | Evaluate aircraft/operator characteristics; treat the zone as forbidden by default in automatic geofencing if a required characteristic is undefined (`astm_f3548_v21_api.py`) |
| `NO_RESTRICTION` | Advisory zone with no flight prohibition | Allow flight planning and surface geo-awareness information to the pilot |

### Zone justification (`Reason`) and spatial volume

- `Reason` values defined in `eurocae_ed269.py`: `AIR_TRAFFIC`, `SENSITIVE`, `PRIVACY`, `POPULATION`, `NATURE`, `NOISE`, `FOREIGN_TERRITORY`, `EMERGENCY`, `OTHER`.
- `UASZoneAirspaceVolume` requires explicit units (`UomDimensions`: `M` or `FT`), lower and upper bounds (`lowerLimit`, `upperLimit`), explicit vertical references (`VerticalReferenceType`: `AGL` or `AMSL`) for both bounds, and `HorizontalProjectionType` as either `Circle` (`center`, `radius > 0`) or `Polygon` (`coordinates`, minimum 4 items).
- `UASZoneAuthority` stores `name`, `service`, `email`, `contactName`, `siteURL`, `phone`, `purpose` (`AUTHORIZATION`, `NOTIFICATION`, `INFORMATION`), and `intervalBefore`.
- Conditional access rules use `ConditionExpressionType` (`astm_f3548_v21_api.py`), evaluating `PERMITTED` XOR `PROHIBITED` against `CHARTYPE`/`CHARVAL` pairs (max length 10,000 characters; separate from human-readable `message` text).

## 2. Regulatory Rules and Dynamic Constraints

### EASA geographical zones and U-Space geo-awareness
- Under `EU 2019/947` Article 15(1), competent authorities designate UAS geographical zones for safety, security, privacy, or environmental reasons to prohibit operations, impose specific conditions, require prior operational authorization, enforce environmental limits, restrict access to selected UAS classes, or mandate remote identification and geo-awareness equipment. Article 15(3) requires publishing zone definitions and validity periods in a common unique digital format.
- Under `EU 2021/664` Article 4, dynamic airspace reconfiguration inside controlled airspace keeps ATC-controlled manned aircraft segregated from UAS.
- Under `EU 2021/664` Article 9, the geo-awareness service delivers operational conditions, UAS geographical zones, and temporary airspace restrictions in a timely manner, stamped with update time and a version number, a valid time, or both.
- Under `EU 2021/664` Article 10(7) and 10(10), USSPs must check flight authorization requests against U-space restrictions and temporary limitations, and continuously re-check active/existing authorizations against new dynamic restrictions or emergency manned aircraft traffic, updating or withdrawing authorizations when circumstances require.
- Under `EU 2019/945` (Chapter II Section 1, items 13 and 14), geo-awareness warns the remote pilot of potential breaches and navigation-degradation states; where access-limiting geofencing is implemented, it must interact smoothly with the flight control system without degrading flight safety and notify the pilot clearly when entry is blocked.
- Under `SERA.3145` (`EASA-Easy-Access-Rules-SERA-2025.pdf` p. 47), aircraft may not enter a published prohibited or restricted area except in accordance with the published conditions or explicit state permission.
- Under `EASA-Easy-Access-Rules-UAS-2026.pdf` `AMC1` and `AMC4 Article 15(3)` (pp. 406 to 407), the common unique digital format and public web/mobile map rendering must follow Chapter 8 and Appendix 2 of `EUROCAE ED-269` (June 2020 edition). `AMC2 Article 15(1)` requires minimum data integrity under `EU 2017/373` `Part-ATM/ANS.OR.A.085(b)(2)` and `Part-AIS.TR.200(c)`, `AMC2 Article 15(3)` requires AIP publication (`ENR 5.1` for zones relevant to manned aviation and `ENR 5.3.1` pointers for UAS digital data), and `GM1 Article 15(3)` (pp. 407 to 409) defines standard map colours (Red prohibitive/waiver, Yellow conditional/limited, Green open-exempt, Blue U-space).
- Under `EASA-Easy-Access-Rules-U-Space-2024.pdf` `AMC1`/`GM1`/`GM2 Article 9(2)` (pp. 81 to 82), USSPs stamp geo-awareness data with `ED-269` time formats and version numbers, syncing static AIRAC zones daily, planned dynamic restrictions every `30 minutes`, and unplanned ATC dynamic airspace reconfigurations within `5 seconds`.

### Static vs. dynamic geofencing and ASTM F3548-21 constraint limits
- `ICAO UTM Framework Edition 4` Appendix C divides geofencing into static zones (AIP and permanent restricted airspace) and dynamic zones (temporary restrictions with little or no notice, such as emergency scenes or public events).
- `astm_f3548_v21_constants.py` defines operational limits for UTM airspace constraints:
  - `CstrMaxAreaKm2 = 10000`
  - `CstrMaxDurationHours = 24`
  - `CstrMaxPlanningHorizonDays = 56`
  - `CstrMaxVertices = 1000`
  - `CstrMinEffectiveTimeBufferMinutes = 10`
  - `CstrPublishedNotificationLatencySeconds = 5`
  - `IntersectingConstraintUserNotificationMaxSeconds = 5`

### Vietnam Law 49/2024/QH15 and Decree 288/2025/ND-CP zone rules
- Under Law `49/2024/QH15` Article 30(2)(b) and 30(2)(c), flights inside prohibited zones, restricted zones, or areas affecting military or civil aerodromes require concurrence from the Ministry of National Defence (MND) or the Ministry of Transport, respectively (with the civil-aviation written coordination authority exercised by the Ministry of Construction under Decree `288/2025/NĐ-CP` Article 21(3)(a)).
- Under Law `49/2024/QH15` Article 30(3)(a), the permit exemption for recreational VLOS aircraft under `0.25 kg` applies only outside prohibited and restricted zones.
- Under Law `49/2024/QH15` Article 34(1)(a) and 34(1)(b), unpermitted entry into prohibited or restricted zones or intrusion into airport areas authorizes flight suspension, interdiction, and detention.
- Under Decree `288/2025/NĐ-CP` Article 3(3), a traditional flight zone (`khu vực bay truyền thống`) is a bounded fixed airspace volume with long-term, stable flight authorization.
- Under Decree `288/2025/NĐ-CP` Article 19(7), flight permits inside prohibited zones are limited strictly to official-duty (`công vụ`) operations meeting national defense, security, aviation safety, and public-order requirements.
- Under Decree `288/2025/NĐ-CP` Article 21(3)(a), MND and Ministry of Public Security (MPS) permitting authorities must obtain written coordination from the Ministry of Construction (`Bộ Xây dựng`) before granting permits inside airport prohibited/restricted zones or areas affecting civil aviation; the Ministry of Construction replies within `3 days`. For non-civil prohibited or restricted zones, Article 21(3)(b) requires coordination with local military and police units.
- Under Decree `288/2025/NĐ-CP` Article 23(4) and Forms 06 and 11, approved flight zones specify geographic site names, polygon vertices or circle center and radius in `WGS-84`, and flight altitude above terrain (`AGL`).
- Under Decree `288/2025/NĐ-CP` Article 25(3), flights reaching `50 m` altitude or higher require the Provincial Military Command to coordinate with the operator and send a flight forecast (`kế hoạch dự báo bay`) at least `24 hours` before flight to the Air Defence and Air Force Regional Flight Management Center, which can trigger plan adjustments or permit cancellation on safety conflict.
- Under Decree `288/2025/NĐ-CP` Article 25(4)(a) and Article 26, MND leads airspace management across Vietnam airspace and FIR (coordinating with MPS and Ministry of Construction), and flights above `200 m` require joint supervision between local military units and designated airspace/ATS units.
- Under Circular `146/2025/TT-BQP` Articles 9 and 11, airport NFZ/RFZ permits remain non-delegated at `Cục Tác chiến` (excluded from military region, Hanoi, and provincial permitting tiers), while operational supervision is led by the `PK-KQ Regional Flight Management Center` for airport NFZ/RFZ and `>= 200 m AGL`, by the direct NFZ/RFZ managing/protecting unit for other NFZ/RFZ (`Art. 11(7)`), and by `Quân chủng PK-KQ` coordinating with the Navy for islands, archipelagos, and offshore platforms (`Art. 11(5)`).
- Under Circular `39/2025/TT-BQP` Annex I Section 1.5, onboard Geo-Fencing (`GB 42590-2023` clause `4.1`) is mandatory whenever an aircraft seeks an airworthiness exemption.

### Vietnam Decision `18/2020/QĐ-TTg` prohibited and restricted zone geometry
Under [`QD-18-2020-QD-TTg-Khu-Vuc-Cam-Bay-Han-Che-Bay.pdf`](../references/07-vietnam-uav-regulations/QD-18-2020-QD-TTg-Khu-Vuc-Cam-Bay-Han-Che-Bay.pdf) (official-duty aircraft exempt under Art. 2(2)):

| Airspace category | Legal basis | Spatial extent and buffer | Altitude rule |
| :--- | :--- | :--- | :--- |
| Special defense works & military zones | `Art. 3(1)` (Prohibited) | Protected zone plus `>= 500 m` horizontal clearance outside boundary | All altitudes |
| Party, State, central, provincial & diplomatic offices | `Art. 3(2)` (Prohibited) | Compound boundary plus `>= 200 m` horizontal clearance | All altitudes |
| Military bases, combat/logistics sites, prisons, national security works | `Art. 3(3)` (Prohibited) | Facility boundary plus `>= 500 m` horizontal clearance | All altitudes |
| Civil/military airports (1 runway) | `Art. 3(4)(a)` (Prohibited) | Rectangle extending `15,000 m` beyond both runway thresholds and `5,000 m` each side of runway centerline | All altitudes |
| Civil/military airports (`>= 2` runways) | `Art. 3(4)(b)` (Prohibited) | Rectangle extending `15,000 m` beyond outermost thresholds and `5,000 m` outward from the 2 outermost centerlines | All altitudes |
| Low-traffic civil airports (`< 6` flights/day) | `Art. 3(4)(c)` (Flexible Prohibited) | Outside airport boundary; banned `±1 hour` around manned flights unless military + airport ATM concur | Airport zone |
| Airways, routes, corridors & MND emergency bans | `Art. 3(5)-(6)` (Prohibited/Dynamic) | Published limits in `AIP Vietnam`, or immediate MND temporary ban/restriction | As published |
| High-altitude airspace (outside prohibited zones) | `Art. 4(1)` (Restricted) | National airspace outside Art. 3 prohibited zones | `> 120 m AGL` |
| Crowded population gathering areas | `Art. 4(2)` (Restricted) | Over populated public gatherings | Permit conditions |
| Vietnam-China land border | `Art. 4(3)(a)` (Restricted) | `25,000 m` inland from the land border line | All altitudes |
| Vietnam-Laos & Vietnam-Cambodia land borders | `Art. 4(3)(b)` (Restricted) | `10,000 m` inland from the land border line | All altitudes |
| Airport adjacent buffer belt | `Art. 4(4)` (Restricted) | Extends outward `+3,000 m` width and `+5,000 m` length from Art. 3(4) airport prohibited boundary | `< 120 m AGL` |

## 3. Current Codebase Gaps (`airspace` and `flight`)

1. [`AirspaceZoneType.java`](../../../airspace/src/main/java/com/utm/airspace/model/enumeration/AirspaceZoneType.java) merges restriction level (`PROHIBITED`, `RESTRICTED`), temporary state (`TEMPORARY_RESTRICTION`, `EMERGENCY_EXCLUSION`), advisory status (`WARNING`), and hub geometry (`HUB_CORRIDOR`, `HUB_ZONE`) into 9 overlapping enum values, alongside `NO_FLY_ZONE`.
2. [`AirspaceZone.java`](../../../airspace/src/main/java/com/utm/airspace/model/AirspaceZone.java) stores `altitudeFloor` and `altitudeCeiling` without a `VerticalReferenceType` (`AGL` vs `AMSL`) column, and keeps zone constraints in an untyped `rules` JSONB map instead of a typed `ConditionExpressionType` / `UASZoneAuthority` structure.
3. [`FlightServiceImpl.java`](../../../flight/src/main/java/com/utm/flight/service/FlightServiceImpl.java#L485-L488) skips `validateAirspaceCompliance` whenever `hasOverride` (energy feasibility override) is true. Under `EU 2021/664` Article 10(7) and `SERA.3145`, an energy override must not bypass prohibited airspace checks.

## 4. Missing Reference Gaps

- EUROCAE `ED-269` / `ED-318` full specification text: paywalled standard needed if exact onboard geofencing alert-curve timings and buffer formulas are required beyond `EASA-Easy-Access-Rules-UAS-2026.pdf` and the open InterUSS schema.
- Live provincial NFZ/RFZ coordinates: local statutory buffer distances are in [`QD-18-2020-QD-TTg-Khu-Vuc-Cam-Bay-Han-Che-Bay.pdf`](../references/07-vietnam-uav-regulations/QD-18-2020-QD-TTg-Khu-Vuc-Cam-Bay-Han-Che-Bay.pdf), while dynamic national map polygons are published interactively on <http://cambay.mod.gov.vn> rather than as a static PDF.
