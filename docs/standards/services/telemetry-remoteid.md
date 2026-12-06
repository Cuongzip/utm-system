# Telemetry, Connectivity, and Remote ID Aviation Specification

> [Back to standards index](../README.md)

Target microservices: `telemetry`, `connectivity`, `drone`, plus conformance monitoring in `flight`.

## Reference Sources

- [`remoteid_canonical.yaml`](../references/06-astm-f3411-remote-id/remoteid_canonical.yaml), [`astm_f3411_v22a_api.py`](../references/06-astm-f3411-remote-id/astm_f3411_v22a_api.py), and [`astm_f3411_v22a_constants.py`](../references/06-astm-f3411-remote-id/astm_f3411_v22a_constants.py)
- [`ANSI-CTA-2063-A-R2025-Serial-Numbers.pdf`](../references/06-astm-f3411-remote-id/ANSI-CTA-2063-A-R2025-Serial-Numbers.pdf) (Section 4)
- [`EU-2019-945-UAS-Technical-GeoAwareness.pdf`](../references/01-easa-uas-uspace/EU-2019-945-UAS-Technical-GeoAwareness.pdf) and [`EASA-Easy-Access-Rules-UAS-2026.pdf`](../references/01-easa-uas-uspace/EASA-Easy-Access-Rules-UAS-2026.pdf) (Chapter II Section 1, `AMC1 Article 14(8)`)
- [`EU-2021-664-U-Space-Framework.pdf`](../references/01-easa-uas-uspace/EU-2021-664-U-Space-Framework.pdf) and [`EASA-Easy-Access-Rules-U-Space-2024.pdf`](../references/01-easa-uas-uspace/EASA-Easy-Access-Rules-U-Space-2024.pdf) (Articles 6, 8, 13 AMC/GM)
- [`astm_f3548_v21_constants.py`](../references/03-astm-f3548-interuss/astm_f3548_v21_constants.py)
- [`JARUS-SORA-v2.5-Cyber-Extension-JAR_doc_31.pdf`](../references/04-jarus-sora/JARUS-SORA-v2.5-Cyber-Extension-JAR_doc_31.pdf) (C2 and UTM cyber-safety OSOs)
- [`Luat-49-2024-QH15-Chuong-IV-Quan-Ly-UAV.txt`](../references/07-vietnam-uav-regulations/Luat-49-2024-QH15-Chuong-IV-Quan-Ly-UAV.txt) and [`Luat-49-2024-QH15-Phong-Khong-Nhan-Dan.pdf`](../references/07-vietnam-uav-regulations/Luat-49-2024-QH15-Phong-Khong-Nhan-Dan.pdf) (Article 29)
- [`ND-288-2025-ND-CP-Quan-Ly-UAV.pdf`](../references/07-vietnam-uav-regulations/ND-288-2025-ND-CP-Quan-Ly-UAV.pdf) (Articles 18, 19, 20, 23, 34, Forms 06 and 11)
- [`TT-39-2025-TT-BQP-Tieu-Chuan-Ky-Thuat-UAV.pdf`](../references/07-vietnam-uav-regulations/TT-39-2025-TT-BQP-Tieu-Chuan-Ky-Thuat-UAV.pdf) (Annex I Sec. 2.9 to 2.10, 3.1 to 3.5; Annex II QCVNs)
- [`TT-78-2026-TT-BCA-Dang-Ky-Quan-Ly-UAV.pdf`](../references/07-vietnam-uav-regulations/TT-78-2026-TT-BCA-Dang-Ky-Quan-Ly-UAV.pdf) (Articles 4 to 6, 8, 11 to 14, 17 to 19, 21, Annex 01, Forms 01 to 06)

## 1. Remote ID Payload and Accuracy Enums (`ASTM F3411-22a`)

### Operational status and UAS identification (`astm_f3411_v22a_api.py`)
- `RIDOperationalStatus`: `Undeclared`, `Ground`, `Airborne`, `Emergency` (takes precedence over all other states), `RemoteIDSystemFailure`.
- `UASID` requires at least one of:
  - `serial_number`: CTA-2063-A physical serial number (`ANSI-CTA-2063-A-R2025-Serial-Numbers.pdf` Section 4, pp. 1 to 2).
  - `registration_id`: `<ICAO Nationality Mark>.<CAA Assigned ID>` (`A-Z`, `.`, `0-9`).
  - `utm_id`: UTM-issued session-traceable UUID.
  - `specific_session_id`: 20-byte hex identifier (for example IETF DRIP or IEEE 1609.2).

