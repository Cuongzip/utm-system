# 03. MODULE HUBS (Thực thể: `Hub`)

> [← Quay lại Mục lục API](README.md) | [Quy chuẩn thiết kế chung](00-common-standards.md)

Quản lý các trạm cất/hạ cánh, Vertiports, sân đỗ trên mái nhà và bãi đáp drone cố định. Định nghĩa tọa độ GPS tâm trạm, cao độ trắc địa (MSL), bán kính vùng đệm bảo vệ an toàn xung quanh trạm và kiểm soát năng lực tiếp nhận phương tiện.

---

## 3.1 Cấu Trúc Bảng Dữ Liệu (`hub`)

> **Kế thừa kiểm toán**: Kế thừa toàn bộ từ `AbstractAuditEntity` (`id`, `created_on`, `created_by`, `last_modified_on`, `last_modified_by`).

### Các Cột Nghiệp Vụ Riêng Biệt (Domain Columns)

| Tên Cột DB (PostgreSQL)   | Kiểu Dữ Liệu DB    | Kiểu DTO    | Khóa / Ràng Buộc              | Ý Nghĩa Nghiệp Vụ                                                      |
| :------------------------ | :----------------- | :---------- | :---------------------------- | :--------------------------------------------------------------------- |
| `code`                    | `varchar(50)`      | `string`    | NOT NULL, **UNIQUE**          | Mã định danh trạm (vd: `HUB-SGN-01`, tự sinh nếu để trống)             |
| `name`                    | `varchar(255)`     | `string`    | NOT NULL                      | Tên hiển thị của Hub / Vertiport                                       |
| `latitude`                | `double precision` | `number`    | NOT NULL                      | Vĩ độ GPS WGS84 (-90 đến 90)                                           |
| `longitude`               | `double precision` | `number`    | NOT NULL                      | Kinh độ GPS WGS84 (-180 đến 180)                                       |
| `altitude_msl`            | `double precision` | `number`    | NOT NULL                      | Độ cao trắc địa so với mực nước biển trung bình (mét, cho phép giá trị âm dưới mực nước biển) |
| `airspace_radius`         | `double precision` | `number`    | NOT NULL                      | Bán kính vùng đệm bảo vệ an toàn của trạm (mét)                        |
| `max_simultaneous_drones` | `integer`          | `number`    | NOT NULL, Default: `10`       | Số lượng drone hoạt động đồng thời tối đa tại trạm                     |
| `airspace_floor`          | `double precision` | `number`    | NOT NULL, Default: `0.0`      | Cao độ đáy vùng bảo vệ không phận trạm (mét, `>= 0`)                   |
| `airspace_ceiling`        | `double precision` | `number`    | NOT NULL, Default: `120.0`    | Cao độ trần vùng bảo vệ không phận trạm (mét, bắt buộc `> floor`)      |
| `organization_id`         | `varchar(36)`      | `string`    | NULLABLE                      | Đơn vị chủ quản / vận hành Vertiport                                   |
| `timezone`                | `varchar(50)`      | `string`    | NOT NULL, Default: `'Asia/Ho_Chi_Minh'` | Múi giờ vận hành của trạm                                    |
| `capabilities`            | `jsonb`            | `Record<string, unknown>` | NULLABLE       | Năng lực hạ tầng trạm (bệ sạc nhanh, kho lạnh, trạm thời tiết, bay đêm)|
| `contact_info`            | `jsonb`            | `Record<string, unknown>` | NULLABLE       | Thông tin trưởng trạm, số điện thoại trực ban, tần số liên lạc VHF     |
| `vertiport_class`         | `varchar(30)`      | `VertiportClass` | NOT NULL, Default: `'CARGO_UAS'` | Phân loại chuẩn sân đỗ trực thăng / Vertiport (FAA AC 150/5390-2D & EB 105A) |
| `controlling_dimension_d_m` | `double precision` | `number \| null` | NULLABLE     | Kích thước bao lớn nhất tàu bay chuẩn `D` (mét, `> 0`)               |
| `propulsion_dimension_rd_m` | `double precision` | `number \| null` | NULLABLE     | Đường kính bao cụm cánh quạt `RD` (FAA EB 105A, mét, `> 0`)            |
| `tlof_diameter_m`         | `double precision` | `number \| null` | NULLABLE     | Đường kính khu vực chạm & cất cánh `TLOF` (mét, `>= max(0.83*D, RD)`) |
| `fato_diameter_m`         | `double precision` | `number \| null` | NULLABLE     | Đường kính khu vực tiếp cận cuối & cất cánh `FATO` (mét, `>= max(1.50*D, 2*RD)`) |
| `safety_area_width_m`     | `double precision` | `number \| null` | NULLABLE     | Bề rộng vùng an toàn quanh FATO `SA` (mét, tối thiểu `max(3.0, 0.25*D)`) |
| `dca_radius_m`            | `double precision` | `number \| null` | NULLABLE     | Bán kính khu vực cảnh báo luồng gió xoáy `DCA` (`> FATO/2 + SA`)       |
| `approach_bearing_deg`    | `double precision` | `number \| null` | NULLABLE     | Hướng tiếp cận ưu tiên (độ, `[0, 360)`)                               |
| `departure_bearing_deg`   | `double precision` | `number \| null` | NULLABLE     | Hướng cất cánh rời trạm ưu tiên (độ, `[0, 360)`)                      |
| `surface_slope_pct`       | `double precision` | `number \| null` | NULLABLE     | Độ dốc bề mặt FATO/TLOF (`%`, đạt chuẩn `<= 2.0%`)                     |
| `turbulence_hazard_notes` | `text`             | `string \| null` | NULLABLE     | Ghi chú nhiễu động công trình hoặc địa hình lân cận                    |
| `emi_hazard_present`      | `boolean`          | `boolean`        | NOT NULL, Default: `false` | Cảnh báo nhiễu điện từ (EMI) gần trạm biến áp / radar              |
| `wind_cone_installed`     | `boolean`          | `boolean`        | NOT NULL, Default: `true`  | Tình trạng lắp đặt chong chóng / ống chỉ gió trực quan               |
| `geometry_compliant`      | `boolean`          | `boolean \| null` | NULLABLE    | Kết quả đánh giá hình học đạt chuẩn (`null` nếu chưa khai báo `D`/`RD`) |
| `status`                  | `varchar(50)`      | `HubStatus` | NOT NULL, Default: `'ACTIVE'` | Trạng thái tiếp nhận bay của Hub (`active`, `inactive`, `maintenance`, `offline`; DB UPPERCASE) |

