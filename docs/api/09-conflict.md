# 09. MODULE CONFLICTS (Thực thể: `Conflict`, `ConflictSnapshot`)

> [← Quay lại Mục lục API](README.md) | [Quy chuẩn thiết kế chung](00-common-standards.md)

Phát hiện, cảnh báo thời gian thực và tự động tính toán phương án giải tỏa xung đột va chạm không gian 4D (Spatial-Temporal Deconfliction) giữa các drone hoặc giữa drone với không phận cấm.

---

## 9.1 Cấu Trúc Bảng Dữ Liệu

### Bảng `conflict`
> **Kế thừa kiểm toán**: Kế thừa toàn bộ từ `AbstractAuditEntity` (`id`, `created_on`, `created_by`, `last_modified_on`, `last_modified_by`).

| Tên Cột DB (PostgreSQL) | Kiểu Dữ Liệu DB | Kiểu DTO | Khóa / Ràng Buộc | Ý Nghĩa Nghiệp Vụ |
| :--- | :--- | :--- | :--- | :--- |
| `id` | `varchar(36)` | `string` | **PK**, NOT NULL | UUID định danh bản ghi xung đột |
| `conflict_type` | `varchar(50)` | `ConflictType` | NOT NULL, Default: `'SEPARATION_MINIMUM'` | Phân loại xung đột không gian (DB UPPERCASE) |
| `severity` | `varchar(20)` | `ConflictSeverity` | NOT NULL, Default: `'MEDIUM'` | Mức độ nghiêm trọng của nguy cơ va chạm (DB UPPERCASE) |
| `status` | `varchar(50)` | `ConflictStatus` | NOT NULL, Default: `'DETECTED'` | Trạng thái vòng đời xử lý xung đột (DB UPPERCASE) |
| `primary_flight_id` | `varchar(36)` | `string` | NOT NULL | Chuyến bay thứ nhất (Chủ thể) |
| `secondary_flight_id` | `varchar(36)` | `string` | NULLABLE | Chuyến bay thứ hai (đối tượng có nguy cơ va chạm) |
| `hub_id` | `varchar(36)` | `string` | NULLABLE | Trạm trung chuyển (Hub) liên quan gần nhất |
| `detected_at` | `timestamptz` | `string (ISO 8601)` | NOT NULL | Thời điểm phát hiện xung đột |
| `detection_method` | `varchar(50)` | `string` | NULLABLE | Cơ chế phát hiện (`automated_telemetry`, `airspace_geofence_check`, `automated_conformance`) |
| `location_lat` | `double precision` | `number` | NULLABLE | Vĩ độ tâm xung đột |
| `location_lon` | `double precision` | `number` | NULLABLE | Kinh độ tâm xung đột |
| `altitude` | `double precision` | `number` | NULLABLE | Cao độ trung bình tại điểm xung đột (mét) |
| `separation_distance` | `double precision` | `number` | NULLABLE | Khoảng cách ngang tức thời giữa 2 drone (mét) |
| `min_separation_distance` | `double precision` | `number` | NULLABLE | Khoảng cách ngang tối thiểu ghi nhận được (mét) |
| `vertical_separation` | `double precision` | `number` | NULLABLE | Khoảng cách đứng (cao độ) giữa 2 drone (mét) |
| `max_severity` | `varchar(20)` | `ConflictSeverity` | NULLABLE | Mức độ nghiêm trọng cao nhất từng đạt tới |
| `time_to_conflict_sec` | `integer` | `number` | NULLABLE | Thời gian ước tính tới điểm tiếp cận gần nhất (TCPA, giây) |
| `description` | `text` | `string` | NULLABLE | Mô tả chi tiết nguyên nhân vi phạm/xung đột |
| `resolution_strategy` | `varchar(50)` | `ResolutionStrategy` | NULLABLE | Chiến lược giải tỏa xung đột được chọn (DB UPPERCASE) |
| `resolution_actions` | `jsonb` | `Record<string, unknown>` | NULLABLE | Chỉ thị điều hành JSONB chi tiết (đổi độ cao, tốc độ, đổi hướng) |
| `data` | `jsonb` | `Record<string, unknown>` | NULLABLE | Siêu dữ liệu hình học 4D bổ sung (vận tốc leo/hạ `verticalSpeed`, dự báo CPA 4D) |
| `encounter_geometry` | `varchar(40)` | `EncounterGeometry` | NULLABLE | Phân loại hình học tiếp cận theo SERA.3210 (`HEAD_ON`, `CONVERGING`, `OVERTAKING`, `AIRSPACE_OR_SINGLE`, `UNKNOWN`) |
| `give_way_flight_id` | `varchar(36)` | `string` | NULLABLE | Chuyến bay phải nhường quyền ưu tiên (give-way) theo SERA.3210 |
| `right_of_way_rule` | `varchar(64)` | `string` | NULLABLE | Mã quy tắc quyền ưu tiên SERA.3210 / EU 2021/664 Art. 11 áp dụng |
| `sum_horizontal_padding_m` | `double precision` | `number` | NULLABLE | Biên mở rộng bất định vị trí ngang SUM theo RTCA DO-365B ($1.5 \times \sigma_h$, mét) |
| `sum_vertical_padding_m` | `double precision` | `number` | NULLABLE | Biên mở rộng bất định độ cao SUM theo RTCA DO-365B ($0.75 \times \sigma_v$, mét) |
| `daa_persistence_count` | `integer` | `number` | NULLABLE | Số mẫu vi phạm M-trong-N khung hình trượt xác nhận cảnh báo sớm |
| `resolved_at` | `timestamptz` | `string (ISO 8601)` | NULLABLE | Thời điểm giải quyết xong |
| `resolved_by` | `varchar(100)` | `string` | NULLABLE | Người xử lý hoặc hệ thống AI tự động giải quyết |
| `version` | `bigint` | — | NOT NULL, Default: `0` | Optimistic Locking (`@Version`) |

