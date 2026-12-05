# Hướng Dẫn Kết Nối PX4 SITL + Gazebo 3D Trên WSL2 Với DROPS-UTM

Tài liệu này hướng dẫn từng bước kết nối simulator **PX4 SITL + Gazebo 3D** chạy trên **WSL2 (Ubuntu)** vào hệ thống **DROPS-UTM** qua cổng **MAVLink v2 UDP `:14540`** của service `connectivity`.

---

## 1. Kiến Trúc Kết Nối

```text
WSL2 (Ubuntu)                                  Windows + Docker Desktop
┌───────────────────────────┐                  ┌───────────────────────────────────────┐
│ Gazebo Harmonic / Classic │                  │ connectivity (:8094 + UDP :14540)     │
│        ▲         │        │  MAVLink v2 UDP  │  ├─ MavlinkProtocolAdapter            │
│        │ Sensors │ Actuators ──────────────► │  ├─ ProtocolGatewayService            │
│        ▼         │        │   Port 14540     │  └─ CommandRouterService (Real ACK)   │
│    PX4 SITL (sysId=1)     │ ◄─────────────── │          │               ▲            │
└───────────────────────────┘  GCS Heartbeat   │          ▼               │ Kafka      │
                               & C2 Commands   │  telemetry (:8089)   drone (:8085)    │
                                               │          │                            │
                                               │          ▼ STOMP /ws                  │
                                               │  Backoffice Cesium 3D (:3000)         │
                                               └───────────────────────────────────────┘
```

- **Uplink (PX4 → UTM)**: PX4 SITL gửi `HEARTBEAT`, `GLOBAL_POSITION_INT`, `ATTITUDE`, `SYS_STATUS`, `BATTERY_STATUS`, `GPS_RAW_INT`, `VFR_HUD`, `STATUSTEXT` qua UDP `:14540`. `connectivity` chuẩn hóa và đẩy về `telemetry` (`source = "mavlink"`), phát realtime lên bản đồ **Cesium 3D**.
- **Downlink (UTM → PX4)**: Khi bạn bấm `TAKEOFF`, `GOTO`, `SET_ALTITUDE`, `HOVER`, `RESUME`, `RTL`, `LAND`, `EMERGENCY_STOP`, `SET_HOME`, `CONFIGURE`, hoặc `UPDATE_MISSION` (tự upload waypoint khi `Start Flight`), `connectivity` gửi gói MAVLink v2 xuống PX4 SITL và chờ `COMMAND_ACK (#77)` thật.
- **Guard chống xung đột**: `simulation` service tự động nhận diện `source = "mavlink"` trong `telemetry` và **không** chạy mô phỏng nội bộ đè lên drone PX4 thật.

---

## 2. Khởi Động Stack DROPS-UTM (Có Port UDP 14540)

Từ thư mục gốc repo trên Windows PowerShell:

```powershell
docker compose up -d --build connectivity simulation nginx
# Hoặc khởi động toàn bộ stack nếu chưa chạy:
# docker compose up -d --build
```

Kiểm tra port UDP `14540` đã mở trên container `connectivity`:

```powershell
docker compose ps connectivity
```

Cấu hình mặc định của `connectivity`:
- `MAVLINK_ENABLED=true`
- `MAVLINK_UDP_PORT=14540`
- `MAVLINK_AUTO_UPLOAD_MISSION=true` (tự upload waypoint khi chuyến bay `ACTIVE`)

---

## 3. Đăng Ký Drone & Thiết Bị Trong UTM Backoffice

`connectivity` ánh xạ gói MAVLink theo **`MAV_SYS_ID`** (mặc định PX4 SITL có `sysId = 1`).

1. Tạo (hoặc chọn) một **Drone** đang ở trạng thái `available` tại `HUB-SGN-D1` (Saigon Central Vertiport, tọa độ `10.7769, 106.7009`, độ cao mặt đất `12.5m`).
2. Vào trang **Connectivity → Register Device**:
   - Chọn **Drone** vừa tạo.
   - Nhập **Device Identifier**: `PX4-1` (hoặc `MAVLINK-SYS-1`; nếu dùng tên khác như `DEV-PX4-HCMC`, cần thêm `"mavlinkSystemId": 1` vào trường `metadata` qua API `POST /api/v1/connectivity/devices/register`).
   - Có thể để `supportedProtocols` là `["mavlink", "websocket"]`.

> **Lưu ý:** Bạn có thể đăng ký trước hoặc sau khi bật PX4 SITL — `MavlinkProtocolAdapter` tự kiểm tra lại mỗi 5 giây và chuyển thiết bị sang `ONLINE` ngay khi khớp được `sysId = 1`.

---

## 4. Cài Đặt & Chạy PX4 SITL + Gazebo Trên WSL2

### 4.1. Cài đặt nhanh PX4-Autopilot trên Ubuntu WSL2 (chỉ làm lần đầu)