---

## 3.2 Các Enum Định Nghĩa

```typescript
export type HubStatus =
    | "active" // Trạm mở cửa đón/trả chuyến bay bình thường
    | "maintenance" // Tạm dừng khai thác để bảo trì hạ tầng/sạc điện
    | "inactive" // Đóng cửa / tạm ngưng khai thác sử dụng
    | "offline"; // Mất kết nối hệ thống điều hành trạm

export type VertiportClass =
    | "general_aviation"
    | "transport"
    | "hospital"
    | "evtol_vertiport"
    | "cargo_uas";
```

> **Quy tắc kiểm tra hình học Vertiport (`FAA AC 150/5390-2D`, `FAA EB 105A`, `EASA PTS-VPT-DSN`)**:
> - Kích thước vật lý dương (`> 0`), độ dốc `[0, 100]`, góc hướng `[0, 360)` độ -> vi phạm trả `400 Bad Request`.
> - Nếu chưa cung cấp cả `D` và `RD`: `geometryCompliant = null` (chưa đánh giá).
> - Khi có `D` hoặc `RD`: kiểm tra `TLOF >= max(0.83*D, RD)` (`>= 15.2 m` với `transport`, `>= 12.2 m` với `hospital`), `FATO >= max(1.50*D, 2*RD)` (`>= max(1.66*D, 30.5 m)` với `transport`), `FATO - TLOF >= 0.68*D`, `SA >= max(3.0, 0.25*D)` (`>= max(9.1, 0.42*D)` với `transport`, `>= max(3.0, 0.50*D)` với `evtol_vertiport`), `DCA > FATO/2 + SA`, `surfaceSlopePct <= 2.0%`, và `windConeInstalled != false`. Danh sách vi phạm được trả động trong `geometryViolations`.

