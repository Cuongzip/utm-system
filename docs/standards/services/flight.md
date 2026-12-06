# Flight and Mission Authorization Aviation Specification

> [Back to standards index](../README.md)

Target microservices: `flight`, `mission`.

## Reference Sources

- [`EU-2021-664-U-Space-Framework.pdf`](../references/01-easa-uas-uspace/EU-2021-664-U-Space-Framework.pdf) and [`EASA-Easy-Access-Rules-U-Space-2024.pdf`](../references/01-easa-uas-uspace/EASA-Easy-Access-Rules-U-Space-2024.pdf) (Articles 3(4), 6, 10 AMC/GM, Annex IV)
- [`EU-923-2012-SERA-Rules-of-the-Air.pdf`](../references/05-icao-faa-separation-row/EU-923-2012-SERA-Rules-of-the-Air.pdf) (Article 4 special operations reference)
- [`utm.yaml`](../references/03-astm-f3548-interuss/utm.yaml), [`astm_f3548_v21_api.py`](../references/03-astm-f3548-interuss/astm_f3548_v21_api.py), and [`astm_f3548_v21_constants.py`](../references/03-astm-f3548-interuss/astm_f3548_v21_constants.py)
- [`JARUS-SORA-v2.5-Main-Body-JAR_doc_25.pdf`](../references/04-jarus-sora/JARUS-SORA-v2.5-Main-Body-JAR_doc_25.pdf)
- [`JARUS-SORA-v2.5-Annex-A-JAR_doc_26.pdf`](../references/04-jarus-sora/JARUS-SORA-v2.5-Annex-A-JAR_doc_26.pdf)
- [`JARUS-SORA-v2.5-Annex-B-JAR_doc_27.pdf`](../references/04-jarus-sora/JARUS-SORA-v2.5-Annex-B-JAR_doc_27.pdf)
- [`JARUS-SORA-Annex-C-v1.0.pdf`](../references/04-jarus-sora/JARUS-SORA-Annex-C-v1.0.pdf)
- [`JARUS-SORA-Annex-D-v1.0.pdf`](../references/04-jarus-sora/JARUS-SORA-Annex-D-v1.0.pdf)
- [`JARUS-SORA-v2.5-Annex-E-JAR_doc_28.pdf`](../references/04-jarus-sora/JARUS-SORA-v2.5-Annex-E-JAR_doc_28.pdf)
- [`JARUS-SORA-v2.5-Annex-F-JAR_doc_29.pdf`](../references/04-jarus-sora/JARUS-SORA-v2.5-Annex-F-JAR_doc_29.pdf)
- [`JARUS-SORA-v2.5-Annex-H-UTM-JAR_doc_34.pdf`](../references/04-jarus-sora/JARUS-SORA-v2.5-Annex-H-UTM-JAR_doc_34.pdf)
- [`JARUS-SORA-v2.5-Annex-I-Glossary-JAR_doc_30.pdf`](../references/04-jarus-sora/JARUS-SORA-v2.5-Annex-I-Glossary-JAR_doc_30.pdf)
- [`Luat-49-2024-QH15-Chuong-IV-Quan-Ly-UAV.txt`](../references/07-vietnam-uav-regulations/Luat-49-2024-QH15-Chuong-IV-Quan-Ly-UAV.txt) and [`Luat-49-2024-QH15-Phong-Khong-Nhan-Dan.pdf`](../references/07-vietnam-uav-regulations/Luat-49-2024-QH15-Phong-Khong-Nhan-Dan.pdf) (Articles 29 to 32)
- [`ND-288-2025-ND-CP-Quan-Ly-UAV.pdf`](../references/07-vietnam-uav-regulations/ND-288-2025-ND-CP-Quan-Ly-UAV.pdf) (Articles 3, 4, 19, 21 to 28, 34)
- [`TT-146-2025-TT-BQP-Dao-Tao-Phan-Cap-UAV.pdf`](../references/07-vietnam-uav-regulations/TT-146-2025-TT-BQP-Dao-Tao-Phan-Cap-UAV.pdf) (Articles 3 to 5, 9, 11 to 13, 16, Annex I Form 02)
- [`TT-39-2025-TT-BQP-Tieu-Chuan-Ky-Thuat-UAV.pdf`](../references/07-vietnam-uav-regulations/TT-39-2025-TT-BQP-Tieu-Chuan-Ky-Thuat-UAV.pdf) (Articles 1 to 2, Annex I Sec. 1, 2.1 to 2.7, 3.5, 4.1, 5)
- [`TT-78-2026-TT-BCA-Dang-Ky-Quan-Ly-UAV.pdf`](../references/07-vietnam-uav-regulations/TT-78-2026-TT-BCA-Dang-Ky-Quan-Ly-UAV.pdf) (Articles 20 to 22)