```bash
git clone https://github.com/PX4/PX4-Autopilot.git --recursive ~/PX4-Autopilot
cd ~/PX4-Autopilot
bash ./Tools/setup/ubuntu.sh
```

> Nếu chạy Gazebo UI trên Windows 11 WSL2 (WSLg), cửa sổ Gazebo 3D sẽ tự hiển thị trực tiếp lên màn hình Windows. Nếu gặp lỗi GPU/OpenGL trên một số máy, thử thêm `LIBGL_ALWAYS_SOFTWARE=1`.

### 4.2. Xác định IP đích của UTM từ WSL2

- **Trường hợp A — Docker Desktop WSL2 Integration / Mirrored Networking**:
  `127.0.0.1` trong WSL2 trỏ thẳng được tới UDP `14540` của Docker Desktop. Kiểm tra nhanh bằng Python trong WSL2:
  ```bash
  export UTM_HOST="127.0.0.1"
  ```
- **Trường hợp B — NAT mode nếu `127.0.0.1` không nhận được packet**:
  Lấy IP của Windows host gateway từ WSL2:
  ```bash
  export UTM_HOST=$(ip route show | awk '/default/ {print $3}')
  echo "UTM_HOST=$UTM_HOST"
  ```
  Nếu bật Windows Defender Firewall, mở rule cho UDP port `14540` (Inbound) trên Windows PowerShell (Admin):
  ```powershell
  New-NetFirewallRule -DisplayName "UTM MAVLink UDP 14540" -Direction Inbound -Protocol UDP -LocalPort 14540 -Action Allow
  ```

### 4.3. Khởi chạy PX4 SITL + Gazebo tại tọa độ Saigon Central Vertiport (`HUB-SGN-D1`)

```bash
cd ~/PX4-Autopilot

# Khởi chạy PX4 SITL + Gazebo Harmonic (quadrotor x500)
PX4_HOME_LAT=10.7769 PX4_HOME_LON=106.7009 PX4_HOME_ALT=12.5 make px4_sitl gz_x500
```

> **Lưu ý về tọa độ GPS trên Gazebo Harmonic:** Gazebo Harmonic đọc gốc tọa độ GPS từ thẻ `<spherical_coordinates>` trong file world `.sdf` (`Tools/simulation/gz/worlds/default.sdf` mặc định là Zurich `47.397971, 8.546163`). Nếu dùng `default.sdf` trực tiếp cùng flight plan ở TP.HCM, UTM sẽ báo cảnh báo `geofence_breach` do lệch vùng. Để khớp hoàn toàn với `HUB-SGN-D1` (`10.7769, 106.7009`), copy `default.sdf` sang một world mới (ví dụ `hcmc.sdf`), sửa `<latitude_deg>10.7769</latitude_deg>`, `<longitude_deg>106.7009</longitude_deg>`, `<elevation>12.5</elevation>` rồi chạy với `PX4_GZ_WORLD=hcmc make px4_sitl gz_x500`.

*(Nếu dùng Gazebo Classic trên PX4 phiên bản cũ hơn: `make px4_sitl gazebo-classic`)*

### 4.4. Trỏ luồng MAVLink UDP từ PX4 sang `connectivity:14540`

Mặc định PX4 SITL phát offboard MAVLink ra `127.0.0.1:14540`. Nếu chạy **WSL2 NAT mode**, `127.0.0.1` trong WSL2 không tới được port UDP Docker trên Windows; hãy lấy IP Windows gateway rồi mở thêm stream `-u 14557` ngay trong shell `pxh>` của PX4:

```bash
# Kiểm tra Windows host gateway trong WSL2:
GATEWAY=$(ip route show default | awk '{print $3}')
echo "$GATEWAY"
```

```text
pxh> mavlink start -x -u 14557 -r 4000000 -m onboard -t <THAY_BẰNG_GATEWAY> -o 14540
```

*(Nếu dùng mirrored networking và `127.0.0.1` đã thông trực tiếp, kiểm tra stream sẵn có bằng `mavlink status`.)*

Nếu muốn giữ QGroundControl mở song song: QGC dùng port mặc định `14550`, còn UTM dùng riêng port `14540`, hoàn toàn không đụng nhau.

---

## 5. Kiểm Tra Kết Nối & Chạy Thử E2E Trên Cesium 3D + Gazebo

1. **Kiểm tra trạng thái kết nối**:
   - Mở trang **Connectivity** trên Backoffice (`http://localhost:3000`).
   - Thiết bị `PX4-1` sẽ chuyển sang **`ONLINE`**, cột Socket hiển thị `udp://<ip>:<port> (sysId=1)` và `lastSeenAt` cập nhật liên tục.
   - Kiểm tra API: `GET http://localhost:8081/api/v1/connectivity/protocols/stats` → adapter `mavlink` ở trạng thái `ACTIVE`, `connectedDevices: 1`, `messagesRouted` tăng dần.