---

### Bảng `conflict_snapshot` (Hộp đen chụp ảnh xung đột)
> **Kế thừa kiểm toán**: Kế thừa toàn bộ từ `AbstractAuditEntity` (`id`, `created_on`, `created_by`, `last_modified_on`, `last_modified_by`). Lưu lại vết khoảng cách va chạm và tọa độ 2 drone qua từng chu kỳ phục vụ mô phỏng 3D và điều tra an toàn.

| Tên Cột DB (PostgreSQL) | Kiểu Dữ Liệu DB | Kiểu DTO | Khóa / Ràng Buộc | Ý Nghĩa Nghiệp Vụ |
| :--- | :--- | :--- | :--- | :--- |
| `id` | `varchar(36)` | `string` | **PK**, NOT NULL | UUID định danh bản ghi snapshot |
| `conflict_id` | `varchar(36)` | `string` | **FK** -> `conflict.id`, NOT NULL | Mã liên kết xung đột cha |
| `recorded_at` | `timestamptz` | `string (ISO 8601)` | NOT NULL | Thời điểm chụp dữ liệu snapshot |
| `primary_lat` | `double precision` | `number` | NULLABLE | Vĩ độ tức thời máy bay chính |
| `primary_lon` | `double precision` | `number` | NULLABLE | Kinh độ tức thời máy bay chính |
| `primary_alt` | `double precision` | `number` | NULLABLE | Cao độ tức thời máy bay chính (mét) |
| `secondary_lat` | `double precision` | `number` | NULLABLE | Vĩ độ tức thời máy bay phụ |
| `secondary_lon` | `double precision` | `number` | NULLABLE | Kinh độ tức thời máy bay phụ |
| `secondary_alt` | `double precision` | `number` | NULLABLE | Cao độ tức thời máy bay phụ (mét) |
| `separation_distance` | `double precision` | `number` | NULLABLE | Khoảng cách ngang tức thời (mét) |
| `vertical_separation` | `double precision` | `number` | NULLABLE | Khoảng cách đứng tức thời (mét) |
| `time_to_conflict_sec` | `integer` | `number` | NULLABLE | Thời gian ước tính tới va chạm tại snapshot (giây) |
| `severity` | `varchar(20)` | `ConflictSeverity` | NULLABLE | Mức độ nghiêm trọng tại thời điểm snapshot |

---

## 9.2 Các Enum Định Nghĩa