### Physical Serial Number Grammar (`ANSI/CTA-2063-A R-2025` Section 4, pp. 1 to 2)
`SN = [4-character MFR CODE][1-character LENGTH CODE][1 to 15-character MANUFACTURER'S SERIAL NUMBER]` (alphabet `0` to `9` and uppercase `A` to `Z` excluding `O` and `I`):
- `MFR CODE` (Sec. 4.1): 4-character manufacturer code assigned by ICAO (`Doc 8643`).
- `LENGTH CODE` (Sec. 4.2): single character encoding the MSN character count (`1`..`9` for lengths `1..9`, `A`=`10` .. `F`=`15`).
- `MANUFACTURER'S SERIAL NUMBER` (Sec. 4.3): up to 15 alphanumeric characters matching the `LENGTH CODE` count (example `MFR1C123456789ABC`: MFR=`MFR1`, length=`C` (`12`), MSN=`123456789ABC`). Validation regex `^[0-9A-HJ-NP-Z]{4}[1-9A-F][0-9A-HJ-NP-Z]{1,15}$` plus exact length check against decoded `LENGTH CODE`.
- `OperatorLocation`: includes `position`, `altitude` (WGS-84 height above ellipsoid at 1 m minimum resolution), and `altitude_type` (`Takeoff`, `Dynamic`, `Fixed`).
- Vertical references separate geodetic `Altitude` (`W84`, meters; invalid/unknown sentinel `-1000 m`) from relative `RIDHeight` (`RIDHeightReference`: `TakeoffLocation` or `GroundLevel`, 1 m resolution, invalid/unknown sentinel `-1000 m`).

### Position and speed accuracy enumerations (`astm_f3411_v22a_api.py`, lines 91 to 198)
- `HorizontalAccuracy`: `HAUnknown`, `HA10NMPlus`, `HA10NM`, `HA4NM`, `HA2NM`, `HA1NM`, `HA05NM`, `HA03NM`, `HA01NM`, `HA005NM`, `HA30m`, `HA10m`, `HA3m`, `HA1m`.
- `VerticalAccuracy`: `VAUnknown`, `VA150mPlus`, `VA150m`, `VA45m`, `VA25m`, `VA10m`, `VA3m`, `VA1m`.
- `SpeedAccuracy`: `SAUnknown`, `SA10mpsPlus`, `SA10mps`, `SA3mps`, `SA1mps`, `SA03mps`.

### Telemetry resolution, sentinels, and SLA constants (`astm_f3411_v22a_constants.py`)
| Parameter | Value | Meaning |
| :--- | :--- | :--- |
| `NetMinUasLocRefreshFrequencyHz` | `1` Hz | Minimum network location update rate |
| `NetMinUasLocRefreshPercentage` | `20` % | Minimum refresh completion target |
| `MinPositionResolution` | `0.0000001` deg | Latitude and longitude resolution |
| `MinSpeedResolution` / `MaxSpeed` / `SpecialSpeed` | `0.25` m/s / `254.25` m/s / `255` | Ground speed resolution, cap, and unknown sentinel |
| `MaxAbsVerticalSpeed` / `SpecialVerticalSpeed` | `62` m/s / `63` | Vertical speed cap and unknown sentinel |
| `MinHeightResolution` / `SpecialHeight` | `1` m / `-1000` m | Relative height resolution and unknown sentinel |
| `MinTrackDirection` / `MaxTrackDirection` / `SpecialTrackDirection` | `0` to `< 360` deg / `361` | Track resolution `1` deg (`SpecialTrackDirection` unknown sentinel; `astm_f3548_v21_api.py` notes `360` for unknown) |
| `MinTimestampResolution` / `MinTimestampAccuracyResolution` | `0.1` s / `0.1` s | Timestamp and timestamp-accuracy step |
| `NetMaxNearRealTimeDataPeriodSeconds` | `60` s | Window for near-real-time feed |
| `NetDpMaxDataRetentionPeriodSeconds` | `86400` s | Display provider telemetry retention |
| `NetSpDataResponseTime95thPercentileSeconds` / `99th` | `1` s / `3` s | Service provider API response SLAs |

## 2. EASA Direct and Network Identification Rules

- Direct Remote ID (`EU 2019/945` Chapter II Section 1, item 12, p. 25; `EASA-Easy-Access-Rules-UAS-2026.pdf` `AMC1 Article 14(8)`, p. 403): UA broadcasts in real time using an open documented protocol: operator registration number plus three (`3`) randomly generated alphanumerics (`Art. 14(8)`), `ANSI/CTA-2063-A` physical serial number, UA geographical position and height above surface/takeoff point, clockwise true-north route course and ground speed, and remote pilot (or takeoff) position. Only the operator registration string may be user-uploaded; telemetry and serial fields cannot be modified by the user.
- Network Identification (`EU 2021/664` Article 8, pp. 8 to 9; `EASA-Easy-Access-Rules-U-Space-2024.pdf` `GM1 Article 8(3)`, p. 80): adds altitude above mean sea level (AMSL), UAS emergency status, and message generation timestamp; exposed in aggregated form to authorized users, with `GM1 Art. 8(3)` permitting `ASTM F3411-22a` monthly update targets (`<= 3 s` for `95%` of time, `<= 1 s` for `99%` of time).

