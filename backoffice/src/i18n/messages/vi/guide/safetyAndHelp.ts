import type { enGuideSafetyAndHelp } from "../../en/guide/safetyAndHelp";

export const viGuideSafetyAndHelp: typeof enGuideSafetyAndHelp = {
    safetySimulationSection: {
        heading: "Điều hành C2 Trực tuyến, An toàn 4D, Khẩn cấp & PX4 SITL",
        lead: "Giám sát lưu lượng đang bay qua hành lang tuân thủ 4D Conformance và bảng lệnh C2 trực tiếp, giải tỏa xung đột CPA dự báo sớm, vận hành quy trình cứu nạn Supervised/Auto và tích hợp Simulation, PX4 SITL hoặc cầu nối OEM.",
        c2: {
            title: "1. Đài Điều hành bay, Buồng lái 3D & Lệnh C2 (Control Center & Cockpit)",
            lead: "Điều hành viên theo dõi đồng thời nhiều chuyến bay trên Điều hành bay hoặc mở Buồng lái 3D nền tối cho từng tàu bay để đọc đồng hồ HUD độ tương phản cao và phát lệnh C2 chuyên sâu.",
            ctaLabel: "Điều hành bay",
            stepsHeading: "Giám sát viễn trắc & phát lệnh C2",
            steps: [
                {
                    title: "Khóa mục tiêu trên Operations Radar hoặc mở Buồng lái 3D",
                    detail: "Chọn chuyến bay đang Hoạt động hoặc Đã cấp phép tại khung Live Telemetry trong Điều hành bay (hoặc nhấp thẳng vào biểu tượng drone trên bản đồ), hoặc mở Flight Cockpit từ danh sách Chuyến bay.",
                    result: "Kết nối luồng viễn trắc thời gian thực và kích hoạt chế độ bám camera Follow UAV khi cần.",
                },
                {
                    title: "Đọc 4 đồng hồ bay, trạng thái đường truyền và tuân thủ 4D",
                    detail: "Theo dõi Độ cao AGL so với trần cấp phép, Tốc độ mặt đất (m/s và km/h), Dung lượng pin (vàng thận trọng <= 40%, đỏ nguy cấp < 20%), Hướng mũi bay (0°-359°), độ tươi tín hiệu C2 và sai lệch hành lang ngang/đứng.",
                    result: "Xác nhận tình trạng kỹ thuật và biên an toàn SLA trước khi can thiệp điều hướng.",
                },
                {
                    title: "Phát lệnh điều khiển C2 kèm hộp thoại xác nhận an toàn",
                    detail: "Sử dụng bảng Flight Control hoặc tab Tactical C2 trong Cockpit để gửi lệnh Takeoff, Hover, Pause, Resume, bay tới điểm Goto, đổi độ cao Set Altitude, quay về trạm RTH, hạ cánh tại chỗ Land hoặc cắt khẩn cấp ESTOP.",
                    result: "Các lệnh tác động mạnh (Land, RTH, ESTOP) bắt buộc xác nhận hai bước để chống bấm nhầm.",
                },
                {
                    title: "Theo dõi phản hồi COMMAND_ACK tại bảng Recent Commands",
                    detail: "Quan sát trạng thái lệnh chuyển từ Chờ duyệt (Pending), Đã gửi (Sent) sang Đã nhận (Acked) và Hoàn tất (Completed) khi autopilot hoặc cầu nối PX4 thực thi xong.",
                    result: "Ghi nhật ký kiểm toán lệnh C2 gắn trực tiếp vào hồ sơ Replay Dossier của chuyến bay.",
                },
            ],
            conformanceHeading: "Tuân thủ hành lang 4D & trạng thái",
            conformanceFields: [
                {
                    field: "Sai lệch ngang hành lang (XTE, mét)",
                    rule: "Đối chiếu với corridorRadiusM của Flight",
                    purpose:
                        "Khoảng cách vuông góc theo phương ngang từ tọa độ GNSS thực tế tới tâm đoạn đường bay đã duyệt; vượt quá corridorRadiusM sẽ kích hoạt cảnh báo lệch tuyến.",
                },
                {
                    field: "Độ lệch cao độ & Ngưỡng cảnh báo pin",
                    rule: "Đối chiếu altitudeBufferM · Pin <=40% / <20%",
                    purpose:
                        "Đo chênh lệch độ cao thực tế so với cao độ chặng bay và tự động bật cảnh báo pin yếu/nguy cấp trước khi cạn quỹ Wh dự phòng.",
                },
                {
                    field: "Tỷ lệ tuân thủ SLA (%)",
                    rule: "Số khung đúng tuyến / Tổng số khung đang bay",
                    purpose:
                        "Đánh giá chất lượng bám hành lang xuyên suốt chuyến bay phục vụ hậu kiểm sau khi hạ cánh.",
                },
            ],
            conformanceStates: [
                {
                    status: "conforming",
                    code: "conforming / conformant",
                    meaning:
                        "Vị trí ngang và độ cao của tàu bay nằm hoàn toàn trong bán kính corridorRadiusM và biên altitudeBufferM.",
                    impact: "Hiển thị nhãn xanh Đúng tuyến; không cần ATC can thiệp chỉnh hướng.",
                },
                {
                    status: "non_conforming",
                    code: "non_conforming",
                    meaning:
                        "Tàu bay trôi vượt ngưỡng XTE ngang hoặc lệch khỏi dải trần/sàn độ cao cho phép.",
                    impact: "Phát cảnh báo tức thời cho Phi công và ATC; nếu kéo dài quá thời gian quy định sẽ leo thang thành cảnh báo khẩn cấp.",
                },
                {
                    status: "contingent",
                    code: "contingent",
                    meaning:
                        "Tàu bay đang thực thi lộ trình chuyển hướng dự phòng, quay về trạm RTH hoặc hạ cánh an toàn đã duyệt.",
                    impact: "Thông báo cho lưu lượng xung quanh biết tàu đang bay dự phòng và tắt cảnh báo lệch tuyến giả.",
                },
            ],
            commandsHeading: "Lệnh C2 & vòng đời phản hồi",
            commandFields: [
                {
                    field: "Takeoff / Land / RTH (takeoff, land, rtl)",
                    rule: "Nhóm lệnh cất cánh, hạ cánh & quay về",
                    purpose:
                        "Phát lệnh cất cánh cho chuyến đã cấp phép, hạ cánh thẳng đứng tại tọa độ hiện tại hoặc hủy lộ trình quay về Home/Departure Hub.",
                },
                {
                    field: "Hover / Pause / Resume / Goto / Set Altitude",
                    rule: "Nhóm lệnh điều hướng tách giãn chiến thuật",
                    purpose:
                        "Giữ vị trí treo tại chỗ trên không, tiếp tục hành trình hoặc đổi độ cao/tọa độ để giải tỏa xung đột theo huấn lệnh ATC.",
                },
                {
                    field: "Emergency Stop (emergency_stop / ESTOP)",
                    rule: "Xác nhận bắt buộc · Cắt khẩn cấp tối cao",
                    purpose:
                        "Ngắt động cơ / kích hoạt cơ chế dừng khẩn cấp cuối cùng khi có nguy cơ va chạm tức thời mà Land hay RTH không kịp xử lý.",
                },
            ],
            commandStatuses: [
                {
                    status: "pending",
                    code: "pending -> sent",
                    meaning: "Lệnh đã được hệ thống ghi nhận hợp lệ và chuyển xuống thiết bị.",
                    impact: "Hiển thị trạng thái đang truyền lệnh tại danh sách Recent Commands.",
                },
                {
                    status: "acknowledged",
                    code: "acknowledged -> executing",
                    meaning:
                        "Autopilot hoặc cầu nối PX4 đã trả về gói tin MAVLink COMMAND_ACK (#77) xác nhận đang thực thi.",
                    impact: "Khẳng định đường truyền C2 hai chiều hoạt động thông suốt.",
                },
                {
                    status: "completed",
                    code: "completed",
                    meaning:
                        "Thao tác điều khiển (đạt độ cao mới, giữ treo ổn định hoặc chạm đất) đã hoàn tất.",
                    impact: "Đóng vòng đời lệnh trong nhật ký kiểm toán.",
                },
                {
                    status: "failed",
                    code: "failed / cancelled",
                    meaning:
                        "Autopilot từ chối thực thi, quá hạn chờ ACK do đứt sóng hoặc lệnh bị thay thế bởi lệnh ưu tiên cao hơn.",
                    impact: "Bật thông báo lỗi để điều hành viên gửi lại lệnh hoặc kích hoạt quy trình Khẩn cấp.",
                },
            ],
        },
        conflicts: {
            title: "2. Dự báo 4D Foresight & Giải tỏa Xung đột (Conflicts)",
            lead: "Bộ dự báo 4D Foresight nội suy quỹ đạo tương lai (3, 5 và 10 phút tới) nhằm tính Điểm tiếp cận gần nhất (CPA), Thời gian tới CPA (TCPA) và xác định tàu bay phải nhường đường theo quy tắc ICAO/EASA SERA.3210 trước khi xảy ra mất phân cách.",
            ctaLabel: "Xung đột không phận",
            stepsHeading: "Phát hiện & giải tỏa xung đột",
            steps: [
                {
                    title: "Bật dự báo 4D Foresight hoặc bấm Run Airspace Scan",
                    detail: "Bật công tắc 4D Foresight trên bản đồ Trung tâm điều hành để kéo thanh trượt dự báo 3m / 5m / 10m, hoặc mở Safety & Weather > Conflicts và bấm Run Airspace Scan để quét toàn bộ lưu lượng ngay lập tức.",
                    result: "Phát hiện sớm các cặp chuyến bay vi phạm cự ly phân cách ngang/đứng và các trường hợp xâm phạm vùng cấm.",
                },
                {
                    title: "Chọn xung đột để định vị điểm CPA và quy tắc nhường đường SERA.3210",
                    detail: "Nhấp vào dòng xung đột đang mở để đưa camera 3D tới đúng tọa độ CPA, đọc khoảng cách phân cách dự kiến, đồng hồ TCPA và quy tắc SERA.3210 (ưu tiên tàu có người lái, bay nhiệm vụ đặc biệt, đối đầu cả hai rẽ phải, giao cắt nhường bên phải, tàu vượt nhường đường).",
                    result: "Chỉ định rõ chiếc tàu bay nào có nghĩa vụ đổi hướng nhường đường.",
                },
                {
                    title: "Bấm Acknowledge và xem trước phương án từ Tactical Advisor",
                    detail: "Bấm Acknowledge để xác nhận kiểm soát viên đã tiếp nhận xử lý, sau đó mở hộp thoại Resolve / Air Traffic Director để xem trước trên không gian 4D các phương án đề xuất (Hover chờ, Đổi độ cao, Giảm tốc, Đổi tuyến hoặc Quay về trạm).",
                    result: "Kiểm chứng quỹ đạo mới đã tách giãn an toàn trước khi phát lệnh thật.",
                },
                {
                    title: "Áp dụng phương án giải tỏa và lưu lịch sử kiểm toán",
                    detail: "Xác nhận phương án tối ưu để hệ thống tự động gửi lệnh C2 tương ứng xuống tàu bay nhường đường kèm ghi chú của ATC.",
                    result: "Chuyển xung đột sang Đang xử lý / Đã xử lý và lưu vào bảng Resolved History.",
                },
            ],
            statusesHeading: "Mức độ & trạng thái xung đột",
            statuses: [
                {
                    status: "critical",
                    code: "emergency / critical / warning",
                    meaning:
                        "Mức độ nguy cấp được tính từ cự ly CPA dự kiến và quỹ thời gian TCPA còn lại.",
                    impact: "Mức Nguy cấp và Khẩn cấp bật thanh cảnh báo đầu trang và đẩy lên đầu hàng đợi ATC.",
                },
                {
                    status: "detected",
                    code: "detected -> notified",
                    meaning: "Hệ thống vừa phát hiện nguy cơ mất phân cách theo thời gian thực.",
                    impact: "Tăng bộ đếm huy hiệu trên menu Xung đột và vẽ vòng cảnh báo CPA trên bản đồ 3D.",
                },
                {
                    status: "acknowledged",
                    code: "acknowledged -> resolving",
                    meaning:
                        "Kiểm soát viên đã tiếp nhận tình huống và đã phát lệnh C2 điều chỉnh quỹ đạo tách giãn.",
                    impact: "Theo dõi quá trình phục hồi cự ly phân cách thực tế giữa hai tàu bay.",
                },
                {
                    status: "resolved",
                    code: "resolved / dismissed",
                    meaning:
                        "Khoảng cách phân cách ngang và đứng đã trở lại ngưỡng an toàn (hoặc cảnh báo được đóng kèm lý do hợp lệ).",
                    impact: "Gỡ vòng cảnh báo trên bản đồ và chuyển bản ghi sang danh sách lịch sử đã giải quyết.",
                },
            ],
        },
        emergency: {
            title: "3. Ứng phó Khẩn cấp, Chế độ Failsafe & Hộp đen (Emergency)",
            lead: "Phân hệ Ứng phó khẩn cấp điều phối quy trình cứu nạn tự động hoặc có giám sát cho 17 nhóm sự cố (pin, mất sóng C2, mất GNSS, hỏng động cơ, vi phạm vùng cấm, nguy cơ va chạm, thời tiết, lỗi Remote ID), lệnh chế tài của nhà chức trách và phát lại hộp đen từng khung thời gian.",
            ctaLabel: "Ứng phó khẩn cấp",
            stepsHeading: "Quy trình xử lý sự cố & hộp đen",
            steps: [
                {
                    title: "Chọn chế độ Supervised Mode hoặc Autonomous Safety Mode",
                    detail: "Trên thanh tiêu đề trang Emergency (Admin / ATC), bật Supervised Mode khi muốn người điều hành duyệt xác nhận trước khi gửi lệnh cứu nạn, hoặc chuyển sang Auto Mode để hệ thống tự phát lệnh RTH/LAND tức thời.",
                    result: "Thiết lập cơ chế kiểm soát lệnh failsafe trên toàn mạng lưới.",
                },
                {
                    title: "Xác nhận hoặc từ chối lệnh Chờ xác nhận trước khi hết đếm ngược",
                    detail: "Khi phát sinh sự cố trong Supervised Mode, kiểm tra hành động đề xuất (RTH, LAND, HOVER, DIVERT, DESCEND, CLIMB, ESTOP) và bấm Confirm hoặc Reject trước khi đồng hồ đếm ngược về 0.",
                    result: "Nếu hết thời gian chờ mà chưa có thao tác tay, hệ thống thực thi quy tắc dự phòng an toàn theo cấu hình Protocol.",
                },
                {
                    title: "Tùy chỉnh bảng quy trình Protocols theo từng loại hỏng hóc",
                    detail: "Mở bảng Protocols (Admin / ATC) để đặt lệnh phản ứng mặc định và số giây chờ xác nhận riêng cho từng loại sự cố (ví dụ battery_critical, signal_lost, motor_failure, gps_lost).",
                    result: "Chuẩn hóa kịch bản ứng phó phù hợp với quy chế an toàn khai thác.",
                },
                {
                    title: "Tua lại Hộp đen (Blackbox Replay) và kết luận nguyên nhân gốc",
                    detail: "Vào Incident History, chọn một sự cố để kéo thanh trượt Flight Blackbox Replay xem lại từng khung tọa độ/độ cao/pin 3D, kiểm tra cấp thẩm quyền / mức chế tài (thu hồi phép bay, đình chỉ bay, cưỡng chế hạ cánh) và lưu Nguyên nhân gốc (thiết bị, thời tiết, lỗi phi công, phần mềm, tác nhân ngoài).",
                    result: "Cập nhật báo cáo Xu hướng sự cố phục vụ bảo dưỡng phòng ngừa.",
                },
            ],
            statusesHeading: "Trạng thái sự cố & chế tài",
            statuses: [
                {
                    status: "pending_confirmation",
                    code: "pending_confirmation",
                    meaning:
                        "Sự cố ở chế độ Supervised đang đếm ngược chờ điều hành viên bấm Confirm hoặc Reject.",
                    impact: "Hiển thị thẻ xác nhận khẩn trên cả trang Emergency và thanh cảnh báo đầu trang.",
                },
                {
                    status: "active",
                    code: "active -> executing",
                    meaning:
                        "Sự cố đang diễn ra và tàu bay đang thực thi lệnh cứu nạn (như RTH hoặc hạ cánh khẩn).",
                    impact: "Tự động nâng tần số gửi viễn trắc lên mức Emergency 10 Hz và khóa sửa lộ trình thường.",
                },
                {
                    status: "escalated",
                    code: "escalated / forced_landing",
                    meaning:
                        "Sự cố bồi thêm lỗi thứ cấp, quá hạn phục hồi hoặc có lệnh cưỡng chế hạ cánh từ cơ quan quản lý.",
                    impact: "Kích hoạt hạ cánh bắt buộc và khoanh vùng phong tỏa khẩn cấp xung quanh vị trí tàu gặp nạn.",
                },
                {
                    status: "resolved",
                    code: "resolved / rejected",
                    meaning:
                        "Tàu bay đã tiếp đất an toàn và hoàn tất biên bản nguyên nhân gốc (hoặc đóng cảnh báo thử nghiệm).",
                    impact: "Lưu trữ trọn bộ khung dữ liệu hộp đen và giải phóng bộ đếm cảnh báo khẩn cấp.",
                },
            ],
        },
        simOem: {
            title: "4. Mô phỏng 4D, Kết nối PX4 / Gazebo SITL & Cổng OEM",
            lead: "Diễn tập trọn vẹn quy trình bay không cần phần cứng thật qua dịch vụ Simulation tích hợp, kết nối trực tiếp bộ lái PX4 SITL + Gazebo qua MAVLink v2 UDP :14540, hoặc cấp khóa API có phân quyền cho hệ thống đối tác OEM.",
            openSimulation: "Mở Mô phỏng",
            openConnectivity: "Mở Kết nối thiết bị",
            openDeveloper: "Mở Cổng OEM",
            stepsHeading: "Chạy mô phỏng, tiêm lỗi & kiểm chuẩn",
            steps: [
                {
                    title: "Khởi chạy phiên Simulation trên Kế hoạch bay đã cấp phép",
                    detail: "Mở Operations > Simulation, bấm Launch Simulation, chọn chuyến bay ở trạng thái Đã cấp phép (Authorized) và đặt tốc độ bay, hệ số tua thời gian (x) cùng % pin ban đầu.",
                    result: "Phát luồng viễn trắc 4D thời gian thực lên Trung tâm điều hành, Điều hành bay và bộ kiểm tra an toàn như tàu thật.",
                },
                {
                    title: "Tiêm 5 kịch bản lỗi (Fault Injection) hoặc bật/tắt thiết bị ảo",
                    detail: "Mở phiên đang chạy (Running) để tiêm lỗi thử nghiệm (GPS Failure, Battery Drain, C2 Link Lost, Motor Failure, Geofence Breach), hoặc sang tab Virtual Devices để bật/tắt nguồn thiết bị ảo.",
                    result: "Kiểm tra toàn diện chuỗi phản ứng Cảnh báo, Conformance và Failsafe khẩn cấp mà không gây rủi ro phần cứng.",
                },
                {
                    title: "Chạy kiểm chuẩn Monte Carlo 4D Foresight tại tab Benchmark",
                    detail: "Chuyển sang tab Benchmark để chạy đối sánh 4 chế độ giải tỏa (BASELINE, ACAS_ONLY, TWO_LAYER_DETERMINISTIC và TWO_LAYER_HYBRID_AI).",
                    result: "Xuất bộ chỉ số thống kê an toàn phân cách ở mật độ bay cao.",
                },
                {
                    title: "Kết nối PX4 SITL ngoài hoặc cấp khóa X-API-Key cho đối tác OEM",
                    detail: "Với PX4 + Gazebo, đăng ký mã thiết bị PX4-1 tại Connectivity và trỏ luồng MAVLink UDP về cổng :14540. Với đối tác hãng thứ ba, vào Platform > Developer (chỉ Admin) để tạo khóa API theo phạm vi (telemetry:write, drone:register, status:read) và thử nghiệm ngay trên API Playground.",
                    result: "Khi có gói tin MAVLink trực tiếp, Simulation tự động nhường luồng để không ghi đè dữ liệu vật lý của PX4.",
                },
            ],
            px4Heading: "Kết nối PX4 SITL & cổng OEM",
            sitlSpecHeading: "Kết nối MAVLink v2 / PX4 SITL & Cổng OEM",
            sitlSpecs: [
                { label: "Cổng MAVLink UDP", value: "UDP :14540" },
                { label: "Ánh xạ hệ thống", value: "PX4-1 / MAV_SYS_ID=1" },
                { label: "Nguồn viễn trắc", value: 'source = "mavlink"' },
                { label: "Xác nhận lệnh", value: "COMMAND_ACK (#77)" },
            ],
            sitlFields: [
                {
                    field: "Quy tắc tự động nhường luồng PX4",
                    rule: 'source = "mavlink" ưu tiên hơn giả lập',
                    purpose:
                        "Ngay khi có luồng MAVLink v2 thật trên cổng UDP :14540 của Drone đã liên kết, chế độ Simulation tự động nhường quyền để không gây xung đột tọa độ.",
                },
                {
                    field: "Phạm vi quyền khóa OEM (X-API-Key)",
                    rule: "telemetry:write · drone:register · status:read",
                    purpose:
                        "Giới hạn quyền tối thiểu cho từng cầu nối hãng sản xuất; chuỗi khóa đầy đủ chỉ hiển thị đúng một lần khi tạo và có thể bấm Revoke thu hồi tức thời.",
                },
            ],
            simStatuses: [
                {
                    status: "running",
                    code: "running",
                    meaning:
                        "Bộ giả lập đang tính toán chuyển động Waypoint 4D, mức sụt pin và kịch bản lỗi theo thời gian thực.",
                    impact: "Phát viễn trắc thời gian thực và nhận lệnh điều khiển C2 từ Điều hành bay.",
                },
                {
                    status: "paused",
                    code: "paused",
                    meaning:
                        "Tạm đóng băng đồng hồ mô phỏng và giữ nguyên vị trí tàu bay tại tọa độ hiện hành.",
                    impact: "Cho phép bấm Resume chạy tiếp mà không mất tiến độ chặng bay.",
                },
                {
                    status: "stopped",
                    code: "stopped / completed",
                    meaning:
                        "Phiên giả lập đã được người dùng bấm dừng hoặc tàu bay giả lập đã đáp tới trạm đích.",
                    impact: "Ngắt luồng phát viễn trắc giả lập và lưu tóm tắt kết quả phiên.",
                },
            ],
        },
    },
    contextualHelp: {
        openHelp: "Mở hướng dẫn màn hình",
        closeHelp: "Đóng ngăn hướng dẫn",
        operatingRoles: "Vai trò",
        yourRoleTag: "Vai trò của bạn",
        operationalSteps: "Thao tác chính",
        mapShortcutsTitle: "Điều khiển bản đồ",
        openFullGuide: "Mở tài liệu {section}",
        routeLabel: "Đường dẫn",
        mapShortcuts: {
            pan: { gesture: "Kéo chuột trái", action: "Di chuyển bản đồ" },
            zoom: { gesture: "Con lăn / Chuột phải", action: "Phóng to / thu nhỏ" },
            orbitTilt: { gesture: "Ctrl + kéo / Giữ con lăn", action: "Xoay và nghiêng 3D" },
            selectEntity: { gesture: "Nhấp trái", action: "Xem chi tiết đối tượng" },
            modeSwitch: { gesture: "3D | 2D", action: "Đổi góc nhìn 3D / 2D" },
        },
        topics: {
            dashboard: {
                title: "Trung tâm điều hành",
                purpose: "Theo dõi chuyến bay đang hoạt động, sức chứa Hub, xung đột và bản đồ 3D.",
                steps: [
                    "Nhấp vào ô KPI để mở nhanh Chuyến bay, Trạm Hub, Drone hoặc Xung đột.",
                    "Dùng thanh bản đồ để bật 4D Foresight, chuyển 3D/2D hoặc đặt lại góc nhìn.",
                    "Chọn tàu bay trên bản đồ để xem viễn trắc và trạng thái chuyến bay.",
                ],
            },
            controlCenter: {
                title: "Điều hành bay & Lệnh C2",
                purpose: "Giám sát chuyến bay trên radar và phát lệnh điều khiển C2.",
                steps: [
                    "Chọn chuyến bay ở cột Live Telemetry hoặc nhấp vệt bay trên radar.",
                    "Bật hoặc tắt lớp Follow UAV, Airspace, Hubs và ADS-B ở đầu bản đồ.",
                    "Kiểm tra tín hiệu C2 và sai lệch XTE trước khi phát lệnh.",
                    "Gửi lệnh Takeoff, Hover, RTH, Land hoặc ESTOP và theo dõi COMMAND_ACK.",
                ],
            },
            connectivity: {
                title: "Kết nối thiết bị",
                purpose:
                    "Đăng ký thiết bị viễn trắc hoặc cầu nối PX4, cấp chứng thư X.509 và chỉnh tần suất gửi.",
                steps: [
                    "Bấm Register Device, chọn Drone liên kết và nhập mã thiết bị (như PX4-1).",
                    "Mở X.509 Certificate ở thao tác dòng để cấp hoặc xoay vòng khóa 90 ngày.",
                    "Chỉnh Telemetry Mode (Idle, 1 Hz, 2 Hz, 10 Hz) hoặc gửi Ping Heartbeat.",
                ],
            },
            simulation: {
                title: "Mô phỏng chuyến bay",
                purpose: "Chạy chuyến bay giả lập từ kế hoạch đã duyệt, tiêm lỗi và kiểm chuẩn 4D.",
                steps: [
                    "Bấm Launch Simulation, chọn chuyến bay đã cấp phép và đặt tốc độ, pin đầu.",
                    "Mở phiên đang chạy để tiêm lỗi GPS, pin, mất sóng C2, động cơ hoặc vùng cấm.",
                    "Dùng tab Virtual Devices để bật hoặc tắt nguồn thiết bị mô phỏng.",
                    "Chuyển sang tab Benchmark để chạy đối sánh Monte Carlo 4D Foresight.",
                ],
            },
            missions: {
                title: "Quản lý nhiệm vụ",
                purpose: "Quản lý mẫu nhiệm vụ nhiều chặng, lịch khởi hành và điều phối đội bay.",
                steps: [
                    "Lọc theo mã, tên hoặc trạng thái, hoặc bấm New Mission để tạo tuyến mới.",
                    "Bấm Execute Mission để xem trước chặng bay, biên pin và vùng trời đi qua.",
                    "Chọn gán drone tự động hoặc thủ công, bật Auto-Split nếu cần rồi khởi chạy.",
                ],
            },
            missionEditor: {
                title: "Trình soạn thảo Nhiệm vụ 3D",
                purpose:
                    "Thiết kế tuyến bay 3D giữa các Hub, thêm điểm sạc và kiểm tra mặt cắt độ cao.",
                steps: [
                    "Nhập thông tin nhiệm vụ, chọn Trạm đi/đến và cấu hình chế độ VLOS/BVLOS.",
                    "Dùng Add, Draw hoặc Hub-to-Hub trên thanh bản đồ để đặt các điểm bay.",
                    "Kiểm tra biểu đồ Altitude Profile bên dưới để tránh cắt trần hoặc sàn không phận.",
                    "Mở tab Waypoints để thêm trạm dừng hoặc chạy Auto-Plan rồi lưu hay thực thi.",
                ],
            },
            flights: {
                title: "Quản lý chuyến bay",
                purpose: "Theo dõi chuyến bay từ dự kiến, đã cấp phép, đang bay đến hoàn thành.",
                steps: [
                    "Lọc danh sách theo số hiệu, mã drone, trạm Hub hoặc trạng thái.",
                    "Bấm New Flight Plan để lập kế hoạch bay 4D và khung giờ.",
                    "Mở chuyến chờ duyệt để kiểm tra tính khả thi và SORA v2.5 trước khi cấp phép.",
                    "Mở Flight Cockpit khi đang bay hoặc Replay Dossier sau khi hạ cánh.",
                ],
            },
            flightEditor: {
                title: "Trình lập Kế hoạch bay",
                purpose:
                    "Tạo hoặc sửa kế hoạch bay 4D, kiểm tra tính khả thi và gửi ATC phê duyệt.",
                steps: [
                    "Chọn Drone, Trạm đi, Trạm đến, Pilot ID và biên hành lang an toàn.",
                    "Đặt điểm bay trên bản đồ và đối chiếu biểu đồ mặt cắt độ cao.",
                    "Thiết lập khung giờ cất cánh và hạ cánh 4D trong tab Schedule.",
                    "Lưu kế hoạch, xem kiểm tra Briefing và chờ ATC cấp phép.",
                ],
            },
            flightDetail: {
                title: "Chi tiết & Replay Chuyến bay",
                purpose:
                    "Xem tính khả thi, rủi ro SORA và cấp phép ATC, hoặc phát lại hộp đen sau bay.",
                steps: [
                    "Kiểm tra kết quả Feasibility và điểm SORA v2.5 trước khi cấp phép hay cất cánh.",
                    "Mở Briefing để xem thời tiết, lưu lượng ADS-B, NOTAM và vùng hạn chế.",
                    "Mở Flight Cockpit để theo dõi HUD và gửi lệnh C2 cho chuyến đang bay.",
                    "Dùng Replay Dossier và tab Audit sau hạ cánh để tua lại dữ liệu và lệnh.",
                ],
            },
            flightCockpit: {
                title: "Buồng lái tác chiến 3D",
                purpose:
                    "Giám sát chuyên sâu một tàu bay bằng HUD nền tối, chỉ số 4D SLA và lệnh C2.",
                steps: [
                    "Theo dõi sai lệch XTE, lệch độ cao, tín hiệu C2 và cảnh báo trên thanh đỉnh.",
                    "Bật hoặc tắt Follow UAV, Fit Route, Airspace, Hubs và ADS-B ở thanh đỉnh.",
                    "Dùng tab Telemetry, Tactical C2 và Safety để đổi độ cao, tốc độ hoặc điểm GOTO.",
                    "Cấp phép nhanh (ATC/Admin) hoặc kích hoạt Abort khi biên an toàn giảm.",
                ],
            },
            fleet: {
                title: "Điều phối đội bay",
                purpose:
                    "Cân đối số lượng drone sẵn sàng giữa các Hub và chỉnh trọng số gán tự động.",
                steps: [
                    "Xem mức sử dụng bãi đáp và drone đang đỗ tại mỗi trạm trong Hub Status.",
                    "Mở Rebalancing, bấm Analyze Needs để duyệt hoặc tạo lệnh chuyển trạm.",
                    "Dùng Configuration để chọn hồ sơ mẫu hoặc chỉnh trọng số tổng bằng 100%.",
                ],
            },
            drones: {
                title: "Danh sách Drone",
                purpose:
                    "Đăng ký tàu bay UAV, thông số năng lượng, trạm gốc và định danh Remote ID.",
                steps: [
                    "Bấm Register Drone để khai báo số đăng bạ, mẫu bay, Home Hub và pin (Wh).",
                    "Mở Advanced Energy & Performance để nhập tốc độ, công suất và ngưỡng gió.",
                    "Điền mã CTA-2063-A, mã đăng ký VN và MTOW, hoặc loại biên tàu ngưng bay.",
                ],
            },
            hubs: {
                title: "Trạm bay (Vertiport Hubs)",
                purpose:
                    "Quản lý tọa độ trạm bay, trụ bảo vệ không phận, sức chứa bãi đáp và chuẩn FAA.",
                steps: [
                    "Chuyển giữa chế độ Split (bảng kèm bản đồ) và Table ở thanh tiêu đề.",
                    "Chọn một trạm để làm nổi bật trụ bảo vệ không phận và tải bãi đáp.",
                    "Bấm Add Hub hoặc Edit Specifications, chấm tọa độ bản đồ và kiểm tra kích thước bãi.",
                ],
            },
            organizations: {
                title: "Tổ chức khai thác",
                purpose: "Quản lý đơn vị khai thác UAV, đối tác và cơ quan quản lý trong hệ thống.",
                steps: [
                    "Tìm kiếm tổ chức theo tên, mã đăng ký hoặc đầu mối liên hệ.",
                    "Bấm Register Organization (Admin) để khai báo đơn vị hoặc nhà chức trách mới.",
                    "Cập nhật phân loại, liên hệ hoặc ngưng kích hoạt tổ chức khi ngừng khai thác.",
                ],
            },
            airspace: {
                title: "Không phận & Geofencing",
                purpose:
                    "Tra cứu vùng cấm NFZ, vùng hạn chế, hành lang Hub và kiểm tra cắt vùng 4D.",
                steps: [
                    "Lọc vùng trời theo mã, tên, trạng thái hoặc mức hạn chế ED-269.",
                    "Bấm Pre-Flight Check để kiểm tra tuyến 4D có cắt vùng cấm hay không.",
                    "Bấm Add Zone (Admin/ATC) để vẽ vùng 3D mới, hoặc mở dòng để xem chi tiết.",
                ],
            },
            airspaceEditor: {
                title: "Trình vẽ Không phận 3D",
                purpose:
                    "Vẽ vùng không phận 3D tròn hoặc đa giác với cao độ AGL/AMSL và chuẩn ED-269.",
                steps: [
                    "Nhập mã vùng, tên, phân loại và giới hạn độ cao Floor/Ceiling theo mét.",
                    "Chọn mốc AGL hoặc AMSL, mức hạn chế ED-269, lý do và khung giờ hiệu lực.",
                    "Mở tab Boundary, chọn Circle hoặc Polygon rồi nhấp bản đồ để vẽ biên.",
                    "Dùng Undo hoặc Clear để chỉnh đỉnh rồi lưu (Admin/ATC).",
                ],
            },
            weather: {
                title: "Thời tiết & Tin tức hàng không",
                purpose:
                    "Đánh giá thời tiết Go/No-Go tại Hub, xem METAR/TAF, NOTAM và lưu lượng ADS-B.",
                steps: [
                    "Chọn một Hub trong ma trận Go/No-Go để xem gió, tầm nhìn, QNH và dự báo.",
                    "Mở METAR / TAF / SIGMET hoặc NOTAM Board để lọc cảnh báo dọc tuyến.",
                    "Xem Live ADS-B Traffic để theo dõi độ cao và mã squawk tàu bay có người lái.",
                ],
            },
            conflicts: {
                title: "Xung đột không phận",
                purpose:
                    "Phát hiện và giải tỏa mất phân cách 4D hoặc xâm phạm vùng trời theo SERA.3210.",
                steps: [
                    "Bấm Run Airspace Scan để quét toàn bộ lưu lượng tìm vi phạm phân cách.",
                    "Chọn xung đột để định vị điểm CPA và xem tàu bay phải nhường theo SERA.3210.",
                    "Bấm Resolve để xem trước các phương án đề xuất từ Tactical Advisor.",
                    "Áp dụng phương án giải tỏa để phát lệnh C2 và lưu vào lịch sử xử lý.",
                ],
            },
            emergency: {
                title: "Ứng phó khẩn cấp",
                purpose:
                    "Xử lý sự cố UAV khẩn cấp, chế độ Supervised, quy trình tự động và hộp đen.",
                steps: [
                    "Bật Supervised Mode khi cần người điều hành duyệt trước lệnh failsafe.",
                    "Xác nhận hoặc từ chối lệnh đang chờ trước khi đồng hồ đếm ngược kết thúc.",
                    "Mở Protocols để chỉnh hành động ứng phó và thời gian chờ theo từng lỗi.",
                    "Dùng Incident History và Trends để tua hộp đen và ghi nhận nguyên nhân gốc.",
                ],
            },
            developer: {
                title: "Cổng nhà phát triển",
                purpose:
                    "Cấp khóa API cho OEM, thử nghiệm trên Playground và tải chứng thư Root CA.",
                steps: [
                    "Bấm Create API Key, chọn phạm vi quyền và sao chép ngay khóa hiển thị một lần.",
                    "Mở API Playground để gửi thử request tới gateway kèm header X-API-Key.",
                    "Vào Docs & Root CA để tải chứng thư gốc và mở tài liệu Swagger.",
                ],
            },
            settings: {
                title: "Cài đặt & Phân quyền",
                purpose:
                    "Xem quyền RBAC hiện tại, đổi ngôn ngữ EN/VI và đặt cấu hình bản đồ mặc định.",
                steps: [
                    "Kiểm tra Operator Profile và ma trận quyền RBAC ứng với vai trò của bạn.",
                    "Đổi ngôn ngữ hiển thị giữa English và Tiếng Việt cho toàn bộ giao diện.",
                    "Đặt chế độ chiếu (2D hoặc 3D) và lớp bản đồ nền mặc định.",
                ],
            },
        },
    },
};