## 1. U-Space Flight Authorization Lifecycle (`EU 2021/664`)

### Mandatory request payload (Annex IV)
Every UAS flight authorization request submitted under Article 6(4) must include:
1. Unique serial number of the unmanned aircraft (or unique serial number of the add-on for privately built UA).
2. Mode of operation.
3. Type of flight (including special operations).
4. Category of UAS operation (`open`, `specific`, `certified`) and UAS aircraft class or type certificate where applicable.
5. 4D trajectory.
6. Identification technology.
7. Expected connectivity methods.
8. Endurance.
9. Applicable emergency procedure in case of a loss of command and control (C2) link.
10. Registration number of the UAS operator and, where applicable, of the unmanned aircraft.

### Authorization processing and priority rules (Articles 6 and 10)
1. Validate completeness and correctness against Annex IV (Art. 10(2)(a)).
2. Check 4D space-time intersection against other notified flight authorizations, U-space airspace restrictions, temporary limitations, and weather information from Article 12 (Art. 10(2)(b), 10(3), 10(7)).
3. Apply priority ordering: grant priority to UAS conducting special operations referred to in Article 4 of `EU 923/2012` (Art. 10(8)), and process equal-priority requests on a first-come, first-served basis (Art. 10(9)).
4. When granting authorization, issue a unique authorization number identifying the flight, operator, and USSP (Art. 10(11)) and specify the allowed deviation thresholds (Art. 10(2)(d)). When the requested volume cannot be granted, the USSP may propose an alternative authorization (Art. 10(4)).
5. Require explicit activation confirmation before takeoff: the operator requests activation when ready to start the flight (Art. 6(5)), and the USSP confirms activation without unjustified delay (Art. 10(5)).
6. Continuously monitor existing authorizations against new dynamic airspace restrictions and manned emergency traffic, updating or withdrawing authorizations as required (Art. 10(10)).