## 3. Conformance Monitoring and Time-Sync SLAs

Under `EU 2021/664` Article 13 (p. 11), `EASA-Easy-Access-Rules-U-Space-2024.pdf` `AMC1` to `AMC4 Article 13(1)` and `GM3 Article 13(1)` (pp. 100 to 101), and `astm_f3548_v21_constants.py`:
- `OiMinConformancePercent = 95` (`AMC2 Article 13(1)` confirms non-conformance when outside authorized 4D volume + deviation threshold for `> 5%` of validated time)
- `OiMaxDurationPerExcursionSeconds = 10`
- `OiMaxExcursionsPerFlightHour = 18`
- `MaxRecoverableTimeInNonconformingStateSeconds = 60`
- `TimeSyncMaxDifferentialSeconds = 5` and `TimeSyncMinPercentage = 99`
- `PosInfoRequestMaxResponseTimeSeconds = 5`
- `AMC3 Article 13(1)`: flights without accepted/activated authorization or airborne past authorization end time are flagged non-conformant.
- `AMC4` & `GM3 Article 13(1)`: alert UAS operators within `5 seconds` (`99%` of the time), reporting timestamp, position, excursion count, and deviation info.
- Cyber resilience (`JARUS-SORA-v2.5-Cyber-Extension-JAR_doc_31.pdf`): extends SORA Annex B and E OSOs to protect command-and-control (`C2`) and UTM telemetry/identification links against cyber threats.

## 4. Vietnam Registration, Identifier Syntax, and Technical Standards

- `Law 49/2024/QH15` Article 29 and `Decree 288/2025/NĐ-CP` Articles 18, 19(1), and 34(2): every UA must meet MND technical standards/regulations and hold lawful ownership proof (import permit plus customs declaration, licensed dealer invoice, transfer record, or technical conformity assessment for homebuilt/R&D aircraft) to receive registration or temporary registration before flight; mandatory registration for operation takes effect on `2026-07-01` (excluding MND and MPS service aircraft).
- `Decree 288/2025/NĐ-CP` Article 20: police registration agencies (`Bộ Công an`) update and share UA registration data over an inter-ministerial database (`cơ sở dữ liệu kết nối bộ, ngành`) so MND permitting authorities can query records during authorization checks, and provide written records on request.
- `Decree 288/2025/NĐ-CP` Article 23(3) and Forms 06 and 11: permit dossiers and issued permits record aircraft type/model, manufacturer serial number (`Số xuất xưởng` / `Serial Number`), registration or temporary registration number (`Số đăng ký`), MTOW, dimensions, propulsion type, control method, and radio operating frequency.
- Registration ID syntax (`Circular 78/2026/TT-BCA` Articles 5 and 26(1), Annex 01, effective `2026-07-20`, covering non-MND aircraft): sets the unique aircraft registration/identifier string `Số đăng ký phương tiện bay` (`Mã số định danh`) as `AB - X - N1N2N3N4 - CD`. `AB` is a 2-digit provincial/agency code from Annex 01 (`35` valid codes across `34` provinces/cities plus `80` for `Cục A05`, e.g., `29` Hanoi, `59` HCMC, `43` Da Nang, `15` Hai Phong, `65` Can Tho); `X` is `C` (motorized) or `K` (non-motorized); `N1N2N3N4` is `0001` to `9999`; and `CD` is `TN` (Vietnamese owner) or `NN` (foreign owner). Exact validation pattern (without spaces around hyphens): `^(11|12|14|15|19|20|22|24|25|26|27|29|35|36|37|38|43|47|49|59|60|64|65|66|67|69|70|74|75|76|79|80|81|89|99)-[CK]-(?!0000)\d{4}-(TN|NN)$`.
- Registration tiers, lifecycle, and mandatory tracking tag (`Circular 78/2026/TT-BCA` Articles 4, 6, 8, 11 to 14, 17 to 19, 21, Forms 01 to 05): `Cục A05` registers police-assigned aircraft, foreign diplomatic/representative missions, and temporary registrations (`<= 60 days`, one extension `<= 30 days`, `Art. 14`, Form 03); Provincial Police register local agencies, organizations, individuals, and resident foreigners, and may delegate initial domestic `< 2 kg` registration to Commune Police (`Art. 8(3)`). Reissued certificates preserve `Số đăng ký` (`Art. 12(1)`), ownership transfer requires prior revocation (`Art. 13`, `Art. 17`), and permanent yellow cards (`85.6 x 53.98 mm` with reverse QR code, Form 02) carry no expiry date. Upon registration, authorities attach a `Thiết bị quản lý hoạt động bay` (electronic tag or device storing registration ID and flight-operation data, `Art. 6`, `Art. 11(3)`, supplied by `Cục A05` before `2027-07-01` per `Art. 19(1)(d)`). Forms 01 to 05 capture `Số đăng ký`, `Số xuất xưởng`, takeoff weight (`kg`), brand/model/year/color, purpose, attached equipment, and origin/customs records, while omitting RF frequency and wireless broadcast fields. Police permitting authorities exchange permitted flight-operation data with MND (`Art. 21`).
- Vietnam Remote ID, data-link, security-module, and RF/EMC roadmap (`Circular 39/2025/TT-BQP` Article 2(2), Annex I Sec. 2.9 to 2.10 and 3.1 to 3.5, Annex II, effective `2025-07-21`, excluding MND/MPS service aircraft): mandates `ISO/IEC 22460-1:2025` (UAS license physical/data set), `ISO/IEC 22460-2:2024` (drone security module), and `ISO/IEC 4005-2:2023`, `-3:2023`, `-4:2023` (UAAN shared, control, and video physical/data-link protocols) starting `2026-07-01`; mandates `ISO 23629-8:2023` (UTM Remote ID) and `ISO 23629-12:2022` (UTM service provider conformance/security/privacy) starting `2028-07-01`. Annex II lists `69` national technical regulations (`QCVN/BTTTT`) covering `2.4 GHz` (`QCVN 54:2020`), `5 GHz` (`QCVN 65:2021`), `5.8 GHz` (`QCVN 75`/`76`/`99`), `920-923 MHz LPWAN` (`QCVN 122:2020`), `4G/5G` (`QCVN 110`/`111`/`117`/`127`/`128`/`129`/`133`), aeronautical `117.975-137 MHz` (`QCVN 105:2016`), SAR AIS (`QCVN 107:2016`), and lithium batteries (`QCVN 101:2020`).