---

## 3.3 Mối Quan Hệ Liên Kết (Relationships)

- **`Drone` (1 - N)**: Trạm căn cứ lưu trú của Drone `drone.home_hub_id -> hub.id`.
- **`AirspaceZone` (1 - N)**: Vùng bảo vệ hoặc khu vực hạn chế gắn với trạm `airspace_zone.hub_id -> hub.id`.
- **`Mission` (1 - N)**: Bãi đi (`departure_hub_id`) và bãi đến (`arrival_hub_id`).
- **`Flight` (1 - N)**: Điểm cất cánh và hạ cánh thực tế của chuyến bay.

---

## 3.4 Chi Tiết Từng Endpoint

### 3.4.1 `POST /api/v1/hubs`

Đăng ký mới một Hub / Vertiport vào hệ thống.

- **Chỉ định role**: `admin`
- **Input (Request Body)** - Model: `HubPostVm`:

    ```json
    {
        "code": "HUB-SGN-01",
        "name": "Central Vertiport Hub D1",
        "location": {
            "latitude": 10.7769,
            "longitude": 106.7009
        },
        "altitudeMsl": 12.5,
        "airspaceRadius": 1500.0,
        "maxSimultaneousDrones": 10,
        "airspaceFloor": 0.0,
        "airspaceCeiling": 120.0
    }
    ```

    - `code`: `string` (optional, độ dài 3-50 ký tự gồm chữ cái, số, gạch ngang, gạch dưới `^[A-Za-z0-9_-]+$`; nếu để trống hoặc null thì hệ thống tự động sinh mã chuẩn theo định dạng `HUB-XXXX`, vd: `HUB-B3A6`).
    - `name`: `string` (bắt buộc, không được để trống).
    - `location`: object `{ latitude, longitude }` (bắt buộc, tọa độ GPS hợp lệ).
    - `altitudeMsl`: `number` (bắt buộc, cho phép giá trị âm cho khu vực thấp hơn mực nước biển).
    - `airspaceRadius`: `number` (bắt buộc, > 0).
    - `maxSimultaneousDrones`: `number` (optional, > 0, mặc định `10`).
    - `airspaceFloor`: `number` (optional, >= 0, mặc định `0.0`).
    - `airspaceCeiling`: `number` (optional, > 0, mặc định `120.0`; bắt buộc `airspaceCeiling > airspaceFloor`, nếu vi phạm trả `400 Bad Request` với `INVALID_AIRSPACE_BOUNDS`).

- **Logic xử lý cốt lõi**:
    1. **Validation & Sinh mã**: Kiểm tra `name`, tọa độ hợp lệ, bán kính > 0. Nếu `code` được nhập tay: trim, chuyển thành chữ hoa và kiểm tra duy nhất (`409 Conflict`). Nếu `code` để trống: tự động sinh mã ngẫu nhiên duy nhất qua `BusinessCodeGenerator` (chuẩn Base32 loại bỏ ký tự dễ nhầm lẫn).
    2. **Khởi tạo**: Gán `status = 'active'`, tự động sinh UUID `id`.
- **Phản hồi thành công**: `201 Created` - Model: `HubVm`:
    ```json
    {
        "id": "h1b2c3d4-e5f6-7890-abcd-ef1234567890",
        "code": "HUB-SGN-01",
        "name": "Central Vertiport Hub D1",
        "location": {
            "latitude": 10.7769,
            "longitude": 106.7009
        },
        "altitudeMsl": 12.5,
        "airspaceRadius": 1500.0,
        "status": "active",
        "createdOn": "2026-10-10T08:00:00Z"
    }
    ```
- **Phản hồi lỗi**: `400 Bad Request`, `409 Conflict`.

---