### EASA AMC/GM requirements (`EASA-Easy-Access-Rules-U-Space-2024.pdf`)
- Deviation thresholds (`AMC1 Article 6(7)` p. 61, `AMC2 Article 3(4)` p. 42, `GM1 Article 10(2)(d)` p. 86): Member States set allowed deviation thresholds through the U-space airspace risk assessment; operators plan 4D trajectories (including wind gusts and uncertainties) to remain within `volume + deviation threshold` for at least `95%` of the flight time (`< 5%` excursion budget).
- Pre-acceptance validation (`AMC1`/`AMC2 Article 10(2)(a);(b)` p. 85, `AMC1 Article 10(7)` p. 89): reject intersections against previously accepted/activated 4D trajectories (including deviation thresholds and declared contingency measures) or prohibited no-fly zones, enforce airspace capacity/density caps (`AMC1 Art. 3(4)`), validate operator/aircraft registration (`Art. 3(5)`), and include restricted-zone entry permission conditions before accepting restricted-zone operations. Rejections must explain clear failure reasons (`AMC1 Art. 10(2)(c)` p. 86); alternative proposals suggest revised start times or paths (`GM1 Art. 10(4)` p. 87).
- Weather and activation SLAs (`AMC1`/`GM1 Article 10(3)` p. 86, `AMC1`/`GM1`/`GM3 Article 10(5)` pp. 87 to 88): verify meteorological minima/maxima against the `VLOS`/`BVLOS` mode of operation at both authorization and activation; confirm takeoff activation within `5 seconds` for `95%` of requests after checking no dynamic reconfiguration, active weather breach, higher-priority override, manned emergency, or nearby non-conforming/e-conspicuous traffic; withdraw unactivated flights after `latest_start_time + time_deviation_threshold`.
- Priority tie-breaking, continuous checks, and record IDs (`AMC1`/`GM1 Article 10(8)-(11)` pp. 90 to 92, `GM1 Article 10(1)` p. 84): special operations override/withdraw conflicting normal flights; equal-priority ties follow arrival timestamp (`GM1 Art. 10(9)`); periodic monitoring of active flights runs at network-ID update intervals (`GM1 Art. 10(10)`); authorizations receive a persistent Variant 1 `UUID v4` or `v5` unique for `>= 2` years (`>= 10` years preferred) and stored with rejected dossiers for `5 years`.

## 2. 4D Operational Intent and Deconfliction (`ASTM F3548-21`)

In `astm_f3548_v21_api.py` and `astm_f3548_v21_constants.py`, strategic coordination replaces point-by-point route checks with `OperationalIntent` objects built from `Volume4D` primitives:
- `Volume4D`: a `Volume3D` (`outline_circle` or `outline_polygon`, `altitude_lower` and `altitude_upper` in meters `W84`) paired with `time_start` and `time_end` (`RFC3339` in `Z`).
- `OperationalIntentState`: `Accepted` (planned and shared), `Activated` (in active use), `Nonconforming` (recoverable excursion outside volumes), `Contingent` (unrecoverable off-nominal state, must transition to `Ended`).
- `Priority`: ordinal integer defined by the regulator. A lower-priority operational intent may not create a conflict with a higher-priority operational intent; a higher-priority operational intent may conflict with a lower-priority one (`astm_f3548_v21_api.py`).
- Key strategic planning limits (`astm_f3548_v21_constants.py`):
  - `OiMaxPlanHorizonDays = 30`
  - `OiMaxVertices = 10000`
  - `IntersectionMinimumPrecisionCm = 1`
  - `OiMaxCancelTimeSeconds = 5`
  - `ConflictingOIMaxUserNotificationTimeSeconds = 5`
  - `ConflictingOIMaxUSSNotificationTimeSeconds = 1`

## 3. SORA v2.5 Operational Risk Assessment (`JARUS SORA v2.5`)

### Operational volume decomposition (Main Body Sections 2.2.1 to 2.2.4, p. 23, p. 35)
- `Operational Volume = Flight Geography + Contingency Volume`. Normal operations stay inside Flight Geography, which must include navigation, flight technical, path definition, and latency margins. Entry into Contingency Volume triggers contingency procedures.
- `Ground Risk Buffer` surrounds the Contingency Volume footprint (initial sizing may use the 1-to-1 principle or Annex E Section E.4 Criteria 3, p. 36).

### Intrinsic Ground Risk Class (`iGRC`, Table 2, p. 34)
| Max iGRC population density (people/km^2) | `<=1 m` / `25 m/s` | `<=3 m` / `35 m/s` | `<=8 m` / `75 m/s` | `<=20 m` / `120 m/s` | `<=40 m` / `200 m/s` |
| :--- | :---: | :---: | :---: | :---: | :---: |
| Controlled Ground Area | 1 | 1 | 2 | 3 | 3 |
| `< 5` | 2 | 3 | 4 | 5 | 6 |
| `< 50` | 3 | 4 | 5 | 6 | 7 |
| `< 500` | 4 | 5 | 6 | 7 | 8 |
| `< 5,000` | 5 | 6 | 7 | 8 | 9 |
| `< 50,000` | 6 | 7 | 8 | 9 | 10 |
| `> 50,000` | 7 | 8 | Certified | Certified | Certified |