## 5. Current Codebase Gaps (`telemetry`, `connectivity`, `drone`, `flight`)

1. [`10-telemetry.md`](../../../docs/api/10-telemetry.md#L15-L43) defines `telemetry_record` with `altitude` (MSL), `altitude_agl`, `gps_hdop`, `gps_satellites`, `flight_mode`, and `system_status`, but has no `HorizontalAccuracy`, `VerticalAccuracy`, `SpeedAccuracy`, `RIDOperationalStatus`, `OperatorLocation`, or ASTM unknown-sentinel handling (`-1000`, `255`, `63`, `361`).
2. [`08-flight.md`](../../../docs/api/08-flight.md#L64-L78) and [`08-flight.md`](../../../docs/api/08-flight.md#L123-L127) (`FlightConformance`) trigger `NON_CONFORMING` at 30 s signal loss and `CONTINGENT` at 90 s with fixed `15.0 m` horizontal / `10.0 m` vertical buffers, without tracking `OiMaxDurationPerExcursionSeconds = 10`, `OiMaxExcursionsPerFlightHour = 18`, `MaxRecoverableTimeInNonconformingStateSeconds = 60`, or per-flight authorization deviation thresholds (`EU 2021/664` Art. 10(2)(d)).

## 6. Missing Reference Gaps

- Paywalled international specifications: `ASTM F3411-22a` (Bluetooth/Wi-Fi broadcast transport frames and bitmasks) plus `Circular 39/2025/TT-BQP` adopted ISO standards (`ISO 23629-8:2023`, `ISO 23629-12:2022`, `ISO/IEC 22460-1:2025`, `ISO/IEC 22460-2:2024`, `ISO/IEC 4005-2/-3/-4:2023`) are paywalled; `ANSI/CTA-2063-A R-2025`, open `ASTM F3411-22a` YAML/Python contracts, and the full `Circular 39/2025` / `Circular 78/2026` texts are on disk.
- Electronic management device wireless protocol: `Circular 78/2026/TT-BCA` Articles `6` and `19(1)(d)` mandate the MPS `Thiết bị quản lý hoạt động bay` (`Cục A05` supply before `2027-07-01`), without specifying its RF interface, telemetry packet format, or integration API in the circular text.
