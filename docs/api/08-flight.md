# 08. MODULE FLIGHT & FEASIBILITY (Thực thể: `Flight`, `FlightConformance`, `FeasibilityEvaluation`)

> [← Quay lại Mục lục API](README.md) | [Quy chuẩn thiết kế chung](00-common-standards.md)

Trọng tâm vận hành của hệ thống UTM: Chuyển đổi từ Kế hoạch nhiệm vụ sang Chuyến bay thực tế được kiểm soát không lưu, quản lý toàn bộ vòng đời chuyến bay (Phê duyệt ATC, Khởi hành, Giám sát hành trình, Hoàn thành, Hủy khẩn cấp/Hạ cánh khẩn cấp), giám sát sai số hành lang 4D thời gian thực (4D Conformance Monitoring); đồng thời tích hợp bộ đánh giá tính khả thi trước chuyến bay (Pre-flight Feasibility Check), tính toán mô hình tiêu thụ năng lượng vật lý dựa trên dung lượng pin, thời tiết khí tượng thực tế (sức cản của gió) và tải trọng hàng hóa để đưa ra phán quyết bay (Go / Marginal / No-Go).

---

## 8.1 Cấu Trúc Bảng Dữ Liệu

### Bảng `flight`
> **Kế thừa kiểm toán**: Kế thừa toàn bộ từ `AbstractAuditEntity` (`id`, `created_on`, `created_by`, `last_modified_on`, `last_modified_by`).