- A UA weighing `<= 250 g` with max speed `<= 25 m/s` receives `iGRC = 1` regardless of population density (p. 34).
- Final GRC applies Step #3 mitigations (`Annex B`), but cannot be lower than the Controlled Ground Area value in the applicable column; any Final GRC `> 7` falls outside SORA into the Certified category (p. 39, p. 40).

### SAIL determination (Step #7 Table 7, p. 47)
| Final GRC | `ARC-a` | `ARC-b` | `ARC-c` | `ARC-d` |
| :--- | :---: | :---: | :---: | :---: |
| `<= 2` | I | II | IV | VI |
| `3` | II | II | IV | VI |
| `4` | III | III | IV | VI |
| `5` | IV | IV | IV | VI |
| `6` | V | V | V | VI |
| `7` | VI | VI | VI | VI |

### Containment and Operational Safety Objectives (Steps #8 and #9)
- Adjacent area lateral boundary (Section 4.8.3, p. 48) equals 3 minutes of flight at max UA speed, clamped to `[5 km, 35 km]` (UA `< 250 g` applies Low containment with no adjacent population limits).
- Step #9 Table 14 (p. 54) assigns Low (`L`), Medium (`M`), High (`H`), or Not Required (`NR`) integrity and assurance levels across 17 OSOs by SAIL level, including `OSO#06` (C3 link), `OSO#07` (conformity check), `OSO#08` (operational procedures), `OSO#13` (external/UTM services), and `OSO#23` (environmental conditions).

### Air Risk Class (`ARC`) and strategic mitigation (`Annex C` and `Annex D`)
- `Annex C` Table 1 (p. 12) assigns Initial ARC across 12 Airspace Encounter Categories (`AEC 1` to `AEC 12`): `ARC-d` (`AEC 1` Class B/C/D airport/heliport; `AEC 2` >500 ft AGL Mode-S/TMZ; `AEC 3` >500 ft AGL controlled), `ARC-c` (`AEC 4` >500 ft AGL uncontrolled urban; `AEC 5` >500 ft AGL uncontrolled rural; `AEC 6` Class E/F/G airport/heliport; `AEC 7` <500 ft AGL Mode-S/TMZ; `AEC 8` <500 ft AGL controlled; `AEC 9` <500 ft AGL uncontrolled urban), `ARC-b` (`AEC 10` <500 ft AGL uncontrolled rural; `AEC 11` >FL600), and `ARC-a` (`AEC 12` atypical/segregated airspace).
- `Annex C` Sections 5 and 6 (pp. 7 to 17) permit lowering Initial ARC to Residual ARC with competent authority/ANSP approval using Operational Restrictions (`boundary`, `chronology`, or `time of exposure` lowering local encounter density per Table 2, p. 14) or Common Structures and Rules (VLL airspace <500 ft AGL in `AEC 7` to `9` via common flight rules and airspace structures, capped at 1 ARC reduction and excluded for `AEC 1` to `5`, `10`, and `11` per Section 6.3, pp. 15 to 16).
- `Annex C` Section 7 (p. 17) forbids double-counting strategic and tactical mitigations and lets authorities raise temporary Residual ARC during events such as airshows.
- `Annex D` Section 5 (pp. 4 to 11) maps Residual ARC to BVLOS Tactical Mitigation Performance Requirements (`TMPR`) (`ARC-a` none, `ARC-b` Low Risk Ratio `<= 0.66`, `ARC-c` Medium Risk Ratio `<= 0.33`, `ARC-d` High Risk Ratio `<= 0.1`); VLOS generally covers Low, Medium, and High TMPR when backed by a documented de-confliction scheme.

