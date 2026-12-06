# 4. MODULE AIRSPACE (Thực thể: `AirspaceZone`)

> [← Quay lại Mục lục API](README.md) | [Quy chuẩn thiết kế chung](00-common-standards.md)

Quản lý không phận, vùng cấm bay tuyệt đối (No-Fly Zone - NFZ), vùng hạn chế (Restricted), hành lang an toàn vào bãi (Hub Corridor) và thuật toán kiểm tra Geofence 3D/4D.

---

## 4.1 Cấu Trúc Bảng Dữ Liệu (`airspace_zone`)

> **Kế thừa kiểm toán**: Kế thừa toàn bộ từ `AbstractAuditEntity` (`id`, `created_on`, `created_by`, `last_modified_on`, `last_modified_by`).

### Các Cột Nghiệp Vụ Riêng Biệt (Domain Columns)

| Tên Cột DB (PostgreSQL) | Kiểu Dữ Liệu DB | Kiểu DTO | Khóa / Ràng Buộc | Ý Nghĩa Nghiệp Vụ |
| :--- | :--- | :--- | :--- | :--- |
| `name` | `varchar(255)` | `string` | NOT NULL, **UNIQUE** | Tên định danh vùng không phận |
| `code` | `varchar(50)` | `string` | **UNIQUE**, NOT NULL | Mã định danh nghiệp vụ vùng không phận (`ASZ-XXXX`) |
| `hub_id` | `varchar(36)` | `string` | **FK** -> `hub.id`, NULLABLE | Thuộc Hub nào (NULL nếu là vùng cấm cấp quốc gia) |
| `zone_type` | `varchar(50)` | `AirspaceZoneType` | NOT NULL (DB UPPERCASE) | Phân loại vùng không phận |
| `geometry` | `jsonb` | `GeoJsonPolygonVm` | NOT NULL | Tọa độ đa giác bao quanh vùng trời (GeoJSON Polygon Object) |
| `altitude_floor` | `double precision` | `number` | NOT NULL, Default: `0.0` | Cao độ đáy hiệu lực của vùng không phận (mét theo `vertical_reference`, `< altitude_ceiling`) |
| `altitude_ceiling` | `double precision` | `number` | NOT NULL, Default: `120.0` | Trần bay tối đa cho phép (mét theo `vertical_reference`) |
| `restriction` | `varchar(30)` | `AirspaceRestriction` | NOT NULL | Mức hạn chế truy cập chuẩn EUROCAE ED-269 (suy dẫn mặc định từ `zone_type` nếu bỏ trống) |
| `reason` | `varchar(30)` | `AirspaceReason` | NOT NULL | Lý do thiết lập vùng chuẩn EUROCAE ED-269 (suy dẫn mặc định từ `zone_type` nếu bỏ trống) |
| `vertical_reference` | `varchar(10)` | `VerticalReferenceType` | NOT NULL, Default: `'AGL'` | Hệ quy chiếu cao độ (`AGL` so với mặt đất hoặc `AMSL` so với mực nước biển trung bình) |
| `authority` | `jsonb` | `AirspaceZoneAuthorityVm` | NULLABLE | Cơ quan có thẩm quyền cấp phép / thông báo (`name`, `service`, `email`, `contactName`, `siteUrl`, `phone`, `purpose`, `intervalBefore`) |
| `condition_expression` | `text` | `string` | NULLABLE, Max `10000` ký tự | Biểu thức điều kiện bay cho vùng `CONDITIONAL` (fail-closed mặc định nếu chưa xác minh điều kiện) |
| `effective_start` | `timestamptz` | `string (ISO 8601)` | NULLABLE | Thời điểm bắt đầu hiệu lực (NOTAM/vùng tạm thời; NULL = hiệu lực ngay) |
| `effective_end` | `timestamptz` | `string (ISO 8601)` | NULLABLE | Thời điểm hết hiệu lực (NULL = vô thời hạn; bắt buộc `> effective_start`) |
| `priority` | `integer` | `number` | NOT NULL, Default: `0` | Độ ưu tiên áp dụng quy tắc khi chồng lấn vùng không phận |
| `rules` | `jsonb` | `Record<string, unknown>` | NULLABLE | Quy tắc khai thác chi tiết (`maxSpeedMs`, `authorizationRequired`, `remoteIdRequired`) |
| `schedule` | `jsonb` | `Record<string, unknown>` | NULLABLE | Khung giờ hiệu lực định kỳ theo ngày/tuần |
| `status` | `varchar(50)` | `AirspaceZoneStatus` | NOT NULL, Default: `'ACTIVE'` | Trạng thái hiệu lực (DB UPPERCASE) |
| `description` | `text` | `string` | NULLABLE | Mô tả chi tiết lý do hạn chế / quy định bay |

---