```typescript
export type ConflictType =
  | "loss_of_separation"   // Mất khoảng cách an toàn tối thiểu giữa 2 máy bay
  | "geofence_violation"   // Vi phạm hàng rào địa lý hành lang bay
  | "airspace_breach"      // Xâm phạm không phận cấm / hạn chế
  | "terrain_proximity"    // Nguy cơ va chạm địa hình bề mặt
  | "separation_minimum"   // Cận kề ngưỡng phân cách tối thiểu
  | "head_on"              // Hai máy bay bay đối đầu trực diện
  | "convergence";         // Hai quỹ đạo giao cắt đồng quy

export type ConflictSeverity =
  | "emergency"            // Cực kỳ khẩn cấp, nguy cơ va chạm tức thì
  | "critical"             // Nguy hiểm cấp bách
  | "high"                 // Mức độ cao
  | "warning"              // Cảnh báo sớm
  | "medium"               // Trung bình
  | "low";                 // Thấp

export type ConflictStatus =
  | "detected"             // Mới phát hiện tự động
  | "notified"             // Đã gửi thông báo cảnh báo tới các bên
  | "acknowledged"         // ATC hoặc điều hành viên đã tiếp nhận
  | "resolving"            // Đang trong tiến trình thực thi tránh va chạm
  | "resolved"             // Đã giải tỏa xung đột an toàn
  | "dismissed";           // Bỏ qua hoặc báo động giả

export type ResolutionStrategy =
  | "hover"                // Treo tại chỗ chờ máy bay kia vượt qua
  | "reroute"              // Đổi hướng bay lệch góc an toàn
  | "divert_altitude"      // Chuyển hướng kết hợp đổi độ cao
  | "return_to_base"       // Quay đầu về căn cứ / hub xuất phát
  | "speed_adjustment"     // Điều chỉnh giảm tốc để nhường quyền ưu tiên
  | "altitude_change"      // Nâng hoặc hạ trần bay
  | "hold"                 // Chờ trong khu vực bay chờ
  | "auto_cleared";        // Hệ thống tự động giải tỏa khi tách xa an toàn

export type EncounterGeometry =
  | "head_on"              // Đối đầu trực diện (SERA.3210(c)(1) — cả hai lượn phải)
  | "converging"           // Giao cắt đồng quy (SERA.3210(c)(2) — tàu bên trái nhường)
  | "overtaking"           // Bắt kịp từ phía sau (SERA.3210(c)(3) — tàu vượt nhường)
  | "airspace_or_single"   // Xung đột đơn tàu với không phận / Geofence
  | "unknown";             // Chưa xác định hình học
```

---

## 9.3 Mối Quan Hệ Liên Kết (Relationships)

- **`Flight` (N - 1)**: Liên kết với chuyến bay chủ thể `conflict.primary_flight_id -> flight.id` và chuyến bay thứ hai `conflict.secondary_flight_id -> flight.id`.
- **`ConflictSnapshot` (1 - N)**: Một bản ghi xung đột ghi nhận nhiều snapshot tọa độ theo thời gian (`conflict_snapshot.conflict_id -> conflict.id`).
- **`Alert`**: Khi phát hiện xung đột mới mức `HIGH`/`CRITICAL` hoặc xâm phạm không phận cấm (`AIRSPACE_BREACH`), hệ thống tự động kích hoạt cảnh báo tới `alert` service.
- **Quy tắc nhường đường & chống trễ cảnh báo (SERA.3210 & RTCA DO-365B)**:
  - Thứ bậc quyền ưu tiên: Tàu bay có người lái (`MANNED_AIRCRAFT`) > Tác vụ đặc biệt/khẩn cấp (`specialOperation` / `emergency`) > Độ ưu tiên chuyến bay (`priority`) > Hình học `SERA.3210(c)` (`OVERTAKING`: tàu vượt nhường; `CONVERGING`: tàu thấy đối phương bên phải phải nhường; `HEAD_ON`: lượn phải).
  - Bồi hoàn bất định cảm biến **SUM** (`1.5 * sigma_h` ngang, `0.75 * sigma_v` đứng), bộ lọc **M-trong-N** (`2/4` khung hình cho dự báo sớm tầm xa; bỏ qua độ trễ đối với NMAC/ACAS RA hoặc mất phân cách trực tiếp) và giữ ổn định trễ chống rung (**hysteresis** `5s`).
  - `GET /api/v1/conflicts/{id}/advice` trả về thêm `encounterGeometry`, `giveWayFlightId`, `rightOfWayRule` và `recommendedActions.targetFlightId` trỏ đúng vào chuyến bay có nghĩa vụ nhường đường.