## 4. Vietnam Statutory Licensing and Permit Rules (`Law 49/2024/QH15` and `Decree 288/2025/ND-CP`)

### Statutory principles (`Law 49/2024/QH15`)
- Article 29: every UA must be registered before operation (by Police or MND authorities).
- Article 30: MND (or MPS for police UA with MND concurrence in restricted zones, plus Ministry of Transport concurrence near civil aerodromes under Law 49, transferred to the Ministry of Construction under Decree `288/2025/NĐ-CP` Article `21(3)(a)`) issues flight permits; exemptions apply only to recreational VLOS UA `< 0.25 kg` outside prohibited and restricted zones, and authorized emergency operations protecting life or property with prior notification.
- Articles 31 and 32: remote pilots must be at least 18 years old and hold a visual or instrument flight license (except under Article 30(3)(a)), and must submit pre-flight forecast/notification/coordination.

### Aircraft classification and usage taxonomy (`Decree 288/2025/ND-CP` Article 4)
| MTOW Class | Weight range (`Art. 4(1)`) | Control methods (`Art. 4(2)`) | Permitted usage categories (`Art. 4(3)`) |
| :--- | :--- | :--- | :--- |
| `Loại 1` | `< 0.25 kg` | Visual (`VLOS`) or instrument/programmed (`BVLOS`) | Commercial, agriculture, survey/monitoring, recreation, R&D, training, official duty, other |
| `Loại 2` | `0.25 kg` to `< 2 kg` | Visual or instrument/programmed | Same 8 usage categories |
| `Loại 3` | `2 kg` to `< 25 kg` | Visual or instrument/programmed | Same 8 usage categories |
| `Loại 4` | `25 kg` to `< 150 kg` | Visual or instrument/programmed | Same 8 usage categories |
| `Loại 5` | `>= 150 kg` | Visual or instrument/programmed | Same 8 usage categories |

### Pilot licensing and multi-UA authorization (`Decree 288/2025/ND-CP` Articles 19, 27, 28, 34)
- Age and medical sobriety (Art. 19(2)): remote pilots must be at least `18 years old` (exempt for `< 0.25 kg`) with zero blood/breath alcohol, narcotics, sedatives, or prohibited substances.
- `Class A` license (`Hạng A`, VLOS, valid `10 years`, Art. 19(3), 27(1)(a), 27(2), 28(2)(b)): required for UA from `0.25 kg` to `< 2 kg` operated within visual line of sight after aeronautical theory examination.
- `Class B` license (`Hạng B`, instrument/programmed, valid `10 years`, Art. 19(3), 27(1)(b), 27(2), 28(2)(c)): required for UA `>= 2 kg`, BVLOS flights, or central-controller programmed operations after theory and practical examination (or MND-recognized foreign certificates). Registration (`Art. 19(1)`) and license (`Art. 19(3)`) mandates enter into force on `2026-07-01` (`Art. 34(2)`).
- Simultaneous multi-UA and foreign flights (Art. 19(4), 19(6)): operating `>= 2` aircraft concurrently requires technical specification proof of safety compliance (and authority approval for aerial light/formation displays); foreign operators require a Vietnamese sponsor (`bảo lãnh`).

### Flight permit SLAs, validity caps, and coordination deadlines (`Decree 288/2025/ND-CP` Articles 21, 22, 25)
- Permit exemptions (Art. 21(1)(b)): recreational UA `< 0.25 kg` outside prohibited/restricted zones, and urgent search-and-rescue operations (with notice to local military, police, and regional ATS if affecting civil/military traffic). Temporary-registration UA receive geographically bounded permits only (Art. 21(1)(đ)).
- Permit scope and validity caps (Art. 21(1)(c)-(d), 21(4)): one permit per flight activity; max validity is `30 days` (standard), `180 days` (official duty or agricultural operations, MND), or `360 days` (traditional flight zones).
- Submission lead times and issuance SLAs (Art. 22(2)): submit at least `7 days` before flight normally, `12 days` if NOTAM publication affects ATS routes/procedures/airports, and `7 days` before the bilateral border notification deadline for border flights (exempt for urgent defense, security, or search-and-rescue). The permitting authority notifies incomplete applications within `3 working days` and decides within `5 working days` of a complete dossier; pre-flight coordination (`hiệp đồng bay`, Art. 25(2)(c)) must occur at least `24 hours` before flight (`7 days` if affecting civil aviation).

