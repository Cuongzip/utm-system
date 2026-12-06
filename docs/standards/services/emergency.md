# Emergency Response and Contingency Aviation Specification

> [Back to standards index](../README.md)

Target microservice: `emergency`, plus off-nominal transitions and conformance hooks in `flight`, `conflict`, and `telemetry`.

## Reference Sources

- [`astm_f3548_v21_api.py`](../references/03-astm-f3548-interuss/astm_f3548_v21_api.py) and [`astm_f3548_v21_constants.py`](../references/03-astm-f3548-interuss/astm_f3548_v21_constants.py)
- [`EU-2021-664-U-Space-Framework.pdf`](../references/01-easa-uas-uspace/EU-2021-664-U-Space-Framework.pdf) and [`EASA-Easy-Access-Rules-U-Space-2024.pdf`](../references/01-easa-uas-uspace/EASA-Easy-Access-Rules-U-Space-2024.pdf) (Articles 4, 6, 8, 10, 11, 13 AMC/GM, Annex IV)
- [`EU-2019-945-UAS-Technical-GeoAwareness.pdf`](../references/01-easa-uas-uspace/EU-2019-945-UAS-Technical-GeoAwareness.pdf) (low battery warning)
- [`EASA-Easy-Access-Rules-UAS-2026.pdf`](../references/01-easa-uas-uspace/EASA-Easy-Access-Rules-UAS-2026.pdf) (`AMC3 UAS.SPEC.030(3)(e)` ERP, `UAS.STS-01.040`, Appendix 5 `(6)(d)`)
- [`JARUS-SORA-v2.5-Main-Body-JAR_doc_25.pdf`](../references/04-jarus-sora/JARUS-SORA-v2.5-Main-Body-JAR_doc_25.pdf), [`JARUS-SORA-v2.5-Annex-B-JAR_doc_27.pdf`](../references/04-jarus-sora/JARUS-SORA-v2.5-Annex-B-JAR_doc_27.pdf), and [`JARUS-SORA-v2.5-Annex-E-JAR_doc_28.pdf`](../references/04-jarus-sora/JARUS-SORA-v2.5-Annex-E-JAR_doc_28.pdf)
- [`ICAO-UTM-Framework-Edition-4.pdf`](../references/05-icao-faa-separation-row/ICAO-UTM-Framework-Edition-4.pdf) (p. 16, Appendix G)
- [`FAA-UTM-ConOps-v2.0.pdf`](../references/05-icao-faa-separation-row/FAA-UTM-ConOps-v2.0.pdf)
- [`astm_f3411_v22a_api.py`](../references/06-astm-f3411-remote-id/astm_f3411_v22a_api.py) (`RIDOperationalStatus.Emergency`)
- [`Luat-49-2024-QH15-Chuong-IV-Quan-Ly-UAV.txt`](../references/07-vietnam-uav-regulations/Luat-49-2024-QH15-Chuong-IV-Quan-Ly-UAV.txt) and [`Luat-49-2024-QH15-Phong-Khong-Nhan-Dan.pdf`](../references/07-vietnam-uav-regulations/Luat-49-2024-QH15-Phong-Khong-Nhan-Dan.pdf) (Articles 30, 33, 34)
- [`ND-288-2025-ND-CP-Quan-Ly-UAV.pdf`](../references/07-vietnam-uav-regulations/ND-288-2025-ND-CP-Quan-Ly-UAV.pdf) (Articles 21, 22, 24, 25)
- [`TT-146-2025-TT-BQP-Dao-Tao-Phan-Cap-UAV.pdf`](../references/07-vietnam-uav-regulations/TT-146-2025-TT-BQP-Dao-Tao-Phan-Cap-UAV.pdf) (Article 10)
- [`TT-39-2025-TT-BQP-Tieu-Chuan-Ky-Thuat-UAV.pdf`](../references/07-vietnam-uav-regulations/TT-39-2025-TT-BQP-Tieu-Chuan-Ky-Thuat-UAV.pdf) (Annex I Sec. 1.5; Annex II items 39, 56)

## 1. Off-Nominal Operational State Machine (`ASTM F3548-21`)

In `astm_f3548_v21_api.py` (lines 128 to 144) and `astm_f3548_v21_constants.py` (lines 30 to 48), off-nominal operations follow two distinct states with strict notification and update timers:

| State | Trigger condition | Required UTM / USS behavior | Timing bound (`constants.py`) |
| :--- | :--- | :--- | :--- |
| `Nonconforming` | UA is temporarily outside its authorized volumes, expected to recover | USS serves live telemetry via `/uss/v1/operational_intents/{entityid}/telemetry` to peers and may update the operational intent without an OVN key while adjusting volumes as flown | `MaxRecoverableTimeInNonconformingStateSeconds = 60`; `OiMaxUpdateTimeNonconfSeconds = 5`; `OiMaxUpdateRestoreConfSeconds = 5` |
| `Contingent` | UA is unrecoverably unable to conform to its coordinated operational intent | USS updates the operational intent without an OVN key, notifies affected users and peer USSPs, serves peer telemetry, and transitions the intent to `Ended` | `OiMaxUpdateTimeContingentSeconds = 5`; `TransitionToEndedMaxTimeSeconds = 5`; `UserOiStateChangeNotificationMaxSeconds = 5`; `UssOiChangeNotificationMaxSeconds = 5` |

- Any USS function failure affecting UTM duties triggers `UssFunctionFailureNotificationMaxSeconds = 5`.

## 2. EASA Contingency, Lost C2 Link, and Emergency Propagation Rules

- Pre-flight contingency declaration (`EU 2021/664` Article 6(8) and Annex IV item 9; `EASA-Easy-Access-Rules-U-Space-2024.pdf` `AMC1`/`AMC2`/`GM1 Article 6(8)`, pp. 61 to 62; `EASA-Easy-Access-Rules-UAS-2026.pdf` Appendix 5 `(6)(d)`, p. 556): each flight request declares per-flight contingency procedures addressing flight-geography exit, uninvolved-person entry, adverse weather, C2 signal/control loss, engine/power/energy depletion, unlawful interference, authorization revocation, and USSP service degradation (safely ending active flights unless non-hazard continuation is approved under `AMC2 Art. 6(8)`).
- Emergency Response Plan and flight termination (`EASA-Easy-Access-Rules-UAS-2026.pdf` `AMC3 UAS.SPEC.030(3)(e)`, pp. 467 to 470; `UAS.STS-01.040`, p. 536): when contingency procedures fail to restore control and the UA leaves the operational volume or risks harming third parties, critical infrastructure, or manned aircraft, the ERP transitions via a designated Emergency Response Manager (`ERM`) and Emergency Response Team (`ERT`) using escalation-limiting checklists, authority alerts, and evidence preservation; FTS must be verified operational pre-flight and triggered before operational-volume breach.
- Emergency priority across traffic feeds (`astm_f3411_v22a_api.py` lines 273 to 283; `EU 2021/664` Art. 8(2)(f) and Art. 11(3)(a)): `RIDOperationalStatus.Emergency` takes precedence over `Undeclared`, `Ground`, `Airborne`, and `RemoteIDSystemFailure`, and must be propagated through network identification and traffic information services.
- Manned emergency override and dynamic reconfiguration (`EU 2021/664` Article 10(10); `U-Space EAR 2024` `AMC2`/`AMC3 Article 4`, p. 47): when ATC initiates dynamic airspace reconfiguration or reports a manned aircraft in emergency or unlawful interference, USSPs warn UAS operators early enough to re-route or land, withdraw/update conflicting authorizations, and acknowledge completed U-space clearance back to the ATC unit.
- Conformance breach alerting and acknowledgments (`EU 2021/664` Article 13(2); `U-Space EAR 2024` `AMC2`/`AMC4 Article 13(1)`, `AMC1 Article 13(2)`, `AMC3 Article 6(1)(b)`, pp. 58, 100 to 101): non-conformance confirms once excursions exceed `5%` of time; USSPs alert the operator within `5 seconds` (`99%` target) and notify nearby traffic, peer USSPs, and relevant ATC units when controlled airspace, U-space exit, or dynamic reconfiguration zones are threatened; UAS operators acknowledge non-conformance via USSP channels (`AMC3 Art. 6(1)(b)`), and ATS units acknowledge non-conformance alerts (`Art. 13(2)`).
- Low-battery timing (`EU 2019/945` Chapter II Section 1, item 15, p. 25): battery warnings must alert the remote pilot early enough to allow a safe landing.

## 3. SORA v2.5 Containment, Contingency Volume, and Flight Termination

- Operational volumes (`JARUS-SORA-v2.5-Main-Body`, pp. 23, 36): entering the Contingency Volume is always an abnormal condition requiring execution of contingency procedures to return to Flight Geography; exiting the Contingency Volume during loss of control ends the flight inside the Ground Risk Buffer.
- Step #8 Containment (pp. 48 to 53): defines Low, Medium, and High containment levels to protect adjacent areas and airspace. Immediate cessation of flight upon operational volume breach supports adjacent-airspace containment (p. 53).
- ERP scope in SORA 2.5 (p. 5): Emergency Response Plan (ERP) was removed as a quantitative Ground Risk Class mitigation in SORA 2.5 and stays governed under operational safety procedures (`OSO#08`) and Annex B/E assurance criteria.
- Accident investigation logging (`ICAO UTM Framework Edition 4`, p. 16): UTM systems need flight data retention policies equivalent to ATC recording requirements to support incident and accident investigation.