## 4.2 Các Enum Định Nghĩa

```typescript
export type AirspaceZoneType =
  | "no_fly_zone"
  | "prohibited"
  | "restricted"
  | "controlled"
  | "hub_corridor"
  | "hub_zone"
  | "warning"
  | "temporary_restriction"
  | "emergency_exclusion";

export type AirspaceZoneStatus = "active" | "inactive";

export type AirspaceRestriction =
  | "prohibited"
  | "req_authorisation"
  | "conditional"
  | "no_restriction";

export type AirspaceReason =
  | "air_traffic"
  | "sensitive"
  | "privacy"
  | "population"
  | "nature"
  | "noise"
  | "foreign_territory"
  | "emergency"
  | "other";

export type VerticalReferenceType = "AGL" | "AMSL";

export type AirspaceAuthorityPurpose = "authorization" | "notification" | "information";
```

---

## 4.3 Mối Quan Hệ Liên Kết (Relationships)

- **`Hub` (N - 1)**: Hành lang tiếp cận thuộc một bãi đáp `airspace_zone.hub_id -> hub.id`.

---

## 4.4 Chi Tiết Từng Endpoint

### 4.4.1 `POST /api/v1/airspace/check`
Kiểm tra nhanh một tọa độ 3D/4D có vi phạm không phận cấm/hạn chế, vùng điều kiện hoặc trần bay tại thời điểm `checkTime` hay không (mặc định `now()` nếu bỏ trống).

- **Chỉ định role**: Authenticated
- **Input (Request Body)** - Model: `AirspaceCheckVm`:
  ```json
  {
    "lat": 10.7780,
    "lon": 106.7020,
    "alt": 85.0,
    "checkTime": "2026-10-01T08:15:00Z"
  }
  ```
- **Quy tắc đánh giá ED-269**:
  - `PROHIBITED`: vi phạm `critical` (`safe = false`).
  - `REQ_AUTHORISATION`: vi phạm `warning` (`safe = false`), yêu cầu phê duyệt của `authority`.
  - `CONDITIONAL`: cơ chế fail-closed trả về `warning` (`safe = false`) khi chưa xác minh tiêu chí `conditionExpression`.
  - `NO_RESTRICTION`: vùng thông tin/hành lang; chỉ cảnh báo khi vượt trần hoặc dưới sàn `HUB_CORRIDOR` ngoài `HUB_ZONE`.
- **Phản hồi thành công**: `200 OK` - Model: `AirspaceCheckResultVm`:
  ```json
  {
    "safe": false,
    "violations": [
      {
        "zoneId": "z1b2c3d4-e5f6-7890-abcd-ef1234567890",
        "name": "Khu vực Cấm bay Dinh Độc Lập",
        "zoneType": "no_fly_zone",
        "altitudeFloor": 0.0,
        "altitudeCeiling": 120.0,
        "source": "local",
        "severity": "critical",
        "reason": "Point falls inside strictly forbidden airspace",
        "restriction": "prohibited",
        "zoneReason": "sensitive",
        "verticalReference": "AGL"
      }
    ]
  }
  ```
- **Phản hồi lỗi**: `400 Bad Request`.

---

### 4.4.2 `POST /api/v1/airspace/check-path`
Kiểm tra toàn bộ chuỗi tọa độ mốc bay (LineString trajectory) trong khoảng thời gian 4D `[windowStart, windowEnd]` (tùy chọn; mặc định kiểm tra tại `now()`) bằng cách lấy mẫu các điểm theo cự ly `spacingM` và kiểm tra cắt đoạn trực tiếp để phát hiện giao cắt với vùng cấm/hạn chế/điều kiện có thời gian hiệu lực chồng lấn.

- **Chỉ định role**: Authenticated
- **Input (Request Body)** - Model: `AirspaceCheckPathVm`:
  ```json
  {
    "points": [
      { "lat": 10.770, "lon": 106.700, "alt": 60.0 },
      { "lat": 10.780, "lon": 106.710, "alt": 80.0 }
    ],
    "spacingM": 200.0,
    "windowStart": "2026-10-01T08:00:00Z",
    "windowEnd": "2026-10-01T08:45:00Z"
  }
  ```
- **Phản hồi thành công**: `200 OK` - Model: `AirspaceCheckPathResultVm`:
  ```json
  {
    "safe": false,
    "violations": [
      {
        "zoneId": "z1b2c3d4-e5f6-7890-abcd-ef1234567890",
        "name": "Khu vực Cấm bay Dinh Độc Lập",
        "zoneType": "no_fly_zone",
        "altitudeFloor": 0.0,
        "altitudeCeiling": 120.0,
        "source": "local",
        "severity": "critical",
        "conflictPoint": {
          "lat": 10.775,
          "lon": 106.705,
          "alt": 70.0
        },
        "segmentIndex": 0,
        "distanceFromStartM": 450.0,
        "reason": "Trajectory intersects strictly forbidden airspace 'Khu vực Cấm bay Dinh Độc Lập'",
        "restriction": "prohibited",
        "zoneReason": "sensitive",
        "verticalReference": "AGL"
      }
    ]
  }
  ```
