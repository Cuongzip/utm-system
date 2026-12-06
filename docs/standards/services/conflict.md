# Conflict Detection and Tactical Separation Aviation Specification

> [Back to standards index](../README.md)

Target microservices: `conflict`, `intelligence`.

## Reference Sources

- [`EU-923-2012-SERA-Rules-of-the-Air.pdf`](../references/05-icao-faa-separation-row/EU-923-2012-SERA-Rules-of-the-Air.pdf) and [`EASA-Easy-Access-Rules-SERA-2025.pdf`](../references/05-icao-faa-separation-row/EASA-Easy-Access-Rules-SERA-2025.pdf) (`SERA.3201`, `SERA.3205`, `SERA.3210` with GM)
- [`NASA-DAIDALUS-README.md`](../references/05-icao-faa-separation-row/NASA-DAIDALUS-README.md), [`NASA-DAIDALUS-DO_365B_SUM.conf`](../references/05-icao-faa-separation-row/NASA-DAIDALUS-DO_365B_SUM.conf), and [`NASA-DAIDALUS-DO_365B_no_SUM.conf`](../references/05-icao-faa-separation-row/NASA-DAIDALUS-DO_365B_no_SUM.conf)
- [`arXiv-2206.04513-AAM-Gym-ACAS-sXu.pdf`](../references/05-icao-faa-separation-row/arXiv-2206.04513-AAM-Gym-ACAS-sXu.pdf) and [`arXiv-2503.23518-DAA-Well-Clear-ACAS-Xu.pdf`](../references/05-icao-faa-separation-row/arXiv-2503.23518-DAA-Well-Clear-ACAS-Xu.pdf)
- [`ICAO-UTM-Framework-Edition-4.pdf`](../references/05-icao-faa-separation-row/ICAO-UTM-Framework-Edition-4.pdf) (Appendix F)
- [`FAA-UTM-ConOps-v2.0.pdf`](../references/05-icao-faa-separation-row/FAA-UTM-ConOps-v2.0.pdf)
- [`EU-2021-664-U-Space-Framework.pdf`](../references/01-easa-uas-uspace/EU-2021-664-U-Space-Framework.pdf) and [`EASA-Easy-Access-Rules-U-Space-2024.pdf`](../references/01-easa-uas-uspace/EASA-Easy-Access-Rules-U-Space-2024.pdf) (Articles 3(4), 11 AMC/GM)
- [`JARUS-SORA-v2.5-Main-Body-JAR_doc_25.pdf`](../references/04-jarus-sora/JARUS-SORA-v2.5-Main-Body-JAR_doc_25.pdf) (Step #6)
- [`JARUS-SORA-Annex-D-v1.0.pdf`](../references/04-jarus-sora/JARUS-SORA-Annex-D-v1.0.pdf) (Section 5, Tables 1 and 2)
- [`TT-39-2025-TT-BQP-Tieu-Chuan-Ky-Thuat-UAV.pdf`](../references/07-vietnam-uav-regulations/TT-39-2025-TT-BQP-Tieu-Chuan-Ky-Thuat-UAV.pdf) (Annex I Sec. 1.5, 2.8)
- [`TT-146-2025-TT-BQP-Dao-Tao-Phan-Cap-UAV.pdf`](../references/07-vietnam-uav-regulations/TT-146-2025-TT-BQP-Dao-Tao-Phan-Cap-UAV.pdf) (Annex II)

## 1. Right-of-Way Rules (`EU 923/2012` `SERA.3201` to `SERA.3210`)

Under `SERA.3201` (`GM1 SERA.3201`, `EASA-Easy-Access-Rules-SERA-2025.pdf` p. 48) and `SERA.3205`, continuous collision-detection vigilance applies across all airspace classes and movement areas, and no aircraft may operate in proximity that creates a collision hazard. `EASA-Easy-Access-Rules-SERA-2025.pdf` (pp. 48 to 50) keeps airborne right-of-way paragraphs `SERA.3210(a)` to `(c)` directly normative with GM reserved for surface stop bars and vehicles.

### Geometry and priority rules (`SERA.3210`, pp. 14 to 15)

| Encounter geometry | Rule citation | Who gives way | Required maneuver |
| :--- | :--- | :--- | :--- |
| Right-of-way holder | `SERA.3210(a)` | Neither (other traffic yields) | Maintain heading and speed |
| Impaired manoeuvrability | `SERA.3210(b)` | Any aircraft aware of the impaired aircraft | Keep clear of the impaired aircraft |
| General avoidance constraint | `SERA.3210(c)` | Giving-way aircraft | Avoid passing over, under, or in front unless passing well clear and accounting for wake turbulence |
| Approaching head-on | `SERA.3210(c)(1)` | Both aircraft | Each alters heading to the right |
| Converging at same level | `SERA.3210(c)(2)` | Aircraft that has the other on its right | Alter course or altitude to remain well clear (hierarchy: balloons > sailplanes > airships > power-driven heavier-than-air; towing aircraft take priority) |
| Overtaking (rear angle `< 70 deg` to symmetry plane) | `SERA.3210(c)(3)` | Overtaking aircraft | Alter heading to the right (sailplanes may turn right or left) until entirely past and clear, whether climbing, descending, or level |
| Landing and final approach | `SERA.3210(c)(4)` | Aircraft in flight or on surface; higher-level aircraft on approach | Give way to landing/approaching aircraft; higher aircraft yields to lower aircraft (lower aircraft must not cut in front of or overtake one in final approach) |
| Emergency landing | `SERA.3210(c)(4)(ii)` | Any aircraft aware that another is compelled to land | Yield immediately |

## 2. Traffic Information and Separation Layers

- Under `EU 2021/664` Article 11 (p. 10) and `EASA-Easy-Access-Rules-U-Space-2024.pdf` `GM2 Article 11` (p. 93), the traffic information service notifies operators of conspicuous manned aircraft and UAS traffic near their position or intended route, carrying position, report time, speed, heading or direction, and emergency status when known. Collision avoidance and separation responsibility remain with the UAS operator and cannot be transferred to USSPs or ANSPs (other than USSP strategic flight authorization and ATC dynamic airspace reconfiguration); `GM4 Article 3(4)` (p. 43) recommends residual `ARC-b` in U-space relying on traffic information and dynamic reconfiguration.
- `ICAO UTM Framework Edition 4` Appendix F (pp. 42 to 43) treats airspace organization, 4D trajectory planning, and demand-capacity balancing as strategic deconfliction to reduce tactical workload, because tactical deconfliction requires higher computation/communication resources and depends on cooperative traffic.
- `JARUS SORA v2.5` Step #6 Table 6 (pp. 44 to 45) sets BVLOS Tactical Mitigation Performance Requirements (`TMPR`) by Residual ARC: `ARC-a` (no requirement), `ARC-b` (Low), `ARC-c` (Medium), and `ARC-d` (High). For VLOS operations, visual traffic detection is assumed limited to `2 NM`, and EVLOS observer-to-pilot communication latency must stay below `15 seconds`.
- Vietnam statutory DAA adoption (`Circular 39/2025/TT-BQP` Annex I Sec. 1.5 and 2.8; `Circular 146/2025/TT-BQP` Annex II): `TT 39/2025/TT-BQP` mandates `ISO 15964:2025` (*Detection and avoidance for uncrewed aircraft systems*) starting `2026-07-01` and requires `GB 42590-2023` clause `4.10` (Sense and avoid) for airworthiness exemptions, while `TT 146/2025/TT-BQP` Annex II catalogs optical/LiDAR collision-avoidance and eVTOL DAA subsystems.

### SORA Annex D Tactical Mitigation Performance Requirements (`TMPR`)
Under `JARUS-SORA-Annex-D-v1.0.pdf` Sections 5.3 to 5.4 (pp. 5 to 11), tactical mitigation covers residual MAC risk across five DAA sub-functions (`Detect`, `Decide`, `Command`, `Execute`, `Feedback Loop`) and three assurance/failure-rate bands:

| TMPR Level | Risk Ratio (`Table 1`, p. 6) | Integrity (`Table 2`, p. 10) | Assurance & qualitative criteria (`Table 1`, pp. 7 to 9; `Table 2`, p. 11) |
| :--- | :--- | :--- | :--- |
| `N/A` (`ARC-a`) | No quantitative guidance | `< 1E-2 Loss/FH` | No assurance required; VLOS generally covers Low/Medium/High TMPR with a documented de-confliction scheme |
| `Low` (`ARC-b`) | `<= 0.66` | `< 1E-2 Loss/FH` | Operator declaration; detect `~50%` via web traffic/low-cost ADS-B/FLARM/dynamic geofencing/scanner; documented `Decide` criteria & observer phraseology; C2 `Command` latency `<= 5 s`; `Execute` descend to `<= 60 ft AGL` in `< 1 min`; `Feedback Loop` example `5 s` update / `10 s` latency (`3 NM`) |
| `Medium` (`ARC-c`) | `<= 0.33` | `< 1E-3 Loss/FH` | Operator evidence; detect `~90%` via ground DAA/radar, ADS-B In/UAT In/FLARM, ATC, or UTM surveillance/conflict services; pilot `Decide <= 5 s` with HMI & failure-rate assessment; C2 `Command <= 3 s`; `Execute` vertical/horizontal (`>= 50 kt`, `>= 500 ft/min`, `>= 3 deg/s`); intruder/ownship `Feedback Loop <= 3 s` |
| `High` (`ARC-d`) | `<= 0.1` | `< 1E-5 Loss/FH` | Third-party verification; certified system meeting `RTCA SC-228` or `EUROCAE WG-105` MOPS/MASPS across all five sub-functions |

- Equipage mismatch warning (`Annex D` Section 5.3.3, pp. 9 to 10): transponder-only systems (`TCAS II`/`ACAS-II`) do not mitigate non-transponder traffic or incompatible broadcasts (such as `FLARM`-equipped gliders); tactical receivers must reflect local manned equipage.

## 3. Quantitative Well Clear and NMAC Reference Values

### RTCA DO-365B baseline (`NASA-DAIDALUS-DO_365B_SUM.conf`)
DAIDALUS implements RTCA DO-365B Detect and Avoid alerting and maneuver guidance for larger UAS operating in civil airspace (`lookahead_time = 180.0 s`, `horizontal_nmac = 500.0 ft`, `vertical_nmac = 100.0 ft`):

| Alerter profile | `WCV_DTHR` | `WCV_ZTHR` | `WCV_TTHR` | `WCV_TCOA` | `alerting_time` |
| :--- | :--- | :--- | :--- | :--- | :--- |
| `DWC_Phase_I_SUM` (cooperative en-route) | `0.66 nmi` | `700.0 ft` (`NONE`), `450.0 ft` (`MID`/`NEAR`) | `35.0 s` | `0.0 s` | `50.0 s` (`NONE`/`MID`), `25.0 s` (`NEAR`) |
| `DWC_Phase_II_SUM` (terminal/smaller) | `1500.0 ft` | `450.0 ft` | `0.0 s` | `0.0 s` | `40.0 s` |
| `DWC_Non_Coop_SUM` (non-cooperative) | `2200.0 ft` | `450.0 ft` | `0.0 s` | `0.0 s` | `50.0 s` (`NONE`/`MID`), `20.0 s` (`NEAR`) |

- Alerting stability parameters in `NASA-DAIDALUS-DO_365B_SUM.conf`: `hysteresis_time = 5.0 s`, `persistence_time = 4.0 s`, `recovery_stability_time = 3.0 s`, M-of-N filter `alerting_m = 2`, `alerting_n = 4`.
- Sensor Uncertainty Mitigation (SUM) weights in `NASA-DAIDALUS-DO_365B_SUM.conf`: `h_pos_z_score = 1.5`, `h_vel_z_score_min = 0.5`, `h_vel_z_score_max = 1.0`, `h_vel_z_distance = 5.0 nmi`, `v_pos_z_score = 0.75`, `v_vel_z_score = 1.5` (all disabled when using `NASA-DAIDALUS-DO_365B_no_SUM.conf`).

### AAM corridor research benchmark (`arXiv-2206.04513`)
In MIT Lincoln Laboratory's AAM-Gym corridor separation study (`arXiv-2206.04513`, Table I, p. 6), corridor simulation hyperparameters use `NMAC = 150 m` and `LoWC = 450 m`. Treat these values as a research testbed reference for AAM corridors rather than a statutory small-drone regulation.

## 4. Current Codebase Gaps (`conflict` and `intelligence`)

1. [`ConflictDetectionServiceImpl.java`](../../../conflict/src/main/java/com/utm/conflict/service/ConflictDetectionServiceImpl.java#L75-L97) hardcodes `horizontalThresholdM = 150.0`, `verticalThresholdM = 30.0`, `criticalHorizontalM = 50.0`, `criticalVerticalM = 15.0`, `predictedTcpaMaxSec = 90.0`, `predictedMaxDistanceM = 1000.0`, `acasRaTcpaSec = 18.0`, and `acasRaMaxDistanceM = 500.0` without M-of-N persistence, hysteresis filtering, or explicit distinction between manned/cooperative/non-cooperative targets.
2. [`ConflictServiceImpl.java`](../../../conflict/src/main/java/com/utm/conflict/service/ConflictServiceImpl.java#L381-L539) and [`ForesightService.java`](../../../intelligence/src/main/java/com/utm/intelligence/service/ForesightService.java#L1347-L1478) compute resolution advice separately using different cost models and thresholds.
3. [`ForesightService.java`](../../../intelligence/src/main/java/com/utm/intelligence/service/ForesightService.java#L1367-L1396) selects which UAS yields using `isMannedObject`, `lockedObjectIds`, and `priorityScore(flightType, batteryPercentage)`, and `ConflictServiceImpl` defaults to moving `primaryFlightId`. Neither implements `SERA.3210` geometry checks for head-on right turns, converging right-hand priority, overtaking `< 70 deg` rear cone, impaired aircraft, or landing/emergency priority.

## 5. Missing Reference Gaps

- `ASTM F3442 / F3442M`, `RTCA DO-396` (ACAS sXu MOPS), and `ISO 15964:2025` (adopted by `Circular 39/2025/TT-BQP`): paywalled standards needed for official statutory small-UAS Well Clear volumes (`sWC`) and small-NMAC (`sNMAC`) thresholds in low-altitude UTM airspace (because `DO_365B` is calibrated for larger UAS and `arXiv-2206.04513` is an academic corridor benchmark).