---

## 9.4 Chi Tiết Từng Endpoint

### 9.4.1 `GET /api/v1/conflicts`
Lấy danh sách các xung đột không gian có bộ lọc và sắp xếp theo thời gian phát hiện mới nhất.

- **Chỉ định role**: `admin, atc, hub_operator, pilot`
- **Input (Query Params)**:
  - `status` (`string`, tùy chọn): Lọc theo trạng thái (`detected`, `notified`, `acknowledged`, `resolving`, `resolved`, `dismissed`)
  - `severity` (`string`, tùy chọn): Lọc theo mức độ (`emergency`, `critical`, `high`, `warning`, `medium`, `low`)
  - `flightId` (`string`, tùy chọn): Lọc theo chuyến bay chính hoặc phụ
- **Phản hồi thành công**: `200 OK` - Danh sách `List<ConflictVm>`.

---

### 9.4.2 `GET /api/v1/conflicts/active`
Lấy danh sách các xung đột đang hoạt động (`detected`, `notified`, `acknowledged`, `resolving`), ưu tiên theo thứ tự độ nghiêm trọng từ cao xuống thấp (`EMERGENCY` -> `CRITICAL` -> `HIGH` -> `WARNING` -> `MEDIUM` -> `LOW`).

- **Chỉ định role**: `admin, atc, hub_operator, pilot`
- **Phản hồi thành công**: `200 OK` - Danh sách `List<ConflictVm>`.

---

### 9.4.3 `GET /api/v1/conflicts/{id}`
Lấy chi tiết tính toán hình học 4D, khoảng cách phân cách và phương án giải tỏa xung đột.

- **Chỉ định role**: `admin, atc, hub_operator, pilot`
- **Phản hồi thành công**: `200 OK` - Model: `ConflictVm`.
- **Lỗi thường gặp**: `404 Not Found` nếu không tìm thấy conflict ID.

---

### 9.4.4 `POST /api/v1/conflicts`
Ghi nhận hoặc cập nhật xung đột không gian (thường được gọi bởi `flight` service khi vi phạm 4D corridor hoặc telemetry engine).

- **Chỉ định role**: `admin, atc, hub_operator, pilot`
- **Input (Request Body)**: `ConflictPostVm`
  ```json
  {
    "primaryFlightId": "550e8400-e29b-41d4-a716-446655440001",
    "secondaryFlightId": "550e8400-e29b-41d4-a716-446655440002",
    "conflictType": "loss_of_separation",
    "severity": "critical",
    "hubId": "a1b2c3d4-e5f6-7890-abcd-ef1234567890",
    "locationLat": 10.7780,
    "locationLon": 106.7020,
    "altitude": 85.2,
    "separationDistance": 25.4,
    "verticalSeparation": 12.0,
    "timeToConflictSec": 35,
    "description": "Loss of separation: distance 25.4m below 150m threshold"
  }
  ```
- **Logic xử lý cốt lõi**:
  1. Kiểm tra xem chuyến bay chính đã có xung đột nào đang ở trạng thái active cùng loại (`conflictType`) hay chưa.
  2. Nếu đã tồn tại: Cập nhật vị trí, khoảng cách phân cách mới nhất và lưu DB.
  3. Nếu chưa tồn tại: Tạo mới bản ghi xung đột với trạng thái mặc định `DETECTED`, `detectedAt = now()`.
- **Phản hồi thành công**: `201 Created` - Model: `ConflictVm`.

---

### 9.4.5 `POST /api/v1/conflicts/{id}/acknowledge`
ATC hoặc điều hành viên tiếp nhận xử lý xung đột.

- **Chỉ định role**: `atc, admin, hub_operator`
- **Logic xử lý cốt lõi**:
  1. Nếu trạng thái đang là `DETECTED` hoặc `NOTIFIED` $\rightarrow$ Chuyển thành `ACKNOWLEDGED`.
  2. Lưu bản ghi và trả về dữ liệu mới nhất.
