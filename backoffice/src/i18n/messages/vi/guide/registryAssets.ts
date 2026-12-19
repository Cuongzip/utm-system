import type { enGuideRegistryAssets } from "../../en/guide/registryAssets";

export const viGuideRegistryAssets: typeof enGuideRegistryAssets = {
    registryAssetsSection: {
        heading: "Hạ tầng Registry, Hồ sơ Drone & Kết nối Thiết bị",
        lead: "Thiết lập đầy đủ các thực thể nền tảng và định danh bảo mật trước khi lập Nhiệm vụ hoặc Kế hoạch bay: Tổ chức khai thác, Trạm bay Vertiport (Hub), Tàu bay UAV (Drone) và Thiết bị viễn trắc X.509 mTLS.",
        organizations: {
            title: "1. Tổ chức khai thác (Organizations)",
            lead: "Mỗi Trạm Hub, tàu bay Drone và đội vận hành đều trực thuộc một Tổ chức để quản lý quyền sở hữu tài sản, trách nhiệm pháp lý và danh sách cấp phép bay vào vùng trời có điều kiện.",
            ctaLabel: "Tổ chức",
            stepsHeading: "Quy trình đăng ký tổ chức",
            steps: [
                {
                    title: "Mở phân hệ Tổ chức và khởi tạo hồ sơ",
                    detail: "Truy cập Planning & Assets > Organizations và bấm Register Organization (chỉ vai trò Admin có quyền tạo/sửa; các vai trò khác có quyền tra cứu).",
                    result: "Mở biểu mẫu đăng ký Tổ chức có kiểm tra hợp lệ theo quy chuẩn dữ liệu.",
                },
                {
                    title: "Khai báo tên pháp nhân, mã định danh và phân loại",
                    detail: "Nhập tên tổ chức, giữ công tắc AUTO-GEN để hệ thống tự sinh mã chuẩn (hoặc tắt để nhập mã giấy phép khai thác), sau đó chọn Phân loại (operator, enterprise, partner, service_provider, regulatory hoặc authority).",
                    result: "Hệ thống kiểm tra tính duy nhất và định dạng mã (chữ cái, số, dấu gạch ngang hoặc gạch dưới).",
                },
                {
                    title: "Điền thông tin liên hệ điều hành và lưu",
                    detail: "Cung cấp email, số điện thoại trực ban và địa chỉ trụ sở để ATC hoặc nhà chức trách liên hệ ngay khi có tình huống khẩn cấp trên không phận.",
                    result: "Tổ chức xuất hiện ngay trong danh sách chọn Đơn vị sở hữu khi tạo Hub và Drone.",
                },
                {
                    title: "Tạm đình chỉ hoặc ngưng hoạt động khi dừng khai thác",
                    detail: "Dùng menu thao tác trên dòng để chuyển sang Tạm đình chỉ (Suspended) khi rà soát an toàn hoặc Ngưng (Inactive) khi chấm dứt hợp đồng thay vì xóa cứng dữ liệu.",
                    result: "Bảo toàn toàn bộ lịch sử chuyến bay và hồ sơ kiểm toán cũ trong khi chặn đăng ký tài sản mới.",
                },
            ],
            refHeading: "Thông số & trạng thái tổ chức",
            fields: [
                {
                    field: "Tên & Mã tổ chức (name, code)",
                    rule: "Bắt buộc · Tự sinh hoặc 3-50 ký tự",
                    purpose:
                        "Định danh pháp nhân sở hữu trên bảng Drone, tiêu đề quản lý Hub và danh sách allowedOrganizations được phép bay vào vùng hạn chế có điều kiện.",
                },
                {
                    field: "Phân loại tổ chức (type)",
                    rule: "operator | enterprise | partner | service_provider | regulatory | authority",
                    purpose:
                        "Phân tách đơn vị khai thác bay thương mại, doanh nghiệp thuê vận chuyển với cơ quan quản lý nhà nước và nhà cung cấp dịch vụ UTM.",
                },
                {
                    field: "Đầu mối liên hệ (email, phone, address)",
                    rule: "Thông tin liên lạc chuẩn hóa",
                    purpose:
                        "Hiển thị trong hồ sơ kiểm toán và điều phối sự cố để kiểm soát không lưu liên hệ người chịu trách nhiệm khi xảy ra vi phạm vùng trời.",
                },
            ],
            statuses: [
                {
                    status: "active",
                    code: "active",
                    meaning:
                        "Tổ chức đang hoạt động hợp lệ và đủ điều kiện khai thác trên mạng lưới UTM.",
                    impact: "Được gắn làm chủ sở hữu Hub, Drone đang hoạt động và cấp quyền bay vào vùng trời có điều kiện.",
                },
                {
                    status: "pending",
                    code: "pending",
                    meaning: "Hồ sơ tổ chức mới khởi tạo, đang chờ rà soát ban đầu.",
                    impact: "Hiển thị trong danh mục để chuẩn bị cấu hình trước khi mở khai thác chính thức.",
                },
                {
                    status: "pending_verification",
                    code: "pending_verification",
                    meaning: "Đang thẩm định giấy phép khai thác tàu bay hoặc hồ sơ pháp lý.",
                    impact: "Tạm giữ quyền khai thác thương mại cho tới khi Admin chuyển sang Hoạt động (Active).",
                },
                {
                    status: "suspended",
                    code: "suspended",
                    meaning:
                        "Tạm đình chỉ do kiểm tra an toàn, vi phạm quy chế bay hoặc hết hạn giấy phép.",
                    impact: "Đánh dấu cảnh báo trên đội tàu trực thuộc và dừng cấp phát kế hoạch khai thác mới.",
                },
                {
                    status: "inactive",
                    code: "inactive",
                    meaning: "Tổ chức đã ngưng khai thác trên hệ thống.",
                    impact: "Chỉ lưu trữ phục vụ đối soát nhật ký chuyến bay và lịch sử sự cố.",
                },
            ],
        },
        hubs: {
            title: "2. Trạm bay Vertiport (Hubs)",
            lead: "Trạm bay (Hub) xác định tọa độ cất/hạ cánh và sạc pin, đi kèm vùng trụ bảo vệ không phận 3D xung quanh bãi đáp và bộ kích thước hình học theo tiêu chuẩn FAA AC 150/5390-2D.",
            ctaLabel: "Trạm bay (Hub)",
            stepsHeading: "Tạo trạm Hub & đặt tọa độ 3D",
            steps: [
                {
                    title: "Quan sát tải bãi đáp ở chế độ Split hoặc Table",
                    detail: "Mở Planning & Assets > Hubs. Chọn Split để vừa xem danh sách vừa quan sát khối trụ không phận 3D trên bản đồ Cesium, hoặc chuyển sang Table khi cần rà soát hàng loạt.",
                    result: "Dải KPI đầu trang hiển thị Tổng số trạm, Trạm hoạt động, Trạm bảo trì/ngưng và Tỷ lệ lấp đầy chỗ đỗ (Pad Load / Capacity).",
                },
                {
                    title: "Đặt tọa độ chính xác trực tiếp trên bản đồ Cesium",
                    detail: "Bấm Add Hub (Admin) hoặc Edit Specifications (Admin / Hub Operator). Nhập vĩ độ, kinh độ và cao độ mặt bãi so với mực nước biển (altitudeMsl), hoặc bật chế độ nhấp bản đồ để chấm đúng tâm bãi đáp thực tế.",
                    result: "Làm mốc gốc 3D cho điểm đầu/cuối của Mission, Flight và quy đổi độ cao AGL sang AMSL tại khu vực trạm.",
                },
                {
                    title: "Thiết lập sức chứa đồng thời và trụ bảo vệ không phận",
                    detail: "Cấu hình Max Simultaneous Drones (mặc định 10 chỗ đỗ), Bán kính bảo vệ Airspace Radius (mặc định 1500 m), dải độ cao Floor / Ceiling (mặc định 0-120 m) cùng hướng tiếp cận và cất cánh.",
                    result: "Vẽ khối trụ kiểm soát tiếp cận trên bản đồ 3D và cấp ngưỡng tính tải cho phân hệ Fleet.",
                },
                {
                    title: "Khai báo kích thước hình học chuẩn FAA AC 150/5390-2D",
                    detail: "Chọn phân hạng bãi (General aviation, Transport, Hospital, eVTOL vertiport, Cargo UAS), nhập kích thước bao D, đường kính cánh quạt RD, đường kính TLOF, FATO, bề rộng Safety Area, độ dốc mặt bãi %, cờ gió và cảnh báo nhiễu điện từ EMI.",
                    result: "Hệ thống tự động kiểm tra tỷ lệ an toàn hình học và gắn nhãn Đạt chuẩn hình học hoặc Không đạt hình học.",
                },
            ],
            fieldsHeading: "Thông số trạm Hub & chuẩn FAA",
            fields: [
                {
                    field: "Mã trạm & Tên trạm (code, name)",
                    rule: "Tự sinh hoặc 3-50 ký tự · Tên bắt buộc",
                    purpose:
                        "Mã định danh trạm (ví dụ HUB-HAN-01) hiển thị xuyên suốt trên ô chọn điểm đi/đến của Flight, bảng điều phối Fleet và bảng thời tiết Go/No-Go.",
                },
                {
                    field: "Tọa độ WGS84 & Cao độ mặt bãi (location, altitudeMsl)",
                    rule: "Vĩ độ/Kinh độ + mét MSL",
                    purpose:
                        "Xác định tâm cất/hạ cánh 3D, tính quãng đường bay giữa các trạm và cộng bù cao độ địa hình khi kiểm tra trần bay AMSL.",
                },
                {
                    field: "Sức chứa đồng thời tối đa (maxSimultaneousDrones)",
                    rule: "Số chỗ đỗ nguyên dương (mặc định 10)",
                    purpose:
                        "Giới hạn số UAV đỗ và tiếp cận cùng lúc; quyết định thanh tỷ lệ tải bãi đáp và kích hoạt đề xuất điều chuyển Fleet khi trạm quá tải hoặc thiếu hụt (Low stock).",
                },
                {
                    field: "Trụ không phận bảo vệ (airspaceRadius, airspaceFloor, airspaceCeiling)",
                    rule: "Mét (mặc định bán kính 1500 m, cao 0-120 m)",
                    purpose:
                        "Tạo vùng không phận kiểm soát đầu cuối quanh bãi đáp trên bản đồ 3D để bảo vệ luồng tàu bay đang lên cao hoặc giảm độ cao hạ cánh.",
                },
                {
                    field: "Hướng tiếp cận & Cất cánh (approachBearingDeg, departureBearingDeg)",
                    rule: "Góc phương vị 0° đến 360°",
                    purpose:
                        "Quy định hướng bay vào và thoát ly chuẩn nhằm tránh xung đột đối đầu ngay trên phễu tiếp cận bãi đáp.",
                },
                {
                    field: "Thông số hình học FAA AC 150/5390-2D (controllingDimensionDM, tlofDiameterM, fatoDiameterM, safetyAreaWidthM, surfaceSlopePct)",
                    rule: "Mét & độ dốc %",
                    purpose:
                        "Đối chiếu vùng chạm bánh TLOF, vùng tiếp cận cuối FATO và vùng an toàn không vật cản với kích thước bao lớn nhất D của tàu bay.",
                },
                {
                    field: "Phân hạng bãi & Cờ an toàn hiện trường (vertiportClass, windConeInstalled, emiHazardPresent)",
                    rule: "Phân hạng & cờ cảnh báo",
                    purpose:
                        "Phân biệt bãi đáp y tế khẩn cấp (Hospital), vận tải hàng hóa (Cargo UAS), kiểm tra ống gió trực quan và cảnh báo nhiễu từ trường EMI gây lệch la bàn/GNSS.",
                },
            ],
            statusesHeading: "Trạng thái trạm & hình học",
            statuses: [
                {
                    status: "active",
                    code: "active",
                    meaning:
                        "Trạm bay đang vận hành bình thường, sẵn sàng đón tàu bay cất cánh, hạ cánh và dừng sạc.",
                    impact: "Cho phép chọn làm Trạm đi/Trạm đến/Trạm sạc trung gian, lấy dữ liệu thời tiết Go/No-Go và nhận lệnh điều chuyển Fleet.",
                },
                {
                    status: "maintenance",
                    code: "maintenance",
                    meaning: "Mặt bãi, trạm sạc hoặc thiết bị mặt đất đang bảo dưỡng định kỳ.",
                    impact: "Chặn đăng ký chuyến bay thương mại mới đi/đến trạm này nhưng vẫn giữ thông tin số tàu bay đang đỗ tại chỗ.",
                },
                {
                    status: "inactive",
                    code: "inactive",
                    meaning: "Trạm đã đóng cửa hoặc ngưng khai thác trên mạng lưới.",
                    impact: "Loại khỏi danh sách lập tuyến mới, tự động chia chặng sạc (Auto-Split) và mục tiêu cân bằng đội bay.",
                },
                {
                    status: "geometry_compliant",
                    code: "geometry_compliant",
                    meaning:
                        "Kích thước TLOF, FATO, Safety Area và độ dốc mặt bãi đạt tỷ lệ an toàn FAA AC 150/5390-2D theo kích thước D.",
                    impact: "Đủ điều kiện tiếp nhận các dòng UAV có kích thước bao không vượt quá D mà không phát cảnh báo hạ tầng.",
                },
                {
                    status: "geometry_non_compliant",
                    code: "geometry_non_compliant",
                    meaning:
                        "Một hoặc nhiều thông số kích thước bãi đáp hoặc độ dốc chưa đạt ngưỡng tối thiểu theo chuẩn FAA.",
                    impact: "Hiển thị cảnh báo đỏ để Hub Operator giới hạn cỡ tàu bay khai thác hoặc hiệu chỉnh lại thông số mặt bãi.",
                },
            ],
        },
        drones: {
            title: "3. Tàu bay UAV (Drones)",
            lead: "Hồ sơ Drone không chỉ lưu biển số đăng ký: từng thông số dung lượng pin Wh, công suất bay/treo W, tốc độ, giới hạn chịu gió và MTOW đều được hệ thống nạp trực tiếp vào bài toán tính khả thi năng lượng (EnergyMath), thời tiết Go/No-Go, chấm điểm rủi ro SORA và tự động gán tàu bay.",
            ctaLabel: "Danh sách Drone",
            stepsHeading: "Đăng ký & hiệu chỉnh Drone",
            steps: [
                {
                    title: "Mở danh sách Drone và khai báo định danh tàu bay",
                    detail: "Vào Planning & Assets > Drones và bấm Register Drone (Admin, Hub Operator hoặc Pilot). Nhập Số đăng bạ (hoặc bật AUTO-GEN), Hãng sản xuất, Mẫu tàu bay (Model), Số sê-ri khung máy, Tổ chức sở hữu và Trạm đỗ gốc (Home Hub).",
                    result: "Khởi tạo hồ sơ phương tiện và ghi nhận tàu bay vào biên chế chỗ đỗ của Home Hub.",
                },
                {
                    title: "Thiết lập thông số pin và tải trọng cốt lõi",
                    detail: "Nhập Dung lượng pin thiết kế (batteryCapacityWh, mặc định 400 Wh), Phần trăm pin hiện tại (currentBatteryPct), Độ chai pin SOH (batteryHealthPct, mặc định 100%) và Tải trọng tối đa (maxPayload, mặc định 2.5 kg).",
                    result: "Xác định quỹ năng lượng thực tế khả dụng (Wh * SOH * % pin) và trần khối lượng hàng hóa mang theo.",
                },
                {
                    title: "Hiệu chỉnh thông số động lực học & giới hạn gió (Advanced Energy)",
                    detail: "Mở mục Advanced Energy & Performance để điền Tốc độ hành trình (cruiseSpeedMs), Tốc độ tối đa (maxSpeed), Công suất bay bằng (cruisePowerW), Công suất treo tại chỗ (hoverPowerW), Trần bay tối đa và Giới hạn chịu gió (windToleranceMs, mặc định 12 m/s).",
                    result: "Cung cấp đầu vào vật lý chính xác cho bộ tính Route Feasibility khi lập Flight và kiểm tra gió cắt tại Weather.",
                },
                {
                    title: "Hoàn thiện định danh Remote ID và đăng ký pháp lý (Thông tư 78)",
                    detail: "Điền mã sê-ri chuẩn ANSI/CTA-2063-A, mã phát sóng Remote ID, Mã đăng ký Việt Nam, Cơ quan cấp đăng bạ (Cục A05, Công an Tỉnh/Xã, Miễn trừ BQP/BCA, CAA nước ngoài), Ngày hết hạn và Trọng lượng cất cánh tối đa MTOW (kg) cùng Phân hạng MTOW.",
                    result: "Tự động xét duyệt huy hiệu Đạt CTA-2063-A, Đạt TT 78/2026 và nạp phân hạng động năng vào bộ tính SORA v2.5.",
                },
                {
                    title: "Liên kết thiết bị viễn trắc và chuyển đổi trạng thái khai thác",
                    detail: "Gắn mã thiết bị tại phân hệ Connectivity (ví dụ PX4-1), chuyển trạng thái sang Bảo trì hoặc Đang sạc khi dừng bay ở mặt đất, hoặc dùng thao tác Loại biên (chỉ Admin) khi thanh lý tàu bay.",
                    result: "Đồng bộ tức thời khả năng phân công của tàu bay trên toàn bộ màn hình Missions, Flights và Fleet.",
                },
            ],
            fieldsHeading: "Thông số kỹ thuật Drone",
            fields: [
                {
                    field: "Số đăng bạ / Mã hiệu (registrationNumber)",
                    rule: "Tự sinh hoặc 3-50 ký tự (chữ cái, số, dấu gạch ngang hoặc gạch dưới)",
                    purpose:
                        "Định danh duy nhất hiển thị trên nhãn tàu bay 3D, bảng radar, nhật ký chuyến bay, cảnh báo xung đột và lịch sử lệnh điều khiển C2.",
                },
                {
                    field: "Hãng sản xuất, Mẫu máy & Sê-ri (manufacturer, model, serialNumber)",
                    rule: "Bắt buộc hãng & mẫu tàu bay",
                    purpose:
                        "Phân nhóm dòng khung máy phục vụ lịch bảo dưỡng định kỳ, thống kê xu hướng hỏng hóc theo phần cứng và đối chiếu hồ sơ xuất xưởng.",
                },
                {
                    field: "Đơn vị sở hữu & Trạm đỗ (ownerId, homeHubId, currentHubId)",
                    rule: "Liên kết UUID tới Tổ chức & Hub",
                    purpose:
                        "Xác định đơn vị quản lý tàu bay, trạm quay về mặc định (RTH/Home) và vị trí đỗ hiện tại để Fleet tính số lượng tàu bay khả dụng tại từng Hub.",
                },
                {
                    field: "Dung lượng pin chuẩn (batteryCapacityWh)",
                    rule: "Bắt buộc · Watt-giờ (Wh, ví dụ 400 Wh)",
                    purpose:
                        "Tổng năng lượng pin khi sạc đầy 100%; là mẫu số gốc để EnergyMath tính tổng thời gian bay tối đa và biên năng lượng dự phòng an toàn khi hạ cánh.",
                },
                {
                    field: "Mức pin hiện tại & Độ khỏe pin SOH (currentBatteryPct, batteryHealthPct)",
                    rule: "0% đến 100%",
                    purpose:
                        "Khấu trừ trực tiếp năng lượng thực tế còn lại trước giờ cất cánh (pin chai SOH < 100% hoặc chưa sạc đầy sẽ làm giảm Wh khả dụng); bộ chấm điểm Fleet ưu tiên gán tàu có pin thực tế cao nhất.",
                },
                {
                    field: "Công suất bay bằng & Công suất treo (cruisePowerW, hoverPowerW)",
                    rule: "Watt (W, ví dụ 280 W bay / 350 W treo)",
                    purpose:
                        "EnergyMath lấy cruisePowerW nhân với thời gian bay ngang từng chặng và hoverPowerW nhân với thời gian cất/hạ cánh, treo chờ tại Waypoint để dự báo tổng Wh tiêu hao của chuyến bay.",
                },
                {
                    field: "Tốc độ hành trình & Tối đa (cruiseSpeedMs, maxSpeed)",
                    rule: "Mét/giây (m/s, ví dụ 15 m/s)",
                    purpose:
                        "Tính thời điểm dự kiến qua từng Waypoint 4D (ETA), tổng thời lượng chuyến bay và giới hạn biên độ tăng/giảm tốc khi giải tỏa xung đột không phận.",
                },
                {
                    field: "Tải trọng hữu ích tối đa (maxPayload)",
                    rule: "Bắt buộc · Kilôgam (kg)",
                    purpose:
                        "Đối chiếu trực tiếp với khối lượng hàng payloadWeightKg của Mission/Flight; hệ thống tự động loại bỏ các tàu bay có maxPayload nhỏ hơn khối lượng kiện hàng cần chở.",
                },
                {
                    field: "Giới hạn chịu gió (windToleranceMs)",
                    rule: "Mét/giây (m/s, ví dụ 12 m/s)",
                    purpose:
                        "So sánh với tốc độ gió nền và gió giật thực tế tại Hub đi/đến trong hồ sơ Pre-Flight Briefing và bảng Weather Go/No-Go để chặn cất cánh khi gió vượt ngưỡng an toàn.",
                },
                {
                    field: "Trần bay, Tầm bay & Thời gian bay tối đa (maxAltitude, maxRangeM, maxFlightTimeMin)",
                    rule: "Mét & phút",
                    purpose:
                        "Kiểm tra giới hạn bao hình khai thác của nhà sản xuất nhằm ngăn người lập kế hoạch đặt Waypoint cao hơn hoặc xa hơn khả năng phần cứng.",
                },
                {
                    field: "Giao thức truyền tin, Tần số & Năng lực (communicationProtocol, radioFrequencyMhz, capabilities)",
                    rule: "MAVLink/MQTT/4G-5G & nhãn tính năng",
                    purpose:
                        "Khớp tự động với yêu cầu thiết bị chuyên dụng của Mission (requiredCapabilities như thermal_camera, payload_release, bvlos) và ghi nhận băng tần điều khiển C2.",
                },
                {
                    field: "Số sê-ri CTA-2063-A & Mã Remote ID (cta2063SerialNumber, remoteId)",
                    rule: "Chuẩn định dạng ANSI/CTA-2063-A",
                    purpose:
                        "Xác thực chuẩn định danh điện tử từ xa theo ASTM F3411; khi đúng cấu trúc chuẩn, hệ thống cấp huy hiệu xanh Đạt CTA-2063-A trên bảng đội tàu.",
                },
                {
                    field: "Mã đăng ký VN, Cơ quan cấp & Hạn đăng bạ (vnRegistrationId, registrationAuthority, registrationExpiry)",
                    rule: "Cục A05 / Công an / BQP / BCA / CAA",
                    purpose:
                        "Quản lý hồ sơ cấp phép phương tiện theo quy định quản lý tàu bay không người lái (cấp huy hiệu Đạt TT 78/2026) và xác định thẩm quyền xử lý khi có sự cố.",
                },
                {
                    field: "Trọng lượng cất cánh tối đa MTOW & Phân hạng (mtowKg, mtowClass)",
                    rule: "Siêu nhẹ <250g đến Cỡ lớn >150kg",
                    purpose:
                        "Phân nhóm hạng cân pháp lý và tính mức động năng va chạm để bộ đánh giá rủi ro SORA v2.5 xác định Chỉ số rủi ro mặt đất nội tại (iGRC) và mức SAIL.",
                },
            ],
            statusesHeading: "Trạng thái Drone & khóa điều phối",
            statuses: [
                {
                    status: "available",
                    code: "available",
                    meaning:
                        "Tàu bay đang đỗ tại trạm, kỹ thuật bình thường và sẵn sàng nhận nhiệm vụ ngay.",
                    impact: "Được phép chọn khi tạo Flight Plan mới, được thuật toán Auto-Assign ưu tiên chấm điểm và sẵn sàng cho lệnh điều chuyển cân bằng Fleet.",
                },
                {
                    status: "in_flight",
                    code: "in_flight",
                    meaning: "Tàu bay đang ở trên không thực hiện chuyến bay hoặc bay chuyển trạm.",
                    impact: "Tự động khóa không cho gán trùng chuyến bay tức thời khác; phát luồng viễn trắc trực tiếp lên Trung tâm điều hành, Điều hành bay và Buồng lái 3D.",
                },
                {
                    status: "charging",
                    code: "charging",
                    meaning: "Tàu bay đang cắm sạc phục hồi năng lượng pin tại bãi đáp Vertiport.",
                    impact: "Tạm loại khỏi danh sách cất cánh tức thời cho tới khi sạc xong và chuyển về Sẵn sàng (hoặc sau thời gian dừng sạc quy định của chặng).",
                },
                {
                    status: "maintenance",
                    code: "maintenance",
                    meaning:
                        "Tàu bay đang dừng bay để bảo dưỡng định kỳ, thay pin hoặc kiểm tra kỹ thuật sau sự cố.",
                    impact: "Chặn hoàn toàn việc nộp Flight Plan mới, thực thi Mission và điều chuyển Fleet trên phương tiện này cho đến khi kỹ thuật viên mở lại Sẵn sàng.",
                },
                {
                    status: "offline",
                    code: "offline",
                    meaning:
                        "Bộ truyền viễn trắc trên tàu đang tắt nguồn hoặc mất nhịp tim (heartbeat).",
                    impact: "Không thể nhận lệnh điều khiển C2 trực tuyến cho tới khi thiết bị tại Connectivity báo Trực tuyến (Online) hoặc bật phiên Simulation.",
                },
                {
                    status: "retired",
                    code: "retired",
                    meaning:
                        "Tàu bay đã loại biên vĩnh viễn khỏi đội khai thác (do Admin thực hiện).",
                    impact: "Ẩn khỏi mọi ô chọn phân công bay và thống kê đội tàu khả dụng, nhưng giữ nguyên liên kết trong lịch sử chuyến bay và Replay Dossier cũ.",
                },
                {
                    status: "cta2063_verified",
                    code: "cta2063_verified / vn_reg_verified",
                    meaning:
                        "Nhãn chứng nhận phương tiện đã khai báo hợp lệ số sê-ri chuẩn CTA-2063-A và mã đăng ký quốc gia.",
                    impact: "Hiển thị tại cột định danh trên bảng Drone; nếu thiếu hoặc sai chuẩn sẽ báo Chưa định danh (ID unverified) để rà soát trước khi xin phép bay.",
                },
            ],
        },
        connectivity: {
            title: "4. Kết nối thiết bị & Chứng thư PKI (Connectivity)",
            lead: "Phân hệ Kết nối thiết bị gắn kết phần cứng truyền tin trên tàu bay, trạm mặt đất GCS hoặc cầu nối PX4 SITL với hồ sơ Drone, cấp phát chứng thư số X.509 mTLS 90 ngày và điều khiển tần số gửi gói tin viễn trắc.",
            ctaLabel: "Kết nối thiết bị",
            stepsHeading: "Gắn thiết bị & cấp chứng thư X.509",
            steps: [
                {
                    title: "Đăng ký mã thiết bị và gắn với Drone",
                    detail: "Mở Operations > Connectivity và bấm Register Device. Chọn tàu bay Drone cần liên kết và nhập Mã thiết bị (đặt PX4-1 để ánh xạ tự động với MAVLink v2 MAV_SYS_ID=1, PX4-2 cho sysId=2 hoặc cấu hình metadata mavlinkSystemId).",
                    result: "Định tuyến chính xác mọi bản tin viễn trắc UDP/HTTPS về đúng hồ sơ Drone và chuyến bay đang mở.",
                },
                {
                    title: "Cấp mới hoặc xoay vòng chứng thư X.509 mTLS 90 ngày",
                    detail: "Mở menu thao tác dòng > X.509 Certificate để sinh chứng thư khóa RSA-2048 ký bởi UTM Root CA, kiểm tra mã vân tay SHA-256, hạn hiệu lực hoặc tải chứng chỉ gốc Root CA về nạp cho thiết bị.",
                    result: "Thiết lập xác thực hai chiều mTLS an toàn mà không cần lưu mật khẩu tĩnh trên drone.",
                },
                {
                    title: "Điều chỉnh Chế độ tần số viễn trắc (Telemetry Mode)",
                    detail: "Chọn Idle (chờ dưới đất), Normal (1 Hz bay bằng), Enhanced (2 Hz tiếp cận bãi đáp) hoặc Emergency (10 Hz khi có cảnh báo/sự cố) tùy giai đoạn khai thác.",
                    result: "Hệ thống cập nhật ngay chu kỳ gửi báo cáo vị trí cho thiết bị mà không cần khởi động lại phiên.",
                },
                {
                    title: "Gửi Ping Heartbeat hoặc Thu hồi (Revoke) thiết bị mất an toàn",
                    detail: "Bấm Ping Heartbeat để đo phản hồi tức thời của thiết bị, hoặc bấm Revoke ngay khi phát hiện thất lạc phần cứng hay nghi ngờ lộ khóa riêng.",
                    result: "Chứng thư bị thu hồi sẽ bị cổng Telemetry từ chối kết nối ngay lập tức.",
                },
            ],
            refHeading: "Tần suất viễn trắc & trạng thái",
            fields: [
                {
                    field: "Mã thiết bị & Ánh xạ MAVLink (deviceCode, mavlinkSystemId)",
                    rule: "Mã duy nhất (ví dụ PX4-1 -> sysId 1)",
                    purpose:
                        "Ánh xạ luồng gói tin MAVLink v2 qua cổng UDP :14540 hoặc cổng OEM về đúng UUID của Drone và tự động nhường quyền ưu tiên so với luồng giả lập Simulation.",
                },
                {
                    field: "Chế độ tần số: Idle / Normal / Enhanced / Emergency",
                    rule: "0.2 Hz chờ | 1 Hz hành trình | 2 Hz tiếp cận | 10 Hz khẩn cấp",
                    purpose:
                        "Tiết kiệm pin và băng thông 4G/RF khi đỗ chờ hoặc bay thẳng ổn định, đồng thời nâng mật độ lấy mẫu lên 2-10 lần/giây khi tiếp cận bãi đỗ hoặc giải tỏa va chạm.",
                },
                {
                    field: "Chứng thư số X.509 & Vân tay SHA-256",
                    rule: "RSA-2048 · Hiệu lực 90 ngày",
                    purpose:
                        "Định danh mật mã riêng cho từng thiết bị vật lý, cho phép xoay vòng định kỳ hoặc thu hồi độc lập từng máy mà không ảnh hưởng tới phần còn lại của đội bay.",
                },
            ],
            statuses: [
                {
                    status: "online",
                    code: "online",
                    meaning:
                        "Thiết bị đang duy trì nhịp tim (heartbeat) và truyền viễn trắc hợp lệ trong ngưỡng thời gian thực.",
                    impact: "Sẵn sàng nhận lệnh điều khiển C2 trực tuyến và tính toán tuân thủ hành lang 4D Conformance.",
                },
                {
                    status: "connecting",
                    code: "connecting",
                    meaning:
                        "Đang bắt tay xác thực mTLS hoặc khởi tạo phiên đồng bộ MAVLink ban đầu.",
                    impact: "Chờ chuyển hẳn sang Trực tuyến (Online) trước khi phát lệnh cất cánh (Takeoff).",
                },
                {
                    status: "offline",
                    code: "offline",
                    meaning:
                        "Quá thời gian chờ mà hệ thống không nhận được gói tin nhịp tim từ thiết bị.",
                    impact: "Nếu mất kết nối khi tàu đang bay, hệ thống kích hoạt cảnh báo Signal Weak / Signal Lost và quy trình tự xử lý mất liên kết C2.",
                },
                {
                    status: "revoked",
                    code: "revoked",
                    meaning:
                        "Chứng thư số X.509 của thiết bị đã bị quản trị viên thu hồi hiệu lực.",
                    impact: "Chặn toàn bộ quyền đẩy dữ liệu viễn trắc và kênh lệnh của chứng thư cũ cho đến khi được cấp lại chứng thư mới.",
                },
            ],
        },
    },
};