2. **Xem vị trí trên Cesium 3D**:
   - Mở **Airspace / Control Center / Map** → drone hiển thị tại tọa độ `10.7769, 106.7009` (`HUB-SGN-D1`), trạng thái `STANDBY`, GPS satellites & pin cập nhật live.
3. **Thử nghiệm chuyến bay & lệnh C2**:
   - **Cách 1 (Điều khiển trực tiếp trên tab Drone / Flight Deck)**:
     - Gửi `TAKEOFF` (altitude `25`): PX4 tự arm motor và cất cánh trong Gazebo 3D lên 25m, đồng thời icon trên Cesium nâng độ cao theo.
     - Gửi `GOTO` (`10.7795, 106.7040`, altitude `35`): PX4 bay tới điểm đích trong Gazebo.
     - Gửi `SET_ALTITUDE` (`45`): PX4 leo lên 45m.
     - Gửi `HOVER` → PX4 chuyển `AUTO_LOITER` đứng yên tại chỗ.
     - Gửi `RTL` → PX4 tự quay đầu về Home (`HUB-SGN-D1`) và hạ cánh.
   - **Cách 2 (Tạo & Duyệt Flight Plan trên UTM)**:
     - Tạo Flight từ `HUB-SGN-D1` tới `HUB-SGN-TT`, duyệt (Approve) và nhấn **Start Flight**.
     - `connectivity` tự upload danh sách waypoints lên PX4 (`MAVLink Mission Protocol`) và gắn `flightId` vào mọi gói telemetry (`source = "mavlink"`).
     - Gửi `TAKEOFF` hoặc `RESUME` để drone thực hiện toàn bộ lộ trình bay trong Gazebo 3D và đồng bộ lên Cesium.

---

## 6. Giao Thức WebSocket 2 Chiều (`/connectivity/ws/devices`)

Ngoài MAVLink v2 UDP, các GCS/Edge Bridge viết bằng Python/Node.js có thể kết nối trực tiếp qua WebSocket JSON tới:
`ws://localhost:8094/connectivity/ws/devices` (hoặc qua Nginx: `ws://localhost:8081/connectivity/ws/devices`).

1. **Xác thực khi kết nối**:
   ```json
   {
     "type": "device_connect",
     "payload": {
       "authMethod": "token",
       "deviceIdentifier": "PX4-1"
     }
   }
   ```
   *(Hoặc `"authMethod": "certificate"`, `"certificateFingerprint": "<SHA-256>"`)*
2. **Đẩy Telemetry**:
   ```json
   {
     "type": "device_telemetry",
     "payload": {
       "latitude": 10.7769,
       "longitude": 106.7009,
       "altitude": 35.0,
       "altitudeAgl": 22.5,
       "speed": 12.0,
       "heading": 90.0,
       "batteryPercentage": 88.0,
       "flightMode": "AUTO_MISSION",
       "gpsSatellites": 16
     }
   }
   ```
3. **Nhận lệnh từ UTM & gửi ACK**:
   - Server gửi xuống: `{"type":"device_command","payload":{"commandId":"...","commandType":"GOTO","parameters":{...}}}`
   - Client trả ACK: `{"type":"device_command_ack","payload":{"commandId":"...","status":"completed","message":"Arrived"}}`
   - Server đẩy thay đổi tần suất: `{"type":"telemetry_rate_change","payload":{"rateHz":10.0,"intervalMs":100}}`

---

## 7. Xử Lý Sự Cố Thường Gặp Trên WSL2

| Triệu chứng | Nguyên nhân | Cách khắc phục |
| :--- | :--- | :--- |
| Log `connectivity` báo `Received MAVLink packet from unregistered sysId=1` | Chưa tạo `DeviceRegistration` khớp `sysId=1` | Tạo device với `deviceIdentifier = PX4-1` hoặc `metadata = {"mavlinkSystemId": 1}` |
| PX4 chạy nhưng `connectivity` không nhận được packet UDP | Sai IP giữa WSL2 và Docker hoặc bị Windows Firewall chặn | Chạy `mavlink stop` + `mavlink start -t <UTM_HOST> -o 14540`, mở UDP `14540` trên Windows Firewall |
| PX4 từ chối `ARM` / `TAKEOFF` (`COMMAND_ACK` trả `TEMPORARILY_REJECTED` hoặc `DENIED`) | EKF2 chưa hội tụ hoặc Data Link Loss failsafe vừa kích hoạt | Chờ 5-10s sau khi boot để EKF2 sẵn sàng (`Ready for takeoff!`), kiểm tra `param show COM_DLL_ACT` trong `pxh>` |
| Drone bay ở tọa độ xa tít trên bản đồ (Thụy Sĩ) | Quên set biến `PX4_HOME_LAT/LON/ALT` | Restart `make px4_sitl gz_x500` với `PX4_HOME_LAT=10.7769 PX4_HOME_LON=106.7009 PX4_HOME_ALT=12.5` |