- **Phản hồi thành công**: `200 OK` - Model: `ConflictVm`.

---

### 9.4.6 `POST /api/v1/conflicts/{id}/resolve`
Áp dụng phương án giải tỏa xung đột và đánh dấu trạng thái `RESOLVED`.

- **Chỉ định role**: `admin, atc, hub_operator`
- **Input (Request Body)**: `ConflictResolvePostVm`
  ```json
  {
    "strategy": "altitude_change",
    "actions": {
      "targetAltitudeM": 120.0,
      "command": "CLIMB",
      "notes": "ATC command: Flight 1 climb to 120m to clear Flight 2 crossing at 90m"
    }
  }
  ```
- **Logic xử lý cốt lõi**:
  1. Cập nhật `status = 'RESOLVED'`, lưu `resolutionStrategy = resolveVm.strategy()`, `resolution_actions`, `resolvedAt = now()` và `resolvedBy = current_user`.
  2. Đăng ký cửa sổ ân hạn chống lặp (`registerResolutionGraceWindow`) cho cặp chuyến bay để tránh phát sinh lại xung đột ngay trong lúc tàu đang cơ động né tránh.
  3. Phát lệnh C2 khép kín (`SET_ALTITUDE`, `HOVER`, `GOTO`, `RTL`) tới Drone chủ thể và tự động lên lịch lệnh thu hồi Clear of Conflict (`RESUME`) sau thời gian tách an toàn đối với các chiến lược tạm thời (`hold`/`hover`, `reroute`, `altitude_change`/`divert_altitude`), đồng thời tự động đóng các `Alert` và `EmergencyIncident` liên kết.
- **Phản hồi thành công**: `200 OK` - Model: `ConflictVm`.

---

### 9.4.7 `POST /api/v1/conflicts/evaluate`
Kích hoạt chu kỳ quét phát hiện xung đột không gian tức thời trên toàn bộ các chuyến bay đang bay (`ACTIVE`) (cùng cơ chế với luồng viễn trắc thời gian thực `evaluateLiveTelemetry`).

- **Chỉ định role**: `admin, atc, hub_operator`
- **Logic xử lý cốt lõi**:
  1. Truy vấn danh sách chuyến bay đang bay (`FlightBriefVm`) từ `flight` service và lấy telemetry mới nhất.
  2. Kiểm tra xâm phạm không phận cấm qua `airspace` service (`POST /api/v1/airspace/check`).
  3. Phân tích ma trận cặp chuyến bay: phân biệt **dự báo hội tụ 4D** (`Predicted 4D convergence` khi `150m <= distHoriz < 1000m`, `TCPA <= 90s`, `DCPA < 150m`) và **mất phân cách thực tế** (`Loss of separation` khi `distHoriz < 150m` và `distVert < 30m`).
  4. **ACAS sXu Last-Resort Auto-Avoidance**: Khi cặp tàu bay tiến sát ngưỡng nguy cấp (`TCPA <= 18s`, `DCPA < 50m`, `projectedVertDist < 15m`, `distHoriz < 500m`) mà chưa được giải tỏa, `conflict` tự động chuyển trạng thái `RESOLVING` (`resolvedBy = 'ACAS_AUTO'`) và phát đồng thời hai lệnh `SET_ALTITUDE` ưu tiên `P0` ngược chiều (một tàu leo lên `<= 145m`, tàu kia hạ xuống `>= 35m`, tạo đệm đứng `>= 40–60m`) thay vì đứng treo `HOVER` giữa giao lộ.
  5. **Ủy quyền ghi hộp đen NMAC**: Chỉ khi hai tàu thực sự vi phạm vùng NMAC vật lý (`distHoriz < 50m` và `distVert < 15m`), `conflict` mới gửi báo cáo kiểm toán sang `emergency` (`delegatedFromConflict: true`, `conflictId`, `executedAction`) để ghi hộp đen 10Hz mà không cho phép `emergency` phát chồng lệnh `HOVER` hay nhân đôi Alert.
  6. **Clear of Conflict (CoC)**: Khi hai tàu đã vượt qua điểm cắt và tách ngang an toàn (`distHoriz > 200m` và `tcpa <= 0 || dcpa >= 150m`), hệ thống tự động chuyển `status = 'RESOLVED'`, phát lệnh `RESUME` cho cả hai tàu trở về độ cao hành trình gốc, và tự động đóng các `Alert` cùng `EmergencyIncident` liên kết.