| Tên Cột DB (PostgreSQL) | Kiểu Dữ Liệu DB | Kiểu DTO | Khóa / Ràng Buộc | Ý Nghĩa Nghiệp Vụ |
| :--- | :--- | :--- | :--- | :--- |
| `flight_number` | `varchar(100)` | `string` | NOT NULL, **UNIQUE** | Mã số hiệu chuyến bay (vd: `FL-2026-001`) |
| `drone_id` | `varchar(36)` | `string` | **FK** -> `drone.id`, NOT NULL | Phương tiện bay thực hiện |
| `departure_hub_id` | `varchar(36)` | `string` | **FK** -> `hub.id`, NOT NULL | Trạm cất cánh |
| `arrival_hub_id` | `varchar(36)` | `string` | **FK** -> `hub.id`, NOT NULL | Trạm hạ cánh |
| `pilot_id` | `varchar(100)` | `string` | NULLABLE | Phi công phụ trách giám sát |
| `scheduled_departure` | `timestamptz` | `string (ISO 8601)` | NOT NULL | Thời điểm dự kiến cất cánh |
| `scheduled_arrival` | `timestamptz` | `string (ISO 8601)` | NOT NULL | Thời điểm dự kiến hạ cánh |
| `actual_departure` | `timestamptz` | `string (ISO 8601)` | NULLABLE | Thời điểm cất cánh thực tế |
| `actual_arrival` | `timestamptz` | `string (ISO 8601)` | NULLABLE | Thời điểm hạ cánh thực tế |
| `cruising_altitude_m` | `double precision` | `number` | NULLABLE | Độ cao bay hành trình chuẩn **AGL** (mét so với mặt đất/bệ đáp) |
| `execution_id` | `varchar(36)` | `string` | NULLABLE | Liên kết với lần thực thi nhiệm vụ |
| `mission_id` | `varchar(36)` | `string` | NULLABLE | Liên kết với nhiệm vụ gốc |
| `leg_index` | `integer` | `number` | NULLABLE | Thứ tự chặng bay trong nhiệm vụ đa chặng |
| `total_legs` | `integer` | `number` | NULLABLE | Tổng số chặng của nhiệm vụ |
| `depends_on_flight_id` | `varchar(36)` | `string` | **FK** -> `flight.id` (`ON DELETE SET NULL`), NULLABLE | Chuyến bay tiên quyết phải hoàn thành trước |
| `payload_weight_kg` | `double precision` | `number` | NOT NULL, Default: `0.0` | Khối lượng hàng hóa của chuyến bay (kg) |
| `expected_initial_battery_pct` | `double precision` | `number` | NULLABLE | Mức pin SoC kỳ vọng lúc bắt đầu chặng (phục vụ thẩm định đa chặng: `100%` sau sạc/đổi pin hoặc SoC còn dư sau trả hàng) |
| `minimum_turnaround_minutes` | `integer` | `number` | NOT NULL, Default: `0` | Thời gian chờ mặt đất tối thiểu sau khi chặng tiên quyết hạ cánh (phút) |
| `arrival_stopover_type` | `varchar(30)` | `string` | NULLABLE, Default: `'none'` | Loại điểm dừng tại Hub đích (`none`, `recharge`, `battery_swap`, `relay_handoff`, `payload_dropoff`, `payload_pickup`) |
| `planned_route` | `jsonb` | `GeoJSON.LineString` | NOT NULL | Tuyến đường bay kế hoạch 4D (AGL với cặp điểm leo/hạ thẳng đứng tại tâm Hub) |
| `actual_route` | `jsonb` | `GeoJSON.LineString` | NOT NULL, Default: `'{"type":"LineString","coordinates":[]}'::jsonb` | Quỹ đạo bay thực tế từ telemetry |
| `waypoints` | `jsonb` | `FlightWaypoint[]` | NULLABLE | Danh sách mốc 3D chi tiết của chuyến bay |
| `authorization_status` | `varchar(50)` | `FlightAuthorizationStatus` | NOT NULL, Default: `'PENDING'` | Trạng thái phê duyệt của ATC |
| `conformance_status` | `varchar(50)` | `ConformanceStatus` | NOT NULL, Default: `'CONFORMANT'` | Mức độ tuân thủ hành lang bay (`CONFORMANT`, `NON_CONFORMING`, `CONTINGENT`, `UNKNOWN`) |
| `status` | `varchar(50)` | `FlightStatus` | NOT NULL, Default: `'SCHEDULED'` | Trạng thái vận hành chuyến bay |
| `feasibility_verdict` | `varchar(20)` | `Verdict` | NOT NULL, Default: `'UNKNOWN'` | Phán quyết khả thi pin & thời tiết |
| `feasibility_override` | `text` | `string` | NULLABLE | Ghi chú lý do cấp quyền ngoại lệ bay |
| `flight_type` | `varchar(50)` | `FlightType` | NOT NULL, Default: `'DELIVERY'` | Phân loại chuyến bay (`DELIVERY`, `INSPECTION`, `SURVEILLANCE`, `TRAINING`, `TEST`, `REPOSITIONING`, `EMERGENCY`, `SURVEY`) |
| `operation_mode` | `varchar(50)` | `FlightOperationMode` | NOT NULL, Default: `'AUTONOMOUS'` | Phương thức điều khiển (`AUTONOMOUS`, `REMOTE_PILOT`, `HYBRID`) |
| `operation_category` | `varchar(20)` | `OperationCategory` | NOT NULL, Default: `'SPECIFIC'` | Phân hạng khai thác EU 2019/947 & 2021/664 Annex IV (`OPEN`, `SPECIFIC`, `CERTIFIED`) |
| `vlos_mode` | `varchar(20)` | `VisualLineOfSightMode` | NOT NULL, Default: `'BVLOS'` | Chế độ tầm nhìn (`VLOS`, `EVLOS`, `BVLOS`) phục vụ ngưỡng khí tượng và TMPR |
| `lost_c2_link_procedure` | `varchar(40)` | `LostC2LinkProcedure` | NOT NULL, Default: `'RETURN_TO_HOME'` | Quy trình khẩn cấp khi mất liên kết C2 bắt buộc trước cấp phép (`RETURN_TO_HOME`, `HOVER_AND_WAIT`, `LAND_IMMEDIATELY`, `CONTINUE_MISSION`, `DIVERT_TO_ALTERNATE`) |
| `identification_technology` | `varchar(30)` | `IdentificationTechnology` | NOT NULL, Default: `'NETWORK_REMOTE_ID'` | Công nghệ định danh Remote ID (`NETWORK_REMOTE_ID`, `DIRECT_REMOTE_ID`, `DUAL_REMOTE_ID`, `NONE`) |
| `expected_connectivity_methods` | `jsonb` | `string[]` | NULLABLE | Danh sách kênh kết nối dự kiến (`LTE`, `5G`, `RF_900MHZ`, `SATELLITE`, `WEBSOCKET`) |
| `endurance_minutes` | `integer` | `number` | NULLABLE | Thời lượng bay tối đa của tàu bay (phút) theo Annex IV |
| `operator_registration_number` | `varchar(100)` | `string` | NULLABLE | Mã đăng ký tổ chức khai thác UAS (`TT 78/2026/TT-BCA`, `EU 2021/664` Annex IV #10) |
| `aircraft_serial_number` | `varchar(100)` | `string` | NULLABLE | Số seri duy nhất của tàu bay/add-on (`ANSI/CTA-2063-A`, `EU 2021/664` Annex IV #1) |
| `priority` | `integer` | `number` | NOT NULL, Default: `0` | Độ ưu tiên thứ tự chiến lược 4D (`0..100`, `ASTM F3548-21`; mặc định `100` cho `specialOperation = true`) |
| `special_operation` | `boolean` | `boolean` | NOT NULL, Default: `false` | Cờ nhiệm vụ đặc biệt (`EU 923/2012` Art. 4 / `EU 2021/664` Art. 10(8) — cấp cứu/cứu nạn/an ninh) |
| `operational_intent_state` | `varchar(30)` | `OperationalIntentState` | NOT NULL, Default: `'PLANNED'` | Trạng thái Operational Intent ASTM F3548-21 (`PLANNED`, `ACCEPTED`, `ACTIVATED`, `NONCONFORMING`, `CONTINGENT`, `ENDED`) |
| `authorization_uuid` | `varchar(36)` | `string` | NULLABLE, **UNIQUE** | Variant 1 UUID v4 bền vững cho hồ sơ cấp phép (`EASA GM1 Art. 10(11)`) |
| `activation_confirmed_at` | `timestamptz` | `string (ISO 8601)` | NULLABLE | Thời điểm xác nhận kích hoạt cất cánh (`EU 2021/664` Art. 6(5) & Art. 10(5)) |
| `activation_confirmed_by` | `varchar(100)` | `string` | NULLABLE | Tài khoản xác nhận cất cánh |
| `activation_deadline` | `timestamptz` | `string (ISO 8601)` | NULLABLE | Hạn chót kích hoạt cất cánh (`EASA AMC1 Art. 10(5)` — quá hạn bị chặn kích hoạt) |
| `min_altitude_m` | `double precision` | `number` | NULLABLE | Độ cao tối thiểu đăng ký (mét) |
| `max_altitude_m` | `double precision` | `number` | NULLABLE | Độ cao trần tối đa đăng ký (mét) |
| `corridor_radius_m` | `double precision` | `number` | NOT NULL, Default: `15.0` | Ngưỡng sai lệch ngang hành lang cấp phép (`1.0` - `500.0` m, EU 2021/664 Art. 10(2)(d)) |
| `altitude_buffer_m` | `double precision` | `number` | NOT NULL, Default: `10.0` | Ngưỡng đệm cao độ cấp phép (`1.0` - `150.0` m, EU 2021/664 Art. 10(2)(d)) |
| `authorization_number` | `varchar(100)` | `string` | NULLABLE, **UNIQUE** | Số hiệu giấy phép phê duyệt không lưu (`AUTH-YYYYMMDD-XXXX`) |
| `authorized_by` | `varchar(100)` | `string` | NULLABLE | Định danh ATC phê duyệt |
| `authorized_at` | `timestamptz` | `string (ISO 8601)` | NULLABLE | Thời điểm cấp phép |
| `population_density_class` | `varchar(40)` | `PopulationDensityClass` | NOT NULL, Default: `'SUBURBAN_UNDER_500'` | Mật độ dân cư mặt đất phục vụ bảng SORA v2.5 `iGRC` |
| `ground_mitigation_score` | `integer` | `number` | NOT NULL, Default: `0` | Tổng điểm giảm thiểu mặt đất Annex B Step #3 (`0..4`) |
| `airspace_encounter_category` | `varchar(20)` | `AirspaceEncounterCategory` | NULLABLE | Phân loại mật độ giao cắt không phận `AEC_1`..`AEC_12` (SORA Annex C Table 1) |
| `arc_strategic_mitigation` | `integer` | `number` | NOT NULL, Default: `0` | Giảm bậc ARC chiến lược hợp lệ (`0..1`, chỉ áp dụng vùng VLL `AEC_7`..`AEC_9` theo Annex C Sec. 6.3) |
| `initial_grc` | `integer` | `number` | NULLABLE | Chỉ số rủi ro mặt đất ban đầu `iGRC` (`1..10`) |
| `final_grc` | `integer` | `number` | NULLABLE | Chỉ số rủi ro mặt đất sau giảm thiểu (`1..10`, kẹp sàn Controlled Ground Area) |
| `initial_arc` | `varchar(10)` | `AirRiskClass` | NULLABLE | Mức rủi ro không phận ban đầu (`ARC_A`..`ARC_D`) |
| `residual_arc` | `varchar(10)` | `AirRiskClass` | NULLABLE | Mức rủi ro không phận tồn dư sau giảm thiểu chiến lược (`ARC_A`..`ARC_D`) |
| `sail_level` | `varchar(20)` | `SailLevel` | NULLABLE | Cấp bảo đảm SORA v2.5 Step #7 (`SAIL_I`..`SAIL_VI`, `CERTIFIED`) |
| `adjacent_area_radius_km` | `double precision` | `number` | NULLABLE | Bán kính vùng lân cận containment `clamp(maxSpeed * 180s, 5km..35km)` |
| `ground_risk_buffer_m` | `double precision` | `number` | NULLABLE | Vùng đệm rủi ro mặt đất tỷ lệ 1:1 (`max(15m, cruisingAltitudeM)`) |
| `sora_assessment_json` | `jsonb` | `SoraAssessmentVm` | NULLABLE | Ảnh chụp đánh giá SORA v2.5 + phân tầng thẩm quyền VN (`Decree 288`, `Circular 146`) |
| `risk_assessment` | `varchar(30)` | `RiskAssessmentLevel` | NULLABLE | Mức rủi ro tóm tắt ánh xạ tự động từ `SAIL` (`LOW`, `MEDIUM`, `HIGH`) |
| `mission_type` | `varchar(50)` | `string` | NULLABLE | Loại nhiệm vụ chuyên ngành |
| `mission_data` | `jsonb` | `Record<string, unknown>` | NULLABLE | Dữ liệu nghiệp vụ đặc thù kèm chuyến bay |
| `weather_conditions` | `jsonb` | `Record<string, unknown>` | NULLABLE | Ảnh chụp điều kiện thời tiết từ `weather-ais` tại thời điểm duyệt bay |
| `notes` | `text` | `string` | NULLABLE | Ghi chú vận hành / lý do từ chối, hủy chuyến |
| `version` | `bigint` | — | NOT NULL, Default: `0` | Optimistic Locking (`@Version`) |

---

### Bảng `flight_conformance` (Giám sát hành lang 4D)
> **Kế thừa kiểm toán**: Kế thừa toàn bộ từ `AbstractAuditEntity` (`id`, `created_on`, `created_by`, `last_modified_on`, `last_modified_by`).

| Tên Cột DB (PostgreSQL) | Kiểu Dữ Liệu DB | Kiểu DTO | Khóa / Ràng Buộc | Ý Nghĩa Nghiệp Vụ |
| :--- | :--- | :--- | :--- | :--- |
| `flight_id` | `varchar(36)` | `string` | **FK** -> `flight.id` (`ON DELETE CASCADE`), NOT NULL, **UNIQUE** | Chuyến bay được theo dõi (1-1) |
| `status` | `varchar(30)` | `ConformanceStatus` | NOT NULL, Default: `'UNKNOWN'` | Trạng thái tuân thủ tức thời |
| `cross_track_error_m` | `double precision` | `number` | NULLABLE | Độ lệch ngang so với tâm hành lang (mét) |
| `vertical_error_m` | `double precision` | `number` | NULLABLE | Độ lệch cao độ so với kế hoạch (mét) |
| `corridor_radius_m` | `double precision` | `number` | NOT NULL, Default: `15.0` | Bán kính hành lang an toàn cho phép (mét) |
| `altitude_buffer_m` | `double precision` | `number` | NOT NULL, Default: `10.0` | Vùng đệm cao độ cho phép (mét) |
| `current_latitude` | `double precision` | `number` | NULLABLE | Vĩ độ hiện tại của Drone |
| `current_longitude` | `double precision` | `number` | NULLABLE | Kinh độ hiện tại của Drone |
| `current_altitude` | `double precision` | `number` | NULLABLE | Cao độ hiện tại của Drone (mét) |
| `current_speed` | `double precision` | `number` | NULLABLE | Vận tốc mặt đất hiện tại (m/s) |
| `current_heading` | `double precision` | `number` | NULLABLE | Hướng mũi bay hiện tại (độ 0 - 360) |
| `last_telemetry_time` | `timestamptz` | `string (ISO 8601)` | NULLABLE | Thời điểm gói telemetry gần nhất |
| `last_evaluated_at` | `timestamptz` | `string (ISO 8601)` | NULLABLE | Thời điểm đánh giá conformance gần nhất |
| `non_conforming_since` | `timestamptz` | `string (ISO 8601)` | NULLABLE | Mốc bắt đầu duy trì trạng thái `NON_CONFORMING` chưa phục hồi (phục vụ chốt chặn 60s ASTM F3548) |
| `current_excursion_started_at` | `timestamptz` | `string (ISO 8601)` | NULLABLE | Mốc bắt đầu đợt lệch hành lang hiện tại (`OiMaxDurationPerExcursionSeconds = 10`) |
| `excursion_count` | `integer` | `number` | NOT NULL, Default: `0` | Tổng số đợt lệch hành lang ghi nhận (giới hạn `18` đợt/giờ bay) |
| `total_evaluated_seconds` | `bigint` | `number` | NOT NULL, Default: `0` | Tổng thời lượng giám sát hợp lệ (giây) |
| `total_non_conforming_seconds` | `bigint` | `number` | NOT NULL, Default: `0` | Tổng thời lượng nằm ngoài hành lang cấp phép (giây) |
| `conformance_rate_pct` | `double precision` | `number` | NOT NULL, Default: `100.0` | Tỷ lệ tuân thủ tích lũy (`%`; ngưỡng SLA tối thiểu `95.0%`) |
| `last_time_sync_drift_s` | `double precision` | `number` | NULLABLE | Độ lệch đồng bộ thời gian của gói telemetry nguồn ngoài (giây; ngưỡng `5.0 s`) |
| `operational_status` | `varchar(30)` | `string` | NULLABLE | Trạng thái Remote ID gần nhất (`UNDECLARED`, `GROUND`, `AIRBORNE`, `EMERGENCY`, `REMOTE_ID_SYSTEM_FAILURE`) |
| `violations_json` | `jsonb` | `ConformanceViolation[]` | NULLABLE | Chi tiết vi phạm hành lang dạng JSONB |

---

### Bảng `feasibility_evaluations` (Thẩm định khả thi năng lượng)
> **Kế thừa kiểm toán**: Kế thừa toàn bộ từ `AbstractAuditEntity` (`id`, `created_on`, `created_by`, `last_modified_on`, `last_modified_by`).

| Tên Cột DB (PostgreSQL) | Kiểu Dữ Liệu DB | Kiểu DTO | Khóa / Ràng Buộc | Ý Nghĩa Nghiệp Vụ |
| :--- | :--- | :--- | :--- | :--- |
| `flight_id` | `varchar(36)` | `string` | **FK** -> `flight.id` (`ON DELETE CASCADE`), NOT NULL | Chuyến bay được thẩm định |
| `drone_id` | `varchar(36)` | `string` | NOT NULL | Drone dự kiến thực hiện bay |
| `verdict` | `varchar(20)` | `Verdict` | NOT NULL | Phán quyết khả thi (`GO`, `MARGINAL`, `NO_GO`, `UNKNOWN`) |
| `margin_pct` | `double precision` | `number` | NOT NULL | Tỷ lệ pin dự trữ an toàn dôi dư (%) |
| `usable_wh` | `double precision` | `number` | NOT NULL | Năng lượng pin khả dụng (Wh) |
| `required_wh` | `double precision` | `number` | NOT NULL | Tổng năng lượng ước tính tiêu thụ (Wh) |
| `cruise_wh` | `double precision` | `number` | NOT NULL | Năng lượng bay hành trình (Wh) |
| `hover_wh` | `double precision` | `number` | NOT NULL | Năng lượng bay treo (Wh) |
| `climb_wh` | `double precision` | `number` | NOT NULL | Năng lượng leo dốc / nâng cao độ (Wh) |
| `payload_factor` | `double precision` | `number` | NOT NULL | Hệ số tải trọng hàng hóa |
| `wind_factor` | `double precision` | `number` | NOT NULL | Hệ số cản gió |
| `wind_speed_ms` | `double precision` | `number` | NULLABLE | Vận tốc gió sử dụng tính toán (m/s) |
| `confidence` | `varchar(20)` | `string` | NOT NULL | Mức độ tin cậy của thuật toán |
| `solutions_json` | `jsonb` | `FeasibilitySolution[]` | NULLABLE | Các giải pháp gợi ý khi kết quả là NO_GO |
| `explanation` | `text` | `string` | NULLABLE | Giải trình chi tiết của mô hình vật lý |
| `explanation_source` | `varchar(20)` | `string` | NOT NULL, Default: `'deterministic'` | Nguồn giải trình (`deterministic` / `llm`) |

---

## 8.2 Các Enum Định Nghĩa

```typescript
export type FlightStatus =
  | "PLANNED"           // Đang lập kế hoạch ban đầu
  | "SCHEDULED"         // Đã xếp lịch, chờ duyệt ATC và thẩm định an toàn
  | "AUTHORIZED"        // Đã được ATC cấp phép bay, sẵn sàng cất cánh
  | "ACTIVE"            // Đang bay trên không (In-flight)
  | "COMPLETED"         // Đã hạ cánh an toàn tại đích
  | "CANCELLED"         // Đã hủy trước khi cất cánh hoặc bị từ chối
  | "DIVERTED"          // Đang chuyển hướng sang bãi đáp dự phòng
  | "EMERGENCY_LANDING";// Kích hoạt hạ cánh khẩn cấp do sự cố

export type FlightAuthorizationStatus =
  | "PENDING"   // Chờ kiểm soát viên ATC xem xét
  | "APPROVED"  // Đã được ATC chấp thuận
  | "REJECTED"; // Bị ATC từ chối

export type ConformanceStatus =
  | "CONFORMANT"     // Bay đúng tâm hành lang, trần bay và cửa sổ thời gian cấp phép (JSON: "conformant"; tương thích ngược nhận "conforming")
  | "NON_CONFORMING" // Lệch hành lang/độ cao, lệch time-sync > 5s (nguồn ngoài), quá giờ hạ cánh, lỗi Remote ID, mất tín hiệu > 10s, hoặc tụt SLA (< 95%, > 10s/đợt, > 18 đợt/giờ)
  | "CONTINGENT"     // Mất tín hiệu > 25s, không phục hồi NON_CONFORMING sau > 60s, Remote ID báo EMERGENCY, rơi độ cao mất kiểm soát hoặc vi phạm 3D nghiêm trọng
  | "UNKNOWN";       // Chưa có dữ liệu viễn trắc

export type Verdict =
  | "GO"        // Đạt chuẩn an toàn (Dự trữ pin > 25%, gió dưới ngưỡng) -> Đủ điều kiện duyệt bay
  | "MARGINAL"  // Ngấp nghé ranh giới an toàn (Dự trữ 15 - 25%) -> Cần phi công/ATC xem xét
  | "NO_GO"     // Không an toàn (Pin thiếu hụt hoặc gió vượt dung sai) -> Chặn cất cánh trừ khi có override
  | "UNKNOWN";  // Chưa thẩm định

export type OperationCategory = "OPEN" | "SPECIFIC" | "CERTIFIED";
export type VisualLineOfSightMode = "VLOS" | "EVLOS" | "BVLOS";
export type LostC2LinkProcedure =
  | "RETURN_TO_HOME"
  | "HOVER_AND_WAIT"
  | "LAND_IMMEDIATELY"
  | "CONTINUE_MISSION"
  | "DIVERT_TO_ALTERNATE";
export type IdentificationTechnology =
  | "NETWORK_REMOTE_ID"
  | "DIRECT_REMOTE_ID"
  | "DUAL_REMOTE_ID"
  | "NONE";
export type OperationalIntentState =
  | "PLANNED"
  | "ACCEPTED"
  | "ACTIVATED"
  | "NONCONFORMING"
  | "CONTINGENT"
  | "ENDED";
export type PopulationDensityClass =
  | "CONTROLLED_GROUND_AREA"
  | "SPARSE_UNDER_5"
  | "RURAL_UNDER_50"
  | "SUBURBAN_UNDER_500"
  | "URBAN_UNDER_5000"
  | "DENSE_URBAN_UNDER_50000"
  | "GATHERING_OVER_50000";
export type SailLevel =
  | "SAIL_I"
  | "SAIL_II"
  | "SAIL_III"
  | "SAIL_IV"
  | "SAIL_V"
  | "SAIL_VI"
  | "CERTIFIED";
```

---

## 8.3 Mối Quan Hệ Liên Kết (Relationships)

- **`Drone` (N - 1)**: Phương tiện bay thực hiện chuyến bay (`flight.drone_id -> drone.id`).
- **`Hub` (N - 1)**: Trạm cất cánh (`departure_hub_id`) và trạm hạ cánh (`arrival_hub_id`).
- **`MissionExecution` (N - 1)**: Chuyến bay được tạo từ một đợt thực thi nhiệm vụ (`flight.execution_id -> mission_execution.id`).
- **`FlightConformance` (1 - 1)**: Bảng giám sát hành lang bay 4D độc lập cho chuyến bay (`flight.id <-> flight_conformance.flight_id`).
- **`FeasibilityEvaluation` (1 - N)**: Lịch sử các lần thẩm định năng lượng trước và trong chuyến bay (`flight.id <- feasibility_evaluations.flight_id`).
- **`ConflictService` & `EmergencyService` (Inter-service)**: Phân tách ranh giới chuẩn hàng không (ICAO / FAA UTM): khi phát hiện vi phạm hành lang không gian 4D (`geofence_violation`), gọi `ConflictClientService` để cảnh báo không phận; các sự cố kỹ thuật thân tàu / đường truyền C2 (`battery_low`, `battery_critical`, `motor_failure`, `signal_weak`, `signal_lost`) chuyển thẳng sang `EmergencyClientService` mà không ghi rác `equipment_failure` vào bảng `conflict`.

---

## 8.4 Chi Tiết Từng Endpoint

### 8.4.1 Nhóm Quản Lý Chuyến Bay (Flights & Flight Plans)

#### `GET /api/v1/flights`
Lấy danh sách các chuyến bay có phân trang và bộ lọc linh hoạt.

- **Chỉ định role**: Authenticated
- **Input (Query Params)**:
  - `status`: Lọc theo trạng thái chuyến bay (`planned`, `scheduled`, `authorized`, `active`, `completed`, `cancelled`, `diverted`, `emergency_landing`).
  - `authorizationStatus`: Lọc theo trạng thái duyệt (`pending`, `approved`, `rejected`).
  - `pilotId`: Lọc theo phi công phụ trách.
  - `droneId`: Lọc theo Drone thực hiện.
  - `executionId`: Lọc theo phiên thực thi nhiệm vụ (`MissionExecution`).
  - `hubId`: Lọc theo Hub cất cánh hoặc hạ cánh.
  - `flightType`: Lọc theo loại chuyến bay (`delivery`, `inspection`, `surveillance`, `training`, `test`, `repositioning`).
  - `from`: Lọc các chuyến bay có `scheduledDeparture >= from` (ISO-8601 date-time).
  - `to`: Lọc các chuyến bay có `scheduledDeparture <= to` (ISO-8601 date-time).
  - `limit`: Kích thước trang (mặc định: `20`, $\le 0$ để lấy toàn bộ không phân trang).
  - `offset`: Vị trí bản ghi bắt đầu (mặc định: `0`).
- **Phản hồi thành công**: `200 OK` - Model: `FlightListVm`.

---

#### `POST /api/v1/flights`
Tạo mới một hồ sơ kế hoạch chuyến bay.

- **Chỉ định role**: `admin, hub_operator, pilot`
- **Input (Request Body)** - Model: `FlightPostVm`:
  ```json
  {
    "flightNumber": "FLT-20261107-9X2M",
    "droneId": "3fa85f64-5717-4562-b3fc-2c963f66afa6",
    "departureHubId": "a1b2c3d4-e5f6-7890-abcd-ef1234567890",
    "arrivalHubId": "b2c3d4e5-f6a7-8901-bcde-f12345678901",
    "pilotId": "PILOT-VN-007",
    "scheduledDeparture": "2026-10-01T08:00:00Z",
    "scheduledArrival": "2026-10-01T08:45:00Z",
    "cruisingAltitudeM": 120.0,
    "notes": "Medical parcel delivery via Corridor Bravo",
    "executionId": "550e8400-e29b-41d4-a716-446655440000",
    "plannedRoute": {
      "type": "LineString",
      "coordinates": [
        [106.7009, 10.7769, 50.0],
        [106.6800, 10.7600, 120.0],
        [106.6598, 10.7554, 30.0]
      ]
    }
  }
  ```
  - `flightNumber`: `string` (optional, nếu để trống/null thì hệ thống tự sinh số hiệu chuẩn `FLT-YYYYMMDD-XXXX`, vd: `FLT-20261107-9X2M`).
- **Logic xử lý cốt lõi**:
  1. **Giới hạn lập kế hoạch ASTM F3548-21**: Kiểm tra `scheduledDeparture <= now() + 30 ngày` (`OiMaxPlanHorizonDays = 30`, vi phạm ném `FLIGHT_PLAN_HORIZON_EXCEEDED`) và tổng số điểm nút `plannedRoute` `<= 10000` (`OiMaxVertices = 10000`, vi phạm ném `FLIGHT_ROUTE_VERTICES_EXCEEDED`).
  2. **Số hiệu chuyến bay**: Nếu `flightNumber` được truyền lên: trim, uppercase và kiểm tra trùng lặp $\rightarrow$ nếu trùng ném `409 Conflict` (`FLIGHT_NUMBER_ALREADY_EXISTED`). Nếu để trống/null: tự động sinh số hiệu duy nhất qua `BusinessCodeGenerator` (chuẩn Base32 theo ngày).
  3. Kiểm tra Drone tồn tại qua `DroneClientService` (kèm tự điền `aircraftSerialNumber` / `enduranceMinutes` từ hồ sơ Drone nếu chưa truyền) $\rightarrow$ nếu không tìm thấy ném `404 Not Found`.
  4. Kiểm tra Hub đi và đến qua `HubClientService` $\rightarrow$ nếu không tìm thấy ném `404 Not Found`.
  5. Chuẩn hóa tuyến đường 3D VTOL (`ensureVerticalHubShafts` / `anchorWaypointsWithHubs`): Dù client gửi `plannedRoute` trực tiếp hay gửi `waypoints` hoặc để trống, hệ thống luôn neo trục leo thẳng đứng tại tâm Hub đi (`[depLon, depLat, 0.0] -> [depLon, depLat, firstCruiseAlt]`) và trục hạ thẳng đứng tại tâm Hub đến (`[arrLon, arrLat, lastCruiseAlt] -> [arrLon, arrLat, 0.0]`), không nhân bản nếu đã có trục thẳng đứng.
  6. Chuẩn hóa cờ đặc biệt (`flightType == EMERGENCY || specialOperation == true` $\Rightarrow$ ép `priority >= 100`), tính toán & lưu ảnh chụp SORA v2.5 (`SoraAssessmentService` $\rightarrow$ `initialGrc`, `finalGrc`, `initialArc`, `residualArc`, `sailLevel`, `riskAssessment`), và khởi tạo `status = SCHEDULED`, `authorizationStatus = PENDING`, `conformanceStatus = CONFORMANT`, `operationalIntentState = PLANNED`.
- **Phản hồi thành công**: `201 Created` - Model: `FlightVm`.

---

#### `GET /api/v1/flights/{id}`
Lấy thông tin chi tiết một chuyến bay kèm trạng thái duyệt ATC, tuyến đường kế hoạch/thực tế và phán quyết khả thi.

- **Chỉ định role**: Authenticated
- **Phản hồi thành công**: `200 OK` - Model: `FlightVm`.
- **Phản hồi lỗi**: `404 Not Found` (`FLIGHT_NOT_FOUND`).

---

#### `PUT /api/v1/flights/{id}`
Cập nhật thông số chuyến bay khi chưa cất cánh.

- **Chỉ định role**: `admin, hub_operator, pilot`
- **Ràng buộc nghiệp vụ**:
  - Không cho phép chỉnh sửa khi chuyến bay ở trạng thái `ACTIVE`, `COMPLETED`, `CANCELLED`, `EMERGENCY_LANDING`, hoặc `DIVERTED` $\rightarrow$ `400 Bad Request`.
  - Áp dụng giới hạn `ASTM F3548-21` (`OiMaxPlanHorizonDays = 30`, `OiMaxVertices = 10000`) và tự động tính lại đánh giá SORA v2.5 + `riskAssessment` khi có cập nhật kế hoạch.
  - Nếu chuyến bay trước đó đã được ATC duyệt (`status == AUTHORIZED`), việc sửa đổi sẽ **tự động reset** trạng thái về `status = SCHEDULED`, `authorizationStatus = PENDING` và `operationalIntentState = PLANNED` để ATC phê duyệt lại.
  - `FlightPostVm` và `FlightPutVm` không nhận `feasibilityOverride` hay `feasibilityVerdict` (phán quyết khả thi do hệ thống tự đánh giá và ngoại lệ chỉ được ghi qua `POST /api/v1/flights/{flightId}/feasibility/override`). Nếu `PUT` làm thay đổi thông số ảnh hưởng khả thi (`droneId`, `departureHubId`, `arrivalHubId`, `plannedRoute`, `waypoints`, `payloadWeightKg`, `cruisingAltitudeM`, `expectedInitialBatteryPct`), hệ thống **tự động xóa** `feasibilityOverride` cũ và chạy lại đánh giá khả thi.
- **Input (Request Body)** - Model: `FlightPutVm`.
- **Phản hồi thành công**: `200 OK` - Model: `FlightVm`.

---

#### `POST /api/v1/flights/{id}/authorize`
Không lưu ATC phê duyệt cấp phép bay (chuyển Operational Intent sang trạng thái `ACCEPTED` theo `EU 2021/664` Art. 6(4), Art. 10 & `ASTM F3548-21`).

- **Chỉ định role**: `atc, admin`
- **Ràng buộc an toàn bay (Safety Guard)**:
  - Chỉ cho phép duyệt chuyến bay đang ở trạng thái `PLANNED` hoặc `SCHEDULED` và có `authorizationStatus == PENDING`.
  - **Đủ hồ sơ EU 2021/664 Annex IV**: Bắt buộc có đủ `lostC2LinkProcedure`, `operationCategory`, `vlosMode`, `identificationTechnology`, `corridorRadiusM`, `altitudeBufferM` $\rightarrow$ thiếu trường ném `400 Bad Request` (`FLIGHT_ANNEX_IV_INCOMPLETE`).
  - **Cổng SORA v2.5 (`CERTIFIED`)**: Chạy lại đánh giá SORA v2.5 mới nhất; nếu `sailLevel == CERTIFIED` (ví dụ `finalGrc > 7`) $\rightarrow$ ném `400 Bad Request` (`FLIGHT_SORA_CERTIFIED_REQUIRED`).
  - Nếu chuyến bay có kết quả thẩm định năng lượng là `NO_GO` và chưa có ghi chú ngoại lệ (`feasibilityOverride`) $\rightarrow$ Nghiêm cấm ATC phê duyệt bay $\rightarrow$ Ném `400 Bad Request` (`FLIGHT_FEASIBILITY_OVERRIDE_REQUIRED`).
  - **Không được bỏ qua kiểm tra không phận & 4D khi có `feasibilityOverride`** (`EU 2021/664` Art. 10(7), `SERA.3145`): `feasibilityOverride` chỉ miễn trừ phán quyết năng lượng/thời tiết `NO_GO`. Hệ thống luôn phải kiểm tra tuyến đường trong cửa sổ `[scheduledDeparture, scheduledArrival]` qua `airspace-service` (chặn vùng `PROHIBITED`, `NO_FLY_ZONE`, `EMERGENCY_EXCLUSION`, mức `critical`, hoặc vùng `CONDITIONAL` fail-closed -> `AIRSPACE_VIOLATION`) và kiểm tra xung đột quỹ đạo `Volume4D` có ưu tiên (`priority`, `specialOperation`, `corridorRadiusM`, `altitudeBufferM`) qua `conflict-service` (`TRAJECTORY_CONFLICT_DETECTED`) trước khi cấp phép.
- **Side-effects**: Cập nhật `authorizationStatus = APPROVED`, `status = AUTHORIZED`, `operationalIntentState = ACCEPTED`, sinh `authorizationNumber` + `authorizationUuid` (UUID v4) và gán `activationDeadline = scheduledArrival`.
- **Phản hồi thành công**: `200 OK` - Model: `FlightVm`.

---

#### `POST /api/v1/flights/{id}/sora/assess`
Tính toán lại và lưu hồ sơ rủi ro SORA v2.5 (`iGRC`, `finalGrc`, `initialArc`, `residualArc`, `sailLevel`, vùng đệm mặt đất, TMPR, phân hạng luật VN) cho chuyến bay.

- **Chỉ định role**: `pilot, hub_operator, atc, admin`
- **Phản hồi thành công**: `200 OK` - Model: `SoraAssessmentVm`.
- **Phản hồi lỗi**: `404 Not Found` (`FLIGHT_NOT_FOUND`).

---

#### `POST /api/v1/flights/{id}/reject`
Không lưu ATC từ chối cấp phép bay kèm lý do.

- **Chỉ định role**: `atc, admin`
- **Input (Request Body)** - Model: `FlightRejectVm`:
  ```json
  {
    "reason": "Airspace closed due to extreme weather storm"
  }
  ```
- **Side-effects**: Cập nhật `authorizationStatus = REJECTED`, `status = CANCELLED`, `operationalIntentState = ENDED`, lưu lý do từ chối vào `notes`.
- **Phản hồi thành công**: `200 OK` - Model: `FlightVm`.

---

#### `POST /api/v1/flights/{id}/start`
Xác nhận kích hoạt cất cánh (`Accepted -> Activated` theo `EU 2021/664` Art. 6(5) & Art. 10(5)) và chuyển trạng thái chuyến bay sang đang hoạt động (`ACTIVE`).

- **Chỉ định role**: `pilot, hub_operator, admin`
- **Ràng buộc an toàn bay**:
  - Chuyến bay bắt buộc phải có `status == AUTHORIZED` và `authorizationStatus == APPROVED`.
  - **Cổng hết hạn cấp phép (`AMC1 Art. 10(5)`)**: Nếu thời điểm hiện tại vượt quá `activationDeadline` (`scheduledArrival`), ném `400 Bad Request` (`FLIGHT_AUTHORIZATION_EXPIRED`).
  - **Re-validation tại thời điểm cất cánh (`Art. 10(5)`)**: Bắt buộc kiểm tra lại không phận (`airspace-service`), xung đột quỹ đạo `Volume4D` (`conflict-service`), và điều kiện thời tiết trực tiếp tại `departureHubId` qua `weather-ais` (nếu `NO_GO` và không có `feasibilityOverride` $\rightarrow$ ném `FLIGHT_ACTIVATION_WEATHER_BLOCKED`).
- **Side-effects**: Cập nhật `status = ACTIVE`, `operationalIntentState = ACTIVATED`, gán `actualDeparture = now()`, `activationConfirmedAt = now()`, `activationConfirmedBy`.
- **Phản hồi thành công**: `200 OK` - Model: `FlightVm`.

---

#### `POST /api/v1/flights/{id}/complete`
Xác nhận chuyến bay đã hạ cánh thành công tại bãi đáp đích.

- **Chỉ định role**: `pilot, hub_operator, admin`
- **Ràng buộc**: Chuyến bay bắt buộc phải ở trạng thái `ACTIVE`.
- **Side-effects**: Cập nhật `status = COMPLETED`, gán `actualArrival = now()`.
- **Phản hồi thành công**: `200 OK` - Model: `FlightVm`.

---

#### `POST /api/v1/flights/{id}/return-to-home`
Khởi chạy quy trình quay về trạm gốc (RTH) chuẩn hàng không (Single Source of Truth tại `flight-service`, tuân thủ `JARUS SORA v2.5` Containment, `EU 2021/664` Art. 4/6(8)/10(10), `SERA.3145`, `SERA.3210`, `EU 2019/945` và `EASA PTS-VPT-DSN`).

- **Chỉ định role**: `admin, hub_operator, pilot, atc`
- **Input (Request Body)** - Model: `FlightRthPostVm`:
  ```json
  {
    "reason": "Operator requested return to departure vertiport",
    "allowSafeFallback": true
  }
  ```
- **Logic xử lý cốt lõi**:
  1. Kiểm tra chuyến bay đang ở trạng thái `ACTIVE` hoặc `DIVERTED` (ngược lại ném `400 INVALID_FLIGHT_STATE`).
  2. **Ưu tiên SORA Containment**: Dựng tuyến quay ngược (`backtrack`) dọc `plannedRoute` đã duyệt với dốc hạ cánh 2 pha (`TOC/TOD -> 20m -> 0m`).
  3. **Tái kiểm tra không phận động (`EU 2021/664` Art. 10(10), `SERA.3145`)**: Kiểm tra hành lang quay về qua `airspace-service` trong cửa sổ thời gian thực `[now, eta]`; nếu đoạn backtrack gặp vùng cấm động mới phát sinh, thử tuyến trực tiếp 2 pha.
  4. **Thẩm định năng lượng vật lý (`EU 2019/945`, `CSFL`)**: Tính nhu cầu Wh theo tải trọng, gió và 90s treo hạ cánh; yêu cầu biên pin tối thiểu `>= 10%` sau khi chạm đất.
  5. **Chống xung đột đối đầu 4D (`SERA.3210(c)(1)`)**: Kiểm tra hành lang quay về qua `conflict-service` (`check-trajectory`); nếu phát hiện xung đột 4D, tự động thử tách tầng cao `+20m` hoặc `-20m` (tái kiểm tra không phận và 4D).
  6. **Tự động fallback an toàn (`allowSafeFallback = true`)**: Nếu đường về trạm gốc bị không phận cấm hoặc không đủ pin, tự động chọn trạm dự phòng gần nhất không có EMI, đạt chuẩn hình học, còn sức chứa, sạch không phận và đủ pin (`DIVERT`); nếu không có trạm khả dụng, phát lệnh hạ cánh kiểm soát tại chỗ (`LAND`).
  7. Lưu `contingencyRoute`, chuyển `status = DIVERTED`, `operationalIntentState = CONTINGENT`, cập nhật conformance, bắn `FLIGHT_DIVERTED` và gửi lệnh C2 kèm chính xác danh sách `waypoints` (`source = "flight-rth"` / `"flight-rth-fallback"`) tới `drone-service` để cả `simulation` và `connectivity/MAVLink` thực thi nguyên vẹn.
- **Phản hồi thành công**: `200 OK` - Model: `FlightContingencyActionVm`.
- **Phản hồi lỗi**: `400 Bad Request` (`INVALID_FLIGHT_STATE`, `AIRSPACE_VIOLATION`, `INSUFFICIENT_BATTERY_FOR_FLIGHT`), `404 Not Found` (`FLIGHT_NOT_FOUND`).

---

#### `POST /api/v1/flights/{id}/divert`
Chuyển hướng chuyến bay đang hoạt động sang một trạm Vertiport dự phòng sau khi xác minh không phận động, năng lượng pin và phân cách 4D.

- **Chỉ định role**: `admin, hub_operator, pilot, atc`
- **Input (Request Body)** - Model: `FlightDivertPostVm`:
  ```json
  {
    "targetHubId": "96683f5a-769f-44aa-b4d3-16c72f2fe0a4",
    "reason": "Dynamic airspace restriction along planned corridor"
  }
  ```
- **Logic xử lý cốt lõi**: Dựng hành lang tiếp cận 2 pha (`TOD -> 20m -> 0m`) tới `targetHubId`, chặn ngay nếu vi phạm không phận (`AIRSPACE_VIOLATION`) hoặc thiếu pin (`INSUFFICIENT_BATTERY_FOR_FLIGHT`), tự động tách độ cao `+20m`/`-20m` khi có xung đột 4D, lưu `contingencyRoute` + cập nhật `arrivalHubId`, và phát lệnh C2 `GOTO` kèm `waypoints` (`source = "flight-divert"`).
- **Phản hồi thành công**: `200 OK` - Model: `FlightContingencyActionVm`.
- **Phản hồi lỗi**: `400 Bad Request` (`INVALID_FLIGHT_STATE`, `AIRSPACE_VIOLATION`, `INSUFFICIENT_BATTERY_FOR_FLIGHT`), `404 Not Found` (`FLIGHT_NOT_FOUND`, `HUB_NOT_FOUND`).

---

#### `POST /api/v1/flights/{id}/abort`
Hủy chuyến bay hoặc kích hoạt quy trình hạ cánh khẩn cấp.

- **Chỉ định role**: `admin, hub_operator, pilot, atc`
- **Input (Request Body)** - Model: `FlightAbortVm`:
  ```json
  {
    "reason": "Critical battery degradation / motor failure"
  }
  ```
- **Logic chuyển trạng thái thông minh**:
  - Nếu chuyến bay chưa bay (tiền hành trình) $\rightarrow$ chuyển `status = CANCELLED`.
  - Nếu chuyến bay đang trên không (`ACTIVE` hoặc `DIVERTED`) $\rightarrow$ chuyển `status = EMERGENCY_LANDING`.
  - Nghiêm cấm hủy nếu chuyến bay đã `COMPLETED`, `CANCELLED` hoặc đang `EMERGENCY_LANDING`.
  - Ghi nhận lý do hủy/sự cố vào `notes`.
- **Phản hồi thành công**: `200 OK` - Model: `FlightVm`.

---

### 8.4.2 Nhóm Giám Sát Tuân Thủ Hành Lang 4D (Flight Conformance)

#### `GET /api/v1/flights/{flightId}/conformance`
Lấy trạng thái giám sát tuân thủ hành lang 4D hiện tại của chuyến bay.

- **Chỉ định role**: Authenticated
- **Phản hồi thành công**: `200 OK` - Model: `FlightConformanceVm`:
  ```json
  {
    "flightId": "550e8400-e29b-41d4-a716-446655440000",
    "status": "conforming",
    "crossTrackErrorM": 3.2,
    "verticalErrorM": 1.5,
    "corridorRadiusM": 15.0,
    "altitudeBufferM": 10.0,
    "currentLatitude": 10.7772,
    "currentLongitude": 106.7011,
    "currentAltitude": 51.5,
    "currentSpeed": 14.8,
    "currentHeading": 85.0,
    "lastTelemetryTime": "2026-10-01T08:15:30Z",
    "lastEvaluatedAt": "2026-10-01T08:15:35Z",
    "nonConformingSince": null,
    "currentExcursionStartedAt": null,
    "excursionCount": 0,
    "totalEvaluatedSeconds": 120,
    "totalNonConformingSeconds": 0,
    "conformanceRatePct": 100.0,
    "lastTimeSyncDriftS": 0.2,
    "operationalStatus": "AIRBORNE"
  }
  ```

---

#### `POST /api/v1/flights/{flightId}/conformance/evaluate`
Kích hoạt đánh giá tức thời mức độ tuân thủ hành lang 4D từ gói dữ liệu viễn trắc telemetry mới nhất của Drone.

- **Chỉ định role**: `admin, hub_operator, pilot`
- **Logic đánh giá (ASTM F3548-21 & EU 2021/664 Art. 13)**:
  - Đồng bộ ngưỡng sai lệch theo chuyến bay (`flight.corridorRadiusM`, `flight.altitudeBufferM`, fallback `15.0 m` / `10.0 m`).
  - Truy vấn telemetry mới nhất qua `TelemetryClientService`.
  - **Ưu tiên khẩn cấp Remote ID**: nếu `operationalStatus` là `EMERGENCY`, chuyển ngay sang `CONTINGENT` và kích hoạt sự cố khẩn cấp `rid_emergency`. Nếu `REMOTE_ID_SYSTEM_FAILURE`, đánh dấu `NON_CONFORMING`.
  - **Kiểm tra đồng bộ thời gian & cửa sổ phép bay**: với nguồn telemetry ngoài (`!simulator`), nếu chênh lệch timestamp vượt `TimeSyncMaxDifferentialSeconds = 5 s` đánh dấu `NON_CONFORMING`; nếu tàu bay vẫn trên không quá thời điểm `scheduledArrival` (`AMC3 Art. 13(1)`), đánh dấu `NON_CONFORMING`.
  - Tính toán sai số vuông góc ngang (`crossTrackErrorM`) và sai số cao độ (`verticalErrorM`) so với Polyline kế hoạch bằng lựa chọn phân đoạn 3D (`Math.hypot(distanceToSegment, segVerticalError)`), đảm bảo trục leo/hạ thẳng đứng tại Vertiport thắng phân đoạn bay bằng khi có nhiễu GPS ngang nhỏ.
  - Khi kiểm tra rớt độ cao đột ngột (`motor_failure`), ưu tiên sử dụng `telemetry.verticalSpeed` (nếu có) thay vì chênh lệch cao độ theo đồng hồ thực để không phát cảnh báo giả khi tua nhanh thời gian giả lập (`timeScale > 1x`).
  - **Bộ đếm SLA & leo thang 60s**: theo dõi `excursionCount` (`OiMaxExcursionsPerFlightHour = 18`), thời lượng mỗi đợt lệch (`OiMaxDurationPerExcursionSeconds = 10 s`), tỷ lệ tuân thủ `conformanceRatePct` (`OiMinConformancePercent = 95%` khi tổng thời gian đánh giá `>= 20 s`), và leo thang từ `NON_CONFORMING` sang `CONTINGENT` kèm sự cố `conformance_timeout` nếu chưa phục hồi quá `MaxRecoverableTimeInNonconformingStateSeconds = 60 s`.
  - Chỉ gửi vi phạm không gian 4D (`geofence_violation`) sang `ConflictClientService`; các sự cố thân tàu / đường truyền C2 / Remote ID / timeout SLA (`battery_low`, `battery_critical`, `motor_failure`, `signal_weak`, `signal_lost`, `rid_emergency`, `conformance_timeout`) chuyển thẳng sang `EmergencyClientService`.
- **Phản hồi thành công**: `200 OK` - Model: `FlightConformanceVm`.

---

### 8.4.3 Nhóm Thẩm Định Khả Thi Năng Lượng & Phán Quyết Bay (Flight Feasibility)

#### `POST /api/v1/flights/{flightId}/feasibility/check`
Thực hiện thẩm định tính khả thi năng lượng vật lý trước chuyến bay bằng mô hình xác định (Deterministic Physics Model).

- **Chỉ định role**: `pilot, hub_operator, atc, admin`
- **Input (Request Body)** - Model: `FeasibilityCheckPostVm`:
  ```json
  {
    "payloadKg": 1.5,
    "distanceM": 5200.0,
    "hoverTimeS": 60.0,
    "weatherOverride": {
      "windSpeedMs": 4.5
    }
  }
  ```
- **Logic xử lý cốt lõi**:
  1. Lấy thông số kỹ thuật năng lượng của Drone qua `DroneClientService.getDroneEnergySpec`.
  2. Tính toán khoảng cách tuyến đường từ GeoJSON `plannedRoute` (nếu không cung cấp override `distanceM`).
  3. Mô hình vật lý `EnergyModelService` tính toán $E_{total} = (E_{climb} + E_{cruise} + E_{hover}) \times K_{payload} \times K_{wind}$.
  4. Đưa ra phán quyết `verdict`:
     - Tỷ lệ pin dôi dư `marginPct` > 25% $\rightarrow$ **`GO`**.
     - Tỷ lệ pin dôi dư 15% - 25% $\rightarrow$ **`MARGINAL`**.
     - Tỷ lệ pin dôi dư < 15% hoặc gió vượt ngưỡng $\rightarrow$ **`NO_GO`**.
  5. Lưu bản ghi vào bảng `feasibility_evaluations` và cập nhật `flight.feasibility_verdict`.
- **Phản hồi thành công**: `200 OK` - Model: `FeasibilityResultVm`.

---

#### `POST /api/v1/flights/{flightId}/feasibility/override`
Cấp quyền ngoại lệ bay khi kết quả thẩm định năng lượng là `MARGINAL` hoặc `NO_GO`.

- **Chỉ định role**: `atc, admin`
- **Input (Request Body)** - Model: `FeasibilityOverridePostVm`:
  ```json
  {
    "reason": "Emergency medical delivery authorized with active battery monitoring",
    "approvedBy": "atc-controller-01"
  }
  ```
- **Ràng buộc & Side-effects**:
  - Không cho phép cấp ngoại lệ khi chuyến bay đã cất cánh hoặc hoàn tất (`ACTIVE`, `COMPLETED`, `CANCELLED`, `EMERGENCY_LANDING`, `DIVERTED`).
  - Ghi nhận `flight.feasibilityOverride = "Override by {approvedBy}: {reason}"`.
  - Nếu chuyến bay đang ở trạng thái `authorizationStatus == PENDING`, **bắt buộc phải vượt qua chốt chặn kiểm tra không phận (chặn `PROHIBITED` / `CONDITIONAL` / `critical` trong cửa sổ `[scheduledDeparture, scheduledArrival]`) và kiểm tra xung đột quỹ đạo 4D** trước khi tự động chuyển sang `status = AUTHORIZED` và `authorizationStatus = APPROVED`. Nếu vi phạm, ném `400 Bad Request` (`AIRSPACE_VIOLATION` hoặc `TRAJECTORY_CONFLICT_DETECTED`) và không lưu trạng thái cấp phép.
- **Phản hồi thành công**: `200 OK` - Model: `FlightVm`.

---

#### `GET /api/v1/flights/feasibility/history` (Alias: `GET /api/v1/feasibility/history`)
Lấy danh sách lịch sử toàn bộ các lần thẩm định khả thi năng lượng có phân trang và bộ lọc.

- **Chỉ định role**: Authenticated
- **Input (Query Params)**:
  - `flightId`: Lọc theo UUID chuyến bay.
  - `droneId`: Lọc theo UUID Drone.
  - `limit`: Kích thước trang (mặc định: `20`, $\le 0$ để lấy toàn bộ).
  - `offset`: Vị trí bản ghi bắt đầu (mặc định: `0`).
- **Phản hồi thành công**: `200 OK` - Model: `FeasibilityEvaluationListVm`.

---

#### `POST /api/v1/feasibility/check` (Standalone Pre-Flight Check)
Thẩm định khả thi năng lượng độc lập trước khi khởi tạo bản ghi `Flight` (truyền `droneId`, `missionId` hoặc chuỗi `waypoints`/`distanceM`, tự động tra cứu vận tốc gió thực tế từ `weather-ais` và sinh giải trình vật lý / LLM qua `LlmReasoningClient`; lưu lịch sử với `flight_id = NULL`).

- **Chỉ định role**: Authenticated
- **Phản hồi thành công**: `200 OK` - Model: `FeasibilityResultVm`.

---

### 8.4.4 Đồng Bộ Lệnh Điều Khiển C2 Thời Gian Thực (`utm.drone.commands`)

`DroneCommandConsumer` lắng nghe các sự kiện lệnh điều khiển C2 trên Kafka để đồng bộ tức thời hành lang bay 4D (`plannedRoute`, `cruisingAltitudeM`, `status`, `conformanceStatus`) với quỹ đạo thực tế của Drone:

- **`TAKEOFF`**: Tự động kích hoạt `startFlight(id)` khi chuyến bay đang ở trạng thái `AUTHORIZED`.
- **`SET_ALTITUDE` / `CLIMB` / `DESCEND`**: Bảo toàn bất biến tuyến đường kế hoạch ATC (`plannedRoute`), đồng thời ghi nhận mức cao độ lệnh tạm thời vào `FlightConformanceService` (`recordCommandedAltitudeOverride`) để không phát cảnh báo giả `VERTICAL_ALTITUDE_BREACH` trong thời gian tách độ cao chiến thuật hoặc ACAS RA; khi nhận lệnh `RESUME` / `RTL` / `GOTO` / `LAND` / `EMERGENCY_STOP`, xóa override để khôi phục kiểm tra cao độ hành trình gốc.
- **`GOTO` có `targetHubId` (Chuyển hướng hạ cánh sang Vertiport dự phòng)**: Cập nhật `arrivalHubId`, bổ sung điểm tiếp cận và điểm chạm đất thẳng đứng `0.0m` tại tâm Hub dự phòng vào `plannedRoute`, chuyển `status = DIVERTED`.
- **`GOTO` không có `targetHubId` (Tactical Point-to-Point GOTO)**: Dựng tuyến `plannedRoute` 2 điểm từ vị trí telemetry hiện tại tới `[targetLon, targetLat, effectiveAlt]`, chuyển `status = DIVERTED` nhưng **giữ nguyên danh sách `waypoints` gốc** để lệnh `RESUME` sau đó nối lại mượt mà vào lộ trình kế hoạch ban đầu.
- **`RTL` / `RESUME` / `EMERGENCY_STOP`**: Bỏ qua các lệnh phản hồi từ chính `flight` (`source = "flight-rth" | "flight-rth-fallback" | "flight-divert"`) để tránh xử lý lặp; với lệnh C2 ngoài (ví dụ `emergency-service`), đồng bộ hành lang RTH 3D về `departureHubId` (ưu tiên `waypoints` đính kèm hoặc backtrack dọc `plannedRoute`), khôi phục hành lang `ACTIVE` từ `waypoints` gốc khi `RESUME`, hoặc kích hoạt `abortFlight` (`EMERGENCY_LANDING`) khi `EMERGENCY_STOP`.