- **Phản hồi lỗi**: `400 Bad Request` (nếu tọa độ sai hoặc `windowStart >= windowEnd`).

---

### 4.4.3 `GET /api/v1/airspace/zones`
Lấy danh sách các vùng không phận có phân trang và bộ lọc.

- **Chỉ định role**: Authenticated
- **Input (Query Params)**: `?hubId=h1b2c3d4-e5f6-7890-abcd-ef1234567890&zoneType=no_fly_zone&status=active&restriction=prohibited&reason=sensitive&limit=20&offset=0`
- **Phản hồi thành công**: `200 OK` - Model: `AirspaceZoneListVm`:
  ```json
  {
    "items": [
      {
        "id": "z1b2c3d4-e5f6-7890-abcd-ef1234567890",
        "code": "ASZ-A1B2",
        "hubId": null,
        "name": "Khu vực Cấm bay Dinh Độc Lập",
        "zoneType": "no_fly_zone",
        "restriction": "prohibited",
        "reason": "sensitive",
        "verticalReference": "AGL",
        "altitudeCeiling": 120.0,
        "geometry": {
          "type": "Polygon",
          "coordinates": [
            [
              [106.69, 10.77],
              [106.70, 10.77],
              [106.70, 10.78],
              [106.69, 10.78],
              [106.69, 10.77]
            ]
          ]
        },
        "status": "active",
        "description": "Vùng bảo vệ an ninh trọng yếu",
        "createdOn": "2026-10-10T08:00:00Z",
        "createdBy": "admin",
        "lastModifiedOn": "2026-10-10T08:30:00Z",
        "lastModifiedBy": "admin"
      }
    ],
    "total": 1
  }
  ```

---

### 4.4.4 `GET /api/v1/airspace/zones/{id}`
Lấy chi tiết cấu hình và đa giác không gian của một vùng không phận theo UUID hoặc mã định danh nghiệp vụ (`code`, vd: `ASZ-A1B2`).

- **Chỉ định role**: Authenticated
- **Input (Path Params)**: `id` (UUID hoặc `code`)
- **Phản hồi thành công**: `200 OK` - Model: `AirspaceZoneVm`:
  ```json
  {
    "id": "z1b2c3d4-e5f6-7890-abcd-ef1234567890",
    "code": "ASZ-A1B2",
    "hubId": null,
    "name": "Khu vực Cấm bay Dinh Độc Lập",
    "zoneType": "no_fly_zone",
    "restriction": "prohibited",
    "reason": "sensitive",
    "verticalReference": "AGL",
    "altitudeCeiling": 120.0,
    "authority": {
      "name": "Bộ Tư lệnh Quân khu / Bộ CHQS TP.HCM",
      "service": "Airspace Operations Control",
      "purpose": "authorization"
    },
    "geometry": {
      "type": "Polygon",
      "coordinates": [
        [
          [106.69, 10.77],
          [106.70, 10.77],
          [106.70, 10.78],
          [106.69, 10.78],
          [106.69, 10.77]
        ]
      ]
    },
    "status": "active",
    "description": "Vùng bảo vệ an ninh trọng yếu",
    "createdOn": "2026-10-10T08:00:00Z",
    "createdBy": "admin",
    "lastModifiedOn": "2026-10-10T08:30:00Z",
    "lastModifiedBy": "admin"
  }
  ```
- **Phản hồi lỗi**: `404 Not Found`.

---

### 4.4.5 `POST /api/v1/airspace/zones`
Tạo mới vùng không phận (Vùng cấm, vùng hạn chế, hành lang bay).

- **Chỉ định role**: `admin, atc`
- **Input (Request Body)** - Model: `AirspaceZonePostVm`:
  ```json
  {
    "name": "Khu vực Cấm bay Dinh Độc Lập",
    "code": "ASZ-A1B2",
    "hubId": null,
    "zoneType": "no_fly_zone",
    "restriction": "prohibited",
    "reason": "sensitive",
    "verticalReference": "AGL",
    "altitudeCeiling": 120.0,
    "authority": {
      "name": "Bộ Tư lệnh Quân khu / Bộ CHQS TP.HCM",
      "service": "Airspace Operations Control",
      "purpose": "authorization"
    },
    "geometry": {
      "type": "Polygon",
      "coordinates": [
        [
          [106.69, 10.77],
          [106.70, 10.77],
          [106.70, 10.78],
          [106.69, 10.78],
          [106.69, 10.77]
        ]
      ]
    },
    "status": "active",
    "description": "Vùng bảo vệ an ninh trọng yếu"
  }
  ```
  *(Lưu ý: `code` là tùy chọn; nếu để trống hoặc null, hệ thống sẽ tự động sinh mã ngẫu nhiên duy nhất theo mẫu `ASZ-XXXX` qua `BusinessCodeGenerator`. Các trường ED-269 `restriction`, `reason`, `verticalReference` là tùy chọn: nếu bỏ trống, hệ thống tự suy dẫn từ `zoneType` và mặc định `verticalReference = "AGL"`.)*