### Decentralized MND Permitting, Supervision, and Training (`Circular 146/2025/TT-BQP`, effective `2025-12-25`)
Circular `146/2025/TT-BQP` repeals `35/2017/TT-BQP`, defines UTM (`quản lý không phận UTM`, low-altitude UAV traffic management), VLOS, and BVLOS (`Art. 3`), and splits MND flight-permit authority (`Art. 9`) from operational airspace supervision (`Art. 11`) by AGL height and jurisdiction (`Bộ CHQS cấp tỉnh` includes `Bộ Tư lệnh TP.HCM` per `Art. 9(4)`):

| Authority tier | Flight permit authority (`Art. 9`, excl. airport NFZ/RFZ) | Operational supervision, forecast & coordination (`Art. 11`) |
| :--- | :--- | :--- |
| `Bộ CHQS cấp tỉnh` (incl. `Bộ Tư lệnh TP.HCM`) | `< 50 m AGL` within single province/city | Lead `< 120 m AGL` within province; coordinate `> 120 m AGL` |
| `Bộ Tư lệnh Thủ đô Hà Nội` | `< 120 m AGL` within Hanoi boundaries | Lead `< 200 m AGL` within Hanoi; coordinate `> 200 m AGL` |
| `Bộ Tư lệnh quân khu` | `< 120 m AGL` in military region; `< 50 m AGL` across `>= 2` provinces in region | Lead `120 m` to `< 200 m AGL` or across `>= 2` provinces; coordinate `> 200 m AGL` |
| `Cục Tác chiến` / `Quân chủng PK-KQ` | `Cục Tác chiến`: national airspace & FIR (`>= 120 m AGL`, airport NFZ/RFZ, cross-region) | `PK-KQ Regional Center`: lead `>= 200 m AGL` and airport NFZ/RFZ (`coord. < 200 m`); `PK-KQ`: islands/offshore & multi-area tests |

- Mandatory permit coordination (`Art. 9(8)`): all flight-permit tiers coordinate with Provincial Police and, when affecting civil aviation, with `CAAV` (`Cục Hàng không Việt Nam`) or the `VATM ATFM Center`. Electronic public-service portal infrastructure is assigned to `Cục Tác chiến` with `Bộ Tư lệnh 86` and Viettel (`Art. 13(2)(b)`).
- Pilot training and license recognition (`Art. 4 to 5`, `Art. 12`): establishes a single 11-module curriculum (covering aviation law, aerodynamics/meteorology, basic UTM, VLOS, BVLOS, threat management, and abnormal situations) allocated `25%` to `50%` theory, `40%` to `65%` practical, and `10%` final assessment (leaving exact hour totals to vocational-education law and keeping the `Class A`/`Class B` license tiers in `Decree 288/2025/NĐ-CP`). `Quân chủng PK-KQ` supervises exams and recognizes foreign certificates/licenses within `5 working days` (`Art. 12(3)(b)`, `Form 02`).
- MPS security flight permits (`Circular 78/2026/TT-BCA` Articles `20 to 22`, effective `2026-07-20`): `Cục Kỹ thuật nghiệp vụ` issues permits nationwide and `Công an cấp tỉnh` within each province for police-managed UA, exchanging permitted flight data with MND (`Art. 21`); experimental aircraft are exempt from permit/registration preconditions (`Art. 22(2)`).