### 3.4.2 `GET /api/v1/hubs`

Lấy danh sách Hubs có phân trang và bộ lọc.

- **Chỉ định role**: Authenticated
- **Input (Query Params)**: `?status=active&search=Central&limit=20&offset=0`
- **Phản hồi thành công**: `200 OK` - Model: `HubListVm`:
    ```json
    {
        "items": [
            {
                "id": "h1b2c3d4-e5f6-7890-abcd-ef1234567890",
                "code": "HUB-SGN-01",
                "name": "Central Vertiport Hub D1",
                "location": {
                    "latitude": 10.7769,
                    "longitude": 106.7009
                },
                "altitudeMsl": 12.5,
                "airspaceRadius": 1500.0,
                "status": "active",
                "createdOn": "2026-10-10T08:00:00Z"
            }
        ],
        "total": 1
    }
    ```

---

### 3.4.3 `GET /api/v1/hubs/{id}`

Lấy chi tiết thông số kỹ thuật của một Hub theo UUID.

- **Chỉ định role**: Authenticated
- **Phản hồi thành công**: `200 OK` - Model: `HubVm`.
- **Phản hồi lỗi**: `404 Not Found`.

---

### 3.4.4 `PUT /api/v1/hubs/{id}`

Cập nhật thông tin, tọa độ GPS và trạng thái trạm.

- **Chỉ định role**: `admin, hub_operator`
- **Input (Request Body)** - Model: `HubPutVm`:

    ```json
    {
        "name": "Central Vertiport Hub D1 (Expansion)",
        "location": {
            "latitude": 10.7769,
            "longitude": 106.7009
        },
        "altitudeMsl": 15.0,
        "airspaceRadius": 2000.0,
        "status": "maintenance"
    }
    ```

    - `name`: `string` (optional, tên mới của Hub).
    - `location`: object `{ latitude, longitude }` (optional, tọa độ GPS cập nhật hoặc hiệu chỉnh đo đạc RTK).
    - `altitudeMsl`: `number` (optional, độ cao MSL cập nhật, >= 0).
    - `airspaceRadius`: `number` (optional, bán kính vùng đệm bảo vệ cập nhật, > 0).
    - `status`: `HubStatus` (optional, `active`, `maintenance`, `inactive`).

- **Ràng buộc an toàn bay**: Nếu trạm chuyển sang `maintenance` hoặc `inactive`, hệ thống kiểm tra và cảnh báo nếu có chuyến bay đang cất cánh hoặc dự kiến hạ cánh tại trạm.
- **Phản hồi thành công**: `200 OK` - Model: `HubVm`.
- **Phản hồi lỗi**: `400 Bad Request`, `404 Not Found`.

---

### 3.4.5 `DELETE /api/v1/hubs/{id}`

Vô hiệu hóa trạm (chuyển sang `inactive`).

- **Chỉ định role**: `admin`
- **Chốt chặn an toàn bay**: Gọi `FlightClientService` xác minh không có chuyến bay nào đang `ACTIVE` tới trạm này.
- **Xử lý**: Cập nhật `status = 'inactive'`.
- **Phản hồi thành công**: `204 No Content` / `200 OK`.

---

### 3.4.6 `GET /api/v1/hubs/{id}/status`

Tổng hợp trạng thái vận hành thời gian thực của Hub: sức chứa tối đa, số Drone đang đỗ/khả dụng/sạc/bảo trì (từ `drone` service) và số chuyến bay đang hoạt động liên đới (từ `flight` service).

- **Chỉ định role**: Authenticated
- **Phản hồi thành công**: `200 OK` - Model: `HubOperationalStatusVm`:
    ```json
    {
        "hubId": "76a06ff8-4ca7-418f-8077-c6c656fba3f5",
        "code": "HUB-SGN-D1",
        "status": "active",
        "maxSimultaneousDrones": 12,
        "totalDronesAtHub": 2,
        "availableDrones": 1,
        "chargingDrones": 0,
        "maintenanceDrones": 0,
        "activeFlights": 2,
        "availablePads": 10
    }
    ```