- **Logic xử lý cốt lõi**:
  1. Validate tính hợp lệ của GeoJSON Polygon (kiểu `Polygon`, vòng khép kín tối thiểu 4 điểm, tọa độ đầu trùng tọa độ cuối), `altitudeFloor < altitudeCeiling`, `effectiveStart < effectiveEnd` và `conditionExpression.length() <= 10000`.
  2. Kiểm tra tính duy nhất của tên vùng không phận `name`. Nếu trùng $\rightarrow$ Trả về `409 Conflict`.
  3. Xử lý mã vùng không phận: Nếu truyền vào thì chuẩn hóa và kiểm tra trùng lặp (`AIRSPACE_ZONE_CODE_ALREADY_EXISTED`); nếu không truyền, tự động sinh mã ngẫu nhiên duy nhất định dạng `ASZ-XXXX`.
  4. Nếu có truyền `hubId`: Kiểm tra sự tồn tại của Hub qua `hub-service`. Nếu không tìm thấy $\rightarrow$ Trả về `404 Not Found`.
  5. Suy dẫn `restriction`, `reason`, `verticalReference` mặc định nếu bỏ trống và khởi tạo bản ghi với `status = 'active'`.
- **Phản hồi thành công**: `201 Created` - Model: `AirspaceZoneVm`.
- **Phản hồi lỗi**: `400 Bad Request`, `404 Not Found`, `409 Conflict`.

---

### 4.4.6 `PUT /api/v1/airspace/zones/{id}`
Cập nhật thông số trần bay, phân loại ED-269 (`restriction`, `reason`, `verticalReference`, `authority`, `conditionExpression`), đa giác tọa độ, thông tin mô tả hoặc trạng thái vùng không phận.

- **Chỉ định role**: `admin, atc`
- **Input (Path Params)**: `id` (UUID)
- **Input (Request Body)** - Model: `AirspaceZonePutVm`:
  ```json
  {
    "name": "Khu vực Cấm bay Dinh Độc Lập (Mở rộng)",
    "hubId": null,
    "zoneType": "no_fly_zone",
    "restriction": "prohibited",
    "reason": "sensitive",
    "verticalReference": "AGL",
    "altitudeCeiling": 150.0,
    "geometry": {
      "type": "Polygon",
      "coordinates": [
        [
          [106.68, 10.76],
          [106.71, 10.76],
          [106.71, 10.79],
          [106.68, 10.79],
          [106.68, 10.76]
        ]
      ]
    },
    "status": "active",
    "description": "Mở rộng bán kính bảo vệ an ninh"
  }
  ```
- **Logic xử lý cốt lõi**:
  1. Kiểm tra bản ghi tồn tại theo `id`. Nếu không thấy $\rightarrow$ Trả về `404 Not Found`.
  2. Nếu cập nhật `name`: Kiểm tra tên không trùng với các vùng khác. Nếu trùng $\rightarrow$ Trả về `409 Conflict`.
  3. Nếu cập nhật `hubId`: Kiểm tra tồn tại qua `hub-service`. Nếu không thấy $\rightarrow$ Trả về `404 Not Found`.
  4. Nếu cập nhật `geometry`: Validate tính hợp lệ của đa giác Polygon.
  5. Cập nhật và lưu bản ghi.
- **Phản hồi thành công**: `200 OK` - Model: `AirspaceZoneVm`.
- **Phản hồi lỗi**: `400 Bad Request`, `404 Not Found`, `409 Conflict`.

---

### 4.4.7 `DELETE /api/v1/airspace/zones/{id}`
Vô hiệu hóa (Soft-delete) vùng không phận bằng cách chuyển `status` sang `inactive`.

- **Chỉ định role**: `admin`
- **Input (Path Params)**: `id` (UUID)
- **Logic xử lý cốt lõi**:
  1. Kiểm tra bản ghi tồn tại theo `id`. Nếu không thấy $\rightarrow$ Trả về `404 Not Found`.
  2. Chuyển `status` thành `inactive` và lưu DB.
- **Phản hồi thành công**: `200 OK` (`{"message": "Airspace zone deactivated successfully"}`).
- **Phản hồi lỗi**: `404 Not Found`.