### Vietnam Adopted Airworthiness and Operational Standards (`Circular 39/2025/TT-BQP`, effective `2025-07-21`)
Excluding MND/MPS service aircraft (`Art. 2(2)`), `Circular 39/2025/TT-BQP` Annex I specifies:
- Airworthiness options (`Sec. 1.1 to 1.5`): meet at least one of `FAA 14 CFR Part 107 Subpart D` (`107.120`/`107.130`), `GOST R 59751-2021`, `EU 2024/1107/1108/1110`, or `GB 42590-2023`; airworthiness exemptions require complying with `GB 42590-2023` clauses `4.1` (Geo-Fencing), `4.3` (Emergency response), `4.9` (Error prevention), `4.10` (Sense and avoid), `4.11` (Data link protection), and `4.15` (Lighting).
- System, operational, and UTM provider standards (`Sec. 2.1 to 2.7`, `3.5`, `4.1`, `5`): `ISO 21384-2:2021` (or `GOST R 59519-2021`, `ASTM F2910-22`, `ASTM F3298-24` for imports from `2025-07-01`), `ISO 24356:2022` tethered UAS (`2025-07-01`), `ISO 24352:2023` small-UAS power and `FAA ASSURE A.5` maintenance (`2025-07-01`), `ISO 21384-3:2023` operational procedures, `ISO 4358:2023`, `ISO 5286:2023`, `ISO 5110:2023` wind/rain stability, and `ISO 24355:2023` flight control (`2026-07-01`), plus `ISO 23629-12:2022` UTM service provider requirements (`2028-07-01`).

## 5. Current Codebase Gaps (`flight` and `mission`)

1. [`FlightServiceImpl.java`](../../../flight/src/main/java/com/utm/flight/service/FlightServiceImpl.java#L485-L488) bypasses `validateStrategicTrajectoryDeconfliction` and `validateAirspaceCompliance` when `hasOverride` (battery feasibility override) is present.
2. `flight.risk_assessment` ([`08-flight.md`](../../../docs/api/08-flight.md#L50)) stores only a static `LOW`/`MEDIUM`/`HIGH` label instead of computing GRC, ARC, SAIL, and adjacent-area containment.
3. Flight creation and authorization ([`FlightServiceImpl.java`](../../../flight/src/main/java/com/utm/flight/service/FlightServiceImpl.java)) do not enforce mandatory `EU 2021/664` Annex IV fields (declared lost-C2-link procedure, allowed deviation thresholds, identification technology) or separate `Accepted` -> `Activated` takeoff confirmation.
4. [`ConflictDetectionServiceImpl.java`](../../../conflict/src/main/java/com/utm/conflict/service/ConflictDetectionServiceImpl.java#L869-L970) `checkTrajectory4D` checks 1D time-interpolated points with fixed `150.0 m` / `30.0 m` thresholds rather than `Volume4D` flight geography + contingency buffers with ordinal `Priority` arbitration.

## 6. Missing Reference Gaps

- `ASTM F3548-21` full PDF and Vietnam-adopted paywalled ISO/GB standards (`ISO 21384-3:2023`, `ISO 23629-12:2022`, `GB 42590-2023`): primary regulatory and `EU 2021/664` AMC/GM rules (`EASA-Easy-Access-Rules-U-Space-2024.pdf`), SORA `v2.5` annexes, Vietnam Law `49/2024/QH15`, Decree `288/2025/NĐ-CP`, Circulars `39/2025/TT-BQP`, `146/2025/TT-BQP`, `78/2026/TT-BCA`, and open InterUSS YAML/Python schemas are already on disk.
- MPS security-flight internal SOP (`Circular 78/2026/TT-BCA` Article 20(4)): detailed timelines and interagency procedures are delegated to `Cục Kỹ thuật nghiệp vụ` and not published in the circular text.