## 4. Vietnam Emergency, Suspension, and Interdiction Rules (`Law 49/2024/QH15` and `Decree 288/2025/ND-CP`)

- `Law 49/2024/QH15` Article 30(3)(b) and `Decree 288/2025/NĐ-CP` Articles 21(1)(b), 21(2)(b), and 22(2)(d): emergency search-and-rescue flights in urgent situations are exempt from advance permits and filing deadlines, but must notify local military, local police, and regional ATS if military or civil air traffic could be affected (urgent MPS missions notify local military authorities prior to takeoff).
- `Decree 288/2025/NĐ-CP` Article 24: authorized MND officials (Minister, Chief of the General Staff, and delegated units) or MPS may cancel permits partially or wholly for national defense, security, flight safety, or permit-issuance violations, notifying the operator directly in emergencies (or in writing) and informing local airspace managers; operators canceling an authorized flight must notify the permitting authority before planned departure (`Art. 24(4)`).
- `Law 49/2024/QH15` Article 33 and `Decree 288/2025/NĐ-CP` Article 25(5)-(6): MND commanders (Minister, Chief of General Staff, Air Defence and Air Force Commander, Military Region / Hanoi / HCMC Command commanders, Provincial Military Command chiefs, and ATS/airspace unit commanders) and MPS commanders (Minister of MPS, police unit commanders for MPS permits or protected targets) may immediately suspend flights breaching permit terms, defense/security/safety requirements, pilot qualifications, registration rules, or international treaties.
- `Law 49/2024/QH15` Article 34 and `Decree 288/2025/NĐ-CP` Article 25(7): upon detecting an Article 34(1) violation, military, police, or aviation security forces immediately enforce forced emergency landing (`ép hạ cánh khẩn cấp`) or neutralize the aircraft if it poses a serious threat to protected targets, people, or other aircraft, detain the aircraft and pilot, record/hand over evidence, and coordinate with co-located forces (the first unit detecting the breach acts first and alerts the other).
- `Circular 146/2025/TT-BQP` Article 10: sets the decentralized MND permit-cancellation hierarchy: `Cục Tác chiến` may cancel permits issued across all 4 tiers; `Bộ Tư lệnh quân khu` may cancel its own and subordinate provincial commands' permits; `Bộ Tư lệnh Thủ đô Hà Nội` and `Bộ CHQS cấp tỉnh` (including `Bộ Tư lệnh TP.HCM`) cancel permits they issued.
- `Circular 39/2025/TT-BQP` Annex I Section 1.5 and Annex II items 39 and 56: mandates `GB 42590-2023` clause `4.3` (Emergency response) for airworthiness exemptions and lists `QCVN 60:2011/BTTTT` (SAR radar transponders) and `QCVN 107:2016/BTTTT` (automatic identification SAR transmitters).

## 5. Current Codebase Gaps (`emergency`)

1. [`ResponseExecutorServiceImpl.java`](../../../emergency/src/main/java/com/utm/emergency/service/ResponseExecutorServiceImpl.java#L124) estimates RTH battery feasibility with a linear heuristic (`batteryNeeded = (distanceMeters / 1000.0) + 10.0`), ignoring aircraft mass, wind resistance, climb/landing power, and the existing [`EnergyModelServiceImpl.java`](../../../flight/src/main/java/com/utm/flight/service/EnergyModelServiceImpl.java#L24-L112) physics model.
2. [`ResponseExecutorServiceImpl.java`](../../../emergency/src/main/java/com/utm/emergency/service/ResponseExecutorServiceImpl.java#L134-L150) evaluates `DIVERT` by straight-line Haversine distance to active hubs without verifying airspace restricted zones along the diversion path or destination hub slot availability.
3. [`DecisionEngineServiceImpl.java`](../../../emergency/src/main/java/com/utm/emergency/service/DecisionEngineServiceImpl.java#L312-L365) executes `EmergencyProtocol` rows by `(emergencyType, severity)` without reading a flight-specific pre-declared Lost C2 Link contingency profile (`EU 2021/664` Annex IV(9)), broadcasting a `Contingent` volume to peer traffic (`EU 2021/664` Art. 13(2), `ASTM F3548-21`), or enforcing SORA ground-risk-buffer safety gates before `ESTOP`.

## 6. Missing Reference Gaps

- `ASTM F3322`: paywalled standard for sUAS parachute recovery and flight termination systems (needed before automating `ESTOP` hardware deployment over populated areas).