- **Phản hồi thành công**: `200 OK` - Model: `ConflictScanResultVm` (thống kê số chuyến bay, số cặp kiểm tra, số xung đột phát hiện mới, cập nhật, tự động giải quyết).

---

### 9.4.8 `GET /api/v1/conflicts/{conflictId}/snapshots`
Truy vấn toàn bộ các ảnh chụp vết không gian (snapshots) ghi nhận trong suốt vòng đời xung đột phục vụ vẽ biểu đồ và playback 3D.

- **Chỉ định role**: `admin, atc, hub_operator, pilot`
- **Phản hồi thành công**: `200 OK` - Danh sách `List<ConflictSnapshotVm>`.
- **Lỗi thường gặp**: `404 Not Found` nếu conflict ID không tồn tại.

---

### 9.4.9 `POST /api/v1/conflicts/check-trajectory`
Kiểm tra xung đột quỹ đạo chiến lược 4D (`Volume4D`) trước cấp phép/cất cánh dựa trên thể tích khai thác (`Flight Geography + Contingency Volume`) và phân xử thứ tự ưu tiên (`ASTM F3548-21` & `EU 2021/664` Art. 10(8)-(9)).

- **Chỉ định role**: `admin, atc, hub_operator, pilot`
- **Input (Request Body)** - Model: `StrategicTrajectoryCheckPostVm`:
  - `waypoints`: Danh sách `StrategicTrajectoryPointVm` (`lat`, `lon`, `alt`).
  - `scheduledDeparture`, `scheduledArrival`, `speedMps`, `excludeFlightId`.
  - `corridorRadiusM`, `altitudeBufferM`: Thể tích Flight Geography của chuyến bay cần kiểm tra (mặc định `15.0 m` ngang / `10.0 m` cao).
  - `contingencyLateralBufferM`, `contingencyVerticalBufferM`: Đệm thể tích Contingency (mặc định `max(15.0, corridorRadiusM * 0.5)` và `max(5.0, altitudeBufferM * 0.5)`).
  - `priority` (`0..100`), `specialOperation` (`boolean`), `submittedAt` (`timestamptz`): Tham số phân xử ưu tiên (`specialOperation = true` ép ưu tiên tối thiểu `100`).
- **Logic phân xử `Volume4D` & Priority**:
  1. Tính bán kính bao thể tích khai thác tổng cho mỗi chuyến bay (`r = corridorRadiusM + contingencyLateralBufferM`, `v = altitudeBufferM + contingencyVerticalBufferM`) và ngưỡng cắt hiệu dụng `Math.max(baseThreshold, r1 + r2)` / `Math.max(baseVert, v1 + v2)`.
  2. Nếu hai `Volume4D` giao nhau trong cửa sổ thời gian trùng lắp:
     - `candidatePriority > otherPriority` $\rightarrow$ đánh dấu `blocking = false`, `arbitration = "PREEMPTS_LOWER_PRIORITY"`, ghi nhận vào `preemptedFlightIds` (chuyến bay ưu tiên cao hơn được phép thông qua theo `EU 2021/664` Art. 10(8)).
     - `candidatePriority <= otherPriority` $\rightarrow$ đánh dấu `blocking = true` (`BLOCKED_BY_HIGHER_PRIORITY` hoặc `BLOCKED_FCFS` theo nguyên tắc đến trước phục vụ trước).
  3. Khi bị chặn (`clear = false`), trả kèm gợi ý thay thế (`suggestedDepartureDelaySec = 180`, `suggestedAltitudeOffsetM`).
- **Phản hồi thành công**: `200 OK` - Model: `StrategicTrajectoryCheckResultVm` (`clear`, `evaluatedFlightsCount`, `conflicts`, `preemptedFlightIds`, `suggestedDepartureDelaySec`, `suggestedAltitudeOffsetM`, `recommendation`).
