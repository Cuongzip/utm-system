import type { enGuideMapAndPlanning } from "../../en/guide/mapAndPlanning";

export const viGuideMapAndPlanning: typeof enGuideMapAndPlanning = {
    tacticalMapSection: {
        heading: "Bản đồ tác chiến 3D Cesium, Không phận & Khí tượng",
        lead: "Làm chủ không gian bản đồ 3D/2D Cesium dùng chung, thiết lập vùng cấm và hành lang không phận theo chuẩn EUROCAE ED-269 (AGL/AMSL), đồng thời đánh giá điều kiện thời tiết Go/No-Go, NOTAM và lưu lượng ADS-B.",
        controlsHeading: "1. Điều khiển Camera Cesium 3D/2D, HUD & Quy ước màu",
        controlsLead:
            "Mọi màn hình bản đồ đều dùng chung thanh công cụ nền tối sắc nét, tự động lưu chế độ chiếu ưa thích và thống nhất bảng màu nhận diện tác chiến.",
        gesturesSubheading: "Thao tác bản đồ & 5 lớp nền",
        colAction: "Thao tác / Nút điều khiển",
        colMode2d: "Chế độ 2D Phẳng",
        colMode3d: "Chế độ 3D Địa cầu",
        controls: {
            pan: {
                gesture: "Kéo chuột trái",
                mode2d: "Di chuyển (Pan) mặt phẳng bản đồ 2D.",
                mode3d: "Di chuyển mặt đất trên không gian 3D.",
            },
            zoom: {
                gesture: "Con lăn / Kéo chuột phải",
                mode2d: "Phóng to hoặc thu nhỏ tỷ lệ bản đồ.",
                mode3d: "Thay đổi khoảng cách camera từ toàn cảnh vùng xuống cận mặt bãi đáp.",
            },
            orbitTilt: {
                gesture: "Ctrl + Chuột trái / Giữ con lăn",
                mode2d: "Khóa góc nhìn thẳng đứng từ trên xuống.",
                mode3d: "Xoay phương vị và đổi góc nghiêng tự do để quan sát rèm độ cao.",
            },
            selectEntity: {
                gesture: "Nhấp trái vào đối tượng",
                mode2d: "Mở bảng thông tin đối tượng để xem tàu bay, tuyến bay, Hub hoặc xung đột.",
                mode3d: "Chọn trực tiếp drone 3D, cột gióng điểm bay hoặc khối hành lang.",
            },
            modeSwitch: {
                gesture: "Công tắc 3D | 2D",
                mode2d: "Chuyển sang góc nhìn phối cảnh hành lang 3D (nghiêng chuẩn 48°).",
                mode3d: "Chuyển về bản đồ phẳng 2D.",
            },
            compassTilt: {
                gesture: "La bàn & 48° | 90°",
                mode2d: "Nhấp la bàn để đưa bản đồ về chính Bắc (0°).",
                mode3d: "Đưa về chính Bắc (0°) hoặc chuyển nhanh giữa góc nghiêng 48° và đỉnh 90°.",
            },
            basemapReset: {
                gesture: "Lớp nền, Đặt lại & Esc",
                mode2d: "Chọn 1 trong 5 lớp nền (Satellite Hybrid, Satellite Clean, Tactical Dark, Light Gray, Street), căn khung vùng bay hoặc thoát toàn màn hình (Esc).",
                mode3d: "Giữ 5 lớp nền kèm công tắc OSM 3D Buildings và World Terrain khi cấu hình Cesium Ion.",
            },
        },
        colorsSubheading: "Quy ước màu không phận & tàu bay",
        colorLegend: [
            {
                field: "Khối 3D / Đa giác màu Đỏ",
                rule: "no_fly_zone · prohibited · emergency_exclusion",
                purpose:
                    "Vùng cấm bay tuyệt đối trong dải độ cao [Floor, Ceiling]; trình lập tuyến báo đỏ ZONE PENETRATION và chặn cấp phép thông thường.",
            },
            {
                field: "Khối 3D màu Cam / Vàng",
                rule: "restricted · temporary_restriction · warning",
                purpose:
                    "Vùng hạn chế hoặc cảnh báo vật cản; yêu cầu huấn lệnh phê duyệt riêng của ATC hoặc thỏa mãn điều kiện miễn trừ trước khi bay qua.",
            },
            {
                field: "Trụ tròn & Hành lang màu Xám xanh / Lam",
                rule: "hub_corridor · hub_zone · controlled",
                purpose:
                    "Hành lang dẫn đường chuẩn và trụ không phận bảo vệ đầu cuối quanh trạm Vertiport phục vụ cất/hạ cánh.",
            },
            {
                field: "Biểu tượng Tàu bay (Xanh lá / Xanh sáng / Đỏ)",
                rule: "Bình thường (pin >=20%) | Đang khóa chọn | Cảnh báo (<20% / Khẩn cấp)",
                purpose:
                    "Phản ánh tức thời tình trạng viễn trắc; tàu bay đang chọn sẽ hiện rõ vệt đuôi hành trình và đường gióng thẳng đứng xuống mặt đất.",
            },
        ],
        airspaceHeading: "2. Không phận & Geofencing chuẩn EUROCAE ED-269",
        airspaceLead:
            "Khai báo các vùng cấm bay cố định hoặc theo lịch, vùng hạn chế và hành lang Hub để mọi Nhiệm vụ và Kế hoạch bay đều được tự động kiểm tra giao cắt không gian 4 chiều.",
        openAirspaceEditor: "Mở trình sửa Không phận",
        airspaceStepsHeading: "Vẽ vùng không phận 3D & kiểm tra",
        airspaceSteps: [
            {
                title: "Chạy Pre-Flight Check hoặc mở trình vẽ Không phận 3D",
                detail: "Tại Safety & Weather > Airspace, bấm Pre-Flight Check để thử nghiệm nhanh một tuyến 4D giữa hai tọa độ có cắt vùng cấm hay không, hoặc bấm Add Zone (Admin / ATC) để tạo vùng mới.",
                result: "Mở giao diện chia đôi Bản đồ Cesium 3D và bảng thuộc tính vùng trời.",
            },
            {
                title: "Dựng hình học Hình tròn (Circle) hoặc Đa giác (Polygon)",
                detail: "Chuyển sang tab Boundary hoặc thanh công cụ trên bản đồ: chọn Circle để chấm tâm và nhập bán kính mét, hoặc chọn Polygon để chấm từ 3 đỉnh trở lên (kéo các chấm tròn trắng để sửa biên, dùng Undo / Clear khi cần vẽ lại).",
                result: "Thanh trạng thái góc dưới tính ngay diện tích vùng phủ (ha / km²) và dựng khối hộp 3D.",
            },
            {
                title: "Thiết lập Đáy (Floor), Trần (Ceiling) và Mốc cao độ (AGL vs AMSL)",
                detail: "Ở tab Details, nhập giới hạn cao độ Floor và Ceiling tính bằng mét, sau đó chọn mốc quy chiếu AGL (theo mặt đất tại chỗ) hoặc AMSL (theo mực nước biển).",
                result: "Khóa lớp không gian theo phương đứng để đối chiếu với biểu đồ Altitude Profile.",
            },
            {
                title: "Cấu hình mức hạn chế ED-269, lịch hiệu lực và cơ quan chủ quản",
                detail: "Chọn Phân loại vùng (Zone Type), kiểm tra mức Hạn chế (Restriction) và Lý do (Reason) theo chuẩn EUROCAE ED-269, đặt khung giờ hiệu lực effectiveStart / effectiveEnd, độ ưu tiên và thông tin cơ quan cấp phép rồi lưu.",
                result: "Vùng đang Hoạt động (Active) có hiệu lực ngay trong các bước kiểm tra không phận.",
            },
        ],
        airspaceDatumHeading: "Mốc cao độ AGL/AMSL & thông số",
        airspaceSummary:
            "Chọn đúng hệ quy chiếu độ cao giúp tránh sai số va chạm địa hình khi tuyến bay đi qua đồi núi hoặc khu vực lân cận sân bay có người lái.",
        aglNote:
            "AGL (Above Ground Level): độ cao đo từ mặt đất thực tế ngay bên dưới tàu bay hoặc vùng không phận.",
        amslNote:
            "AMSL (Above Mean Sea Level): cao độ tuyệt đối so với mực nước biển trung bình, dùng chung với tàu bay ADS-B và khí áp kế.",
        schematicAria: "Sơ đồ dải độ cao AGL và AMSL theo phương đứng",
        schematicAmslLabel: "Trần bay AMSL",
        schematicBandLabel: "Vùng bảo vệ [Floor - Ceiling]",
        schematicTerrainLabel: "Mặt đất tại chỗ (0 m AGL)",
        schematicMslLabel: "Mực nước biển (0 m AMSL)",
        airspaceFields: [
            {
                field: "Mã vùng, Tên vùng & Độ ưu tiên (code, name, priority)",
                rule: "Mã tự sinh · Số nguyên ưu tiên",
                purpose:
                    "Định danh vùng trên cảnh báo xâm phạm; khi hai vùng chồng lấn nhau trên bản đồ, vùng có priority cao hơn sẽ quyết định quy tắc áp dụng.",
            },
            {
                field: "Độ cao Đáy, Trần & Hệ quy chiếu (altitudeFloor, altitudeCeiling, verticalReference)",
                rule: "Mét · AGL | AMSL",
                purpose:
                    "Giới hạn dải cao độ bị kiểm soát; tuyến bay đi hoàn toàn bên dưới Floor hoặc cao hơn Ceiling (kèm biên đệm an toàn) sẽ không bị tính là xâm phạm.",
            },
            {
                field: "Mức hạn chế & Lý do ED-269 (restriction, reason, conditionExpression)",
                rule: "prohibited | req_authorisation | conditional | no_restriction",
                purpose:
                    "Chuẩn hóa quy tắc truy cập máy đọc được theo EUROCAE ED-269 (ví dụ air_traffic, sensitive, population, nature, emergency).",
            },
            {
                field: "Khung thời gian hiệu lực & Lịch lặp (effectiveStart, effectiveEnd, schedule)",
                rule: "Mốc ISO-8601 & lịch theo khung giờ",
                purpose:
                    "Chỉ kích hoạt kiểm tra cấm/hạn chế đối với các chuyến bay có khung giờ 4D giao với thời gian vùng trời có hiệu lực.",
            },
            {
                field: "Cơ quan thẩm quyền & Quy tắc riêng (authority, rules)",
                rule: "Đầu mối cấp phép & maxSpeed / allowedOrganizations",
                purpose:
                    "Ghi rõ cơ quan xét duyệt phép bay, giới hạn tốc độ tối đa trong vùng và danh sách tổ chức được miễn trừ.",
            },
        ],
        airspaceStatusesHeading: "Phân loại & trạng thái vùng trời",
        airspaceStatuses: [
            {
                status: "no_fly_zone",
                code: "no_fly_zone / prohibited / emergency_exclusion",
                meaning:
                    "Vùng cấm bay nghiêm ngặt (khu vực trọng yếu, an ninh quốc phòng hoặc vùng phong tỏa cứu nạn khẩn cấp).",
                impact: "Mặc định gắn mức Cấm bay (Prohibited); bật cảnh báo đỏ ZONE PENETRATION và chặn đăng ký bay thông thường.",
            },
            {
                status: "restricted",
                code: "restricted / temporary_restriction",
                meaning:
                    "Vùng trời hạn chế hoặc hạn chế tạm thời, chỉ được bay vào khi có huấn lệnh chấp thuận.",
                impact: "Mặc định gắn mức Cần cấp phép (Req auth); đánh dấu cảnh báo trong hồ sơ Briefing để ATC thẩm định trước khi Authorize.",
            },
            {
                status: "hub_corridor",
                code: "hub_corridor / controlled / warning",
                meaning:
                    "Hành lang bay chuẩn nối các trạm Hub, vùng kiểm soát tiếp cận hoặc khu vực khuyến cáo vật cản.",
                impact: "Định hướng luồng bay an toàn và hiển thị lưu ý cho phi công trong Briefing mà không chặn cứng tuyến bay.",
            },
            {
                status: "active",
                code: "active",
                meaning: "Vùng không phận đang có hiệu lực cưỡng chế trên toàn hệ thống.",
                impact: "Được đưa vào mọi phép kiểm tra giao cắt khi lưu Mission, tính khả thi Flight và giám sát viễn trắc trực tiếp.",
            },
            {
                status: "inactive",
                code: "inactive",
                meaning: "Vùng đang lưu nháp, hết hạn hoặc tạm tắt, chưa áp dụng kiểm soát.",
                impact: "Bộ máy kiểm tra xung đột 4D bỏ qua vùng này cho tới khi được chuyển lại sang Hoạt động (Active).",
            },
        ],
        weatherHeading: "3. Khí tượng hàng không, NOTAM & Lưu lượng ADS-B (Weather & AIS)",
        weatherLead:
            "Nguồn tin hàng không bên ngoài cập nhật quan trắc khí tượng, điện văn NOTAM và tín hiệu tàu bay có người lái ADS-B phục vụ thẩm định tiền bay tức thì.",
        openWeatherCta: "Khí tượng & AIS",
        weatherStepsHeading: "Đánh giá thời tiết, NOTAM & ADS-B",
        weatherSteps: [
            {
                title: "Kiểm tra ma trận Go/No-Go theo từng trạm Vertiport",
                detail: "Mở Safety & Weather > Weather & AIS và nhấp vào thẻ Hub bất kỳ ở dải trên cùng để xem tốc độ gió nền, gió giật, tầm nhìn ngang, trần mây, áp suất QNH và biểu đồ dự báo 24 giờ.",
                result: "Đối chiếu tức thời điều kiện khí tượng tại bãi đáp với ngưỡng vận hành UAV.",
            },
            {
                title: "Đọc bản tin chuyên ngành METAR, TAF và SIGMET",
                detail: "Chuyển sang tab METAR / TAF / SIGMET để xem quan trắc khí tượng sân bay, dự báo xu hướng và cảnh báo dông lốc, đứt gió nguy hiểm.",
                result: "Nhận biết sớm sự suy giảm điều kiện bay (VFR, MVFR, IFR, LIFR) trước khi mở tuyến BVLOS.",
            },
            {
                title: "Lọc bảng điện tử NOTAM theo khu vực và mức độ",
                detail: "Mở tab NOTAM Board, lọc theo vùng thông báo bay FIR, mức độ nghiêm trọng hoặc nhóm UAS TFR / FDC TFR / NOTAM D để phát hiện cần cẩu cao tầng, khu vực diễn tập hoặc lệnh cấm tạm thời.",
                result: "Làm nổi bật các thông báo hạn chế giao với hành lang bay dự kiến.",
            },
            {
                title: "Quan sát tàu bay có người lái trên Live ADS-B Traffic",
                detail: "Chuyển sang tab Live ADS-B Traffic để theo dõi hô hiệu, độ cao khí áp, tốc độ đất, mã squawk và trạng thái trên không/mặt đất của tàu bay thương mại quanh khu vực.",
                result: "Đảm bảo nguyên tắc nhường đường tuyệt đối cho tàu bay có người lái theo SERA.3210.",
            },
        ],
        weatherRefHeading: "Chỉ số khí tượng & mức phán quyết",
        weatherFields: [
            {
                field: "Tốc độ gió & Gió giật (Wind / Gusts)",
                rule: "Đối chiếu với windToleranceMs của Drone",
                purpose:
                    "Chỉ số quyết định trực tiếp Go/No-Go; khi gió giật tiệm cận hoặc vượt giới hạn chịu gió của Drone được chọn, hệ thống hạ mức khả thi xuống Cận biên hoặc Không đạt.",
            },
            {
                field: "Tầm nhìn ngang, Trần mây & Mã hiện tượng WMO",
                rule: "Mét / km & mô tả thời tiết chuẩn WMO",
                purpose:
                    "Xác định điều kiện bay bằng mắt (VLOS) và cảnh báo mưa lớn, sương mù hoặc dông sét làm suy giảm cảm biến quang học và GNSS.",
            },
            {
                field: "Áp suất khí quyển QNH & Nhiệt độ mặt đất",
                rule: "hPa & °C",
                purpose:
                    "Hiệu chuẩn mốc cao độ khí áp AMSL và ước lượng suy giảm lực nâng cánh quạt khi nhiệt độ môi trường quá cao.",
            },
        ],
        weatherStatuses: [
            {
                status: "go",
                code: "go (Khả thi / VFR)",
                meaning:
                    "Gió, tầm nhìn và lượng mưa nằm hoàn toàn trong ngưỡng khai thác an toàn tiêu chuẩn.",
                impact: "Đạt chốt kiểm tra khí tượng trong hồ sơ Pre-Flight Briefing.",
            },
            {
                status: "marginal",
                code: "marginal (Cận biên / MVFR)",
                meaning:
                    "Gió giật trung bình, tầm nhìn giảm hoặc mưa nhỏ tiệm cận giới hạn chịu đựng của khung máy.",
                impact: "Yêu cầu Phi công và ATC kiểm tra kỹ windToleranceMs và biên pin dự phòng của Drone trước khi cấp phép.",
            },
            {
                status: "no_go",
                code: "no_go (Không đạt / Nguy hiểm)",
                meaning:
                    "Gió giật vượt ngưỡng, có cảnh báo dông SIGMET hoặc tầm nhìn dưới mức an toàn tối thiểu.",
                impact: "Khuyến cáo hoãn cất cánh tại mặt đất hoặc cho tàu bay đang bay hạ cánh/chuyển hướng về trạm an toàn gần nhất.",
            },
            {
                status: "uas_tfr",
                code: "uas_tfr / fdc_tfr / notam_d",
                meaning:
                    "Thông báo hạn chế bay tạm thời (TFR) hoặc thông báo hàng không tác động tới dải cao độ UAV.",
                impact: "Tự động đính kèm vào trang Pre-Flight Briefing của các chuyến bay đi qua khu vực liên quan.",
            },
        ],
    },
    flightOperationsSection: {
        heading: "Lập kế hoạch Nhiệm vụ 4D, Cấp phép Chuyến bay & Điều phối Đội bay",
        lead: "Thiết kế mẫu Nhiệm vụ nhiều chặng có điểm dừng sạc, nộp Kế hoạch bay 4D kèm thẩm định năng lượng EnergyMath và đánh giá rủi ro SORA v2.5, thực hiện quy trình cấp phép ATC và cân bằng số lượng UAV giữa các trạm Hub.",
        missions: {
            title: "1. Lập kế hoạch Nhiệm vụ 4D (Missions)",
            lead: "Nhiệm vụ (Mission) là kịch bản tuyến bay 3D/4D tái sử dụng nối giữa các trạm Vertiport, hỗ trợ chèn trạm sạc/đổi pin trung gian và tự động chấm điểm chọn Drone tối ưu khi kích hoạt.",
            ctaLabel: "Nhiệm vụ",
            stepsHeading: "Thiết kế & thực thi nhiệm vụ 3D",
            steps: [
                {
                    title: "Khởi tạo Nhiệm vụ và khai báo hồ sơ khai thác",
                    detail: "Mở Planning & Assets > Missions và bấm New Mission. Nhập Tên nhiệm vụ, Mã (AUTO-GEN), Trạm đi, Trạm đến, Loại hình bay, Phân loại EU (open, specific, certified), Chế độ quan sát (vlos, evlos, bvlos), Quy trình mất liên kết C2 và Khối lượng hàng (kg).",
                    result: "Thiết lập điểm đầu/cuối và bộ tiêu chí lọc năng lực phương tiện.",
                },
                {
                    title: "Đặt chuỗi Waypoint 3D và kiểm tra mặt cắt Altitude Profile",
                    detail: "Dùng thanh công cụ bản đồ (Add Point, Draw, Hub-to-Hub) để đặt điểm mốc và độ cao mét. Quan sát biểu đồ Altitude Profile phía dưới: nếu hiện cảnh báo đỏ ZONE PENETRATION, hãy kéo điểm mốc vòng qua vùng cấm hoặc chỉnh lại cao độ cho tới khi hết giao cắt.",
                    result: "Đảm bảo lộ trình tách biệt hoàn toàn khỏi dải [Floor, Ceiling] của các vùng cấm đang hoạt động.",
                },
                {
                    title: "Cấu hình hành động tại Waypoint và trạm dừng trung gian",
                    detail: "Chuyển sang tab Waypoints để chọn tác vụ tại điểm mốc (fly_through, hover, photo, payload_drop, winch_drop) hoặc chèn điểm dừng tại Hub (recharge sạc 30 phút, battery_swap đổi pin 10 phút, relay_handoff chuyển tiếp tàu 10 phút, giao/nhận hàng 5 phút).",
                    result: "Chia tuyến đường dài vượt tầm pin thành nhiều chặng nối tiếp an toàn.",
                },
                {
                    title: "Thực thi Nhiệm vụ (Execute Mission) với Auto-Assign",
                    detail: "Lưu nhiệm vụ, sau đó bấm Execute Mission. Chọn Auto-Assign Best Drone (hoặc chỉ định tay), chọn chế độ bay nối tiếp một tàu (Same-Drone Sequential) hoặc tiếp sức nhiều tàu (Multi-Drone Relay), bật Auto-Split nếu cần rồi bấm khởi chạy.",
                    result: "Hệ thống tự động sinh ra các bản ghi Kế hoạch bay (Flight Plan) tương ứng để trình ATC phê duyệt.",
                },
            ],
            fieldsHeading: "Thông số nhiệm vụ & điểm sạc",
            fields: [
                {
                    field: "Trạm xuất phát & Trạm đích (departureHubId, arrivalHubId)",
                    rule: "Bắt buộc · UUID trạm đang Active",
                    purpose:
                        "Định vị hai đầu tuyến bay, khoanh vùng danh sách Drone đang đỗ sẵn tại trạm xuất phát và lấy cao độ mặt bãi.",
                },
                {
                    field: "Phân loại khai thác & Chế độ VLOS (operationCategory, vlosMode)",
                    rule: "open | specific | certified · vlos | evlos | bvlos",
                    purpose:
                        "Khai báo khung pháp lý theo chuẩn EU 2019/947 và phương thức bay trong/ngoài tầm nhìn mắt thường, truyền sang bộ tính rủi ro SORA của chuyến bay.",
                },
                {
                    field: "Quy trình xử lý mất liên kết C2 (lostC2LinkProcedure)",
                    rule: "return_to_home | hover_and_wait | land_immediately | continue_mission | divert_to_alternate",
                    purpose:
                        "Ấn định trước hành vi tự bảo vệ của autopilot nếu mất sóng điều khiển giữa hành trình.",
                },
                {
                    field: "Khối lượng tải & Năng lực bắt buộc (payloadWeightKg, requiredCapabilities)",
                    rule: "0-50 kg & nhãn thiết bị chuyên dụng",
                    purpose:
                        "Loại bỏ ngay các Drone không đủ sức nâng maxPayload hoặc thiếu thiết bị bắt buộc (như camera nhiệt, tời thả hàng) khi chạy Auto-Assign.",
                },
                {
                    field: "Kiểu lập lịch, Độ ưu tiên & Bay đặc biệt (scheduleType, priority, specialOperation)",
                    rule: "immediate | scheduled · ưu tiên 0-100",
                    purpose:
                        "Điều khiển phát lệnh bay ngay hay hẹn giờ; cờ Special Operation (cứu nạn/y tế/an ninh) nâng độ ưu tiên >= 100 để được nhường đường theo SERA.3210.",
                },
                {
                    field: "Loại điểm mốc, Tác vụ & Kiểu dừng trạm (waypointType, action, stopoverType)",
                    rule: "coordinate | hub · recharge | battery_swap | relay_handoff",
                    purpose:
                        "Tự động cộng thời gian dừng mặt đất mặc định (5 đến 30 phút) vào lịch 4D và quyết định giữ nguyên một tàu sạc tiếp hay đổi sang tàu tiếp sức tại trạm trung gian.",
                },
            ],
            statusesHeading: "Trạng thái nhiệm vụ",
            statuses: [
                {
                    status: "draft",
                    code: "draft",
                    meaning: "Kịch bản nhiệm vụ đang trong quá trình thiết kế hoặc chỉnh sửa.",
                    impact: "Cho phép sửa toàn bộ tuyến, thông số và có thể bấm Execute Mission ngay để chạy thử hoặc chuyển sang Sẵn sàng.",
                },
                {
                    status: "ready",
                    code: "ready",
                    meaning:
                        "Mẫu nhiệm vụ đã thẩm định xong hình học tuyến, sẵn sàng điều phái bất kỳ lúc nào.",
                    impact: "Cho phép kích hoạt tạo chuyến bay chỉ với một thao tác Execute Mission.",
                },
                {
                    status: "scheduled",
                    code: "scheduled",
                    meaning:
                        "Nhiệm vụ đã được lên lịch khởi hành vào mốc thời gian scheduledAt xác định.",
                    impact: "Giữ chỗ kế hoạch điều phối trước giờ mở cửa sổ cất cánh.",
                },
                {
                    status: "executing",
                    code: "executing",
                    meaning:
                        "Một hoặc nhiều chặng Chuyến bay (Flight) sinh ra từ nhiệm vụ này đang bay trên không.",
                    impact: "Khóa chỉnh sửa cấu trúc chặng của lần chạy hiện tại; theo dõi trực tiếp từng chặng tại màn hình Flights hoặc Control Center.",
                },
                {
                    status: "paused",
                    code: "paused",
                    meaning:
                        "Tiến trình thực thi nhiều chặng đang tạm giữ giữa các chặng hoặc đang treo chờ lệnh.",
                    impact: "Chờ người điều hành cho tiếp tục (Resume) hoặc hủy bỏ (Abort).",
                },
                {
                    status: "completed",
                    code: "completed",
                    meaning:
                        "Tất cả các chặng bay thuộc lần thực thi nhiệm vụ đã hạ cánh và đóng hồ sơ an toàn.",
                    impact: "Mẫu nhiệm vụ vẫn được giữ nguyên để tái thực thi hoặc nhân bản (Duplicate) cho các ca sau.",
                },
                {
                    status: "aborted",
                    code: "aborted / cancelled / failed",
                    meaning:
                        "Lần thực thi bị dừng khẩn cấp giữa chừng, hủy trước giờ bay hoặc thất bại khi khởi tạo chặng.",
                    impact: "Lưu vết nguyên nhân vào lịch sử thực thi; người lập kế hoạch có thể hiệu chỉnh lại thông số và chạy lại khi đủ điều kiện.",
                },
            ],
        },
        flights: {
            title: "2. Kế hoạch Chuyến bay, SORA v2.5 & Cấp phép ATC (Flights)",
            lead: "Mỗi Kế hoạch bay (Flight Plan) là một cam kết quỹ đạo 4D cụ thể gắn chặt một tàu bay Drone, một Phi công, kích thước ống hành lang an toàn, kết luận năng lượng EnergyMath, điểm rủi ro SORA v2.5 và huấn lệnh phê duyệt của ATC.",
            ctaLabel: "Chuyến bay",
            stepsHeading: "Quy trình lập & duyệt chuyến bay",
            steps: [
                {
                    title: "Đăng ký Kế hoạch bay 4D và biên độ ống hành lang",
                    detail: "Mở Planning & Assets > Flights và bấm New Flight Plan. Chọn Drone đang Sẵn sàng, Trạm đi, Trạm đến, mã Phi công, Độ cao hành trình (m), Bán kính hành lang ngang (1-500 m) và Biên đệm độ cao (1-150 m), sau đó vẽ Waypoint và đặt giờ Cất cánh / Hạ cánh dự kiến.",
                    result: "Định nghĩa chính xác ống không gian - thời gian 4D dành riêng cho chuyến bay.",
                },
                {
                    title: "Đối chiếu tính khả thi năng lượng (Feasibility) và mức rủi ro SORA v2.5",
                    detail: "Quan sát thẻ Route Feasibility (quãng đường, thời gian bay, mức tiêu thụ Wh so với pin khả dụng -> Khả thi, Cận biên hoặc Không đạt) và cấu hình tham số SORA v2.5 (mật độ dân cư mặt đất, phân loại không phận AEC 1-12, điểm giảm thiểu rủi ro -> mức SAIL I đến VI).",
                    result: "Phát hiện sớm các tuyến bay thiếu pin dự phòng hoặc có rủi ro mặt đất/trên không quá cao.",
                },
                {
                    title: "Rà soát hồ sơ tiền bay (Briefing) và trình ATC cấp phép (Authorize)",
                    detail: "Mở chi tiết chuyến bay > Briefing để kiểm tra tổng hợp METAR/TAF, thông báo NOTAM, tàu bay ADS-B và vùng trời đi qua. Kiểm soát viên ATC hoặc Admin thẩm định rồi bấm Authorize để cấp phép (hoặc Reject kèm lý do từ chối).",
                    result: "Chuyển chuyến bay sang Đã cấp phép (Authorized) và trạng thái ý định bay chuẩn ASTM F3548 sang Đã chấp thuận (Accepted).",
                },
                {
                    title: "Khởi hành, điều hành trên Buồng lái 3D và tua hộp đen Replay Dossier",
                    detail: "Đến giờ bay, bấm Start (trạng thái -> Hoạt động) và mở Flight Cockpit để giám sát trên nền tối #0B1220 chuyên dụng. Sau khi tàu đáp hoàn tất (Completed) hoặc hủy/hạ khẩn, mở lại trang chi tiết để kéo thanh tua Replay Dossier kiểm tra từng khung viễn trắc.",
                    result: "Khép kín vòng đời kiểm toán chuyến bay và giải phóng Drone về lại bãi đỗ.",
                },
            ],
            fieldsHeading: "Thông số chuyến bay & SORA v2.5",
            fields: [
                {
                    field: "Số hiệu chuyến bay, Drone được gán & Phi công (flightNumber, droneId, pilotId)",
                    rule: "Mã tự sinh · Bắt buộc droneId",
                    purpose:
                        "Kết nối trực tiếp thông số pin, công suất, giới hạn gió của chiếc Drone cụ thể vào bài toán khả thi và ghi nhận phi công chịu trách nhiệm.",
                },
                {
                    field: "Cửa sổ thời gian 4D (scheduledDeparture, scheduledArrival)",
                    rule: "Bắt buộc mốc giờ đi & giờ đến",
                    purpose:
                        "Là chiều thứ 4 (thời gian) để hệ thống phát hiện hai chuyến bay dùng chung hành lang cùng lúc hoặc giao với lịch vùng cấm tạm thời.",
                },
                {
                    field: "Độ cao hành trình, Bán kính hành lang & Biên độ cao (cruisingAltitudeM, corridorRadiusM, altitudeBufferM)",
                    rule: "Bán kính 1-500 m · Biên cao 1-150 m",
                    purpose:
                        "Tạo đường ống bảo vệ 3D bao quanh tuyến dự kiến; khi đang bay, nếu sai lệch ngang XTE vượt corridorRadiusM hoặc lệch cao vượt altitudeBufferM, hệ thống lập tức báo Lệch hành lang (Non-conforming).",
                },
                {
                    field: "Mức pin khởi hành dự kiến & Thời gian quay đầu (expectedInitialBatteryPct, minimumTurnaroundMinutes)",
                    rule: "% pin đầu & số phút chuẩn bị",
                    purpose:
                        "Tính chính xác năng lượng cho các chuyến bay nối chặng khi tàu bay vừa kết thúc chặng trước và chỉ sạc bổ sung trong thời gian ngắn.",
                },
                {
                    field: "Bộ tham số rủi ro SORA v2.5 (populationDensityClass, groundMitigationScore, airspaceEncounterCategory, arcStrategicMitigation)",
                    rule: "Khu vực kiểm soát..Đông người · AEC 1..12",
                    purpose:
                        "Tính tự động Chỉ số rủi ro mặt đất cuối (Final GRC), Rủi ro không phận dư (Residual ARC) và xếp hạng mức đảm bảo an toàn SAIL I đến SAIL VI theo chuẩn JARUS SORA v2.5.",
                },
                {
                    field: "Công nghệ định danh Remote ID (identificationTechnology)",
                    rule: "network_remote_id | direct_remote_id | dual_remote_id | none",
                    purpose:
                        "Xác nhận phương thức phát định danh điện tử theo ASTM F3411 bắt buộc khi bay ngoài tầm nhìn BVLOS hoặc vào vùng trời kiểm soát.",
                },
            ],
            statusesHeading: "Trạng thái chuyến bay & cấp phép",
            statuses: [
                {
                    status: "planned",
                    code: "planned / scheduled",
                    meaning:
                        "Kế hoạch bay mới đăng ký hoặc đã xếp lịch, đang chờ ATC thẩm định cấp phép.",
                    impact: "Cho phép chỉnh sửa lộ trình, khung giờ và tham số hành lang; chưa được phép bấm Start hay phát lệnh cất cánh.",
                },
                {
                    status: "authorized",
                    code: "authorized (ATC đã duyệt)",
                    meaning:
                        "ATC đã xác nhận tính khả thi năng lượng, điểm SORA và phân cách không phận, chính thức cấp huấn lệnh bay.",
                    impact: "Mở khóa nút Start chuyến bay, cho phép khởi chạy phiên Simulation giả lập và truy cập Buồng lái 3D.",
                },
                {
                    status: "active",
                    code: "active",
                    meaning: "Tàu bay đang bay thực tế trên không phận theo kế hoạch đã cấp phép.",
                    impact: "Chuyển Drone sang Đang bay (In flight); kích hoạt giám sát hành lang 4D Conformance, dự báo va chạm 4D Foresight và bảng lệnh C2.",
                },
                {
                    status: "diverted",
                    code: "diverted",
                    meaning:
                        "Tàu bay đang bay lệch sang tuyến chuyển hướng hoặc bãi đáp dự bị đã được chấp thuận.",
                    impact: "Vẫn giữ theo dõi trực tuyến trên radar ở chế độ Dự phòng khẩn (Contingent) cho tới khi chạm đất.",
                },
                {
                    status: "emergency_landing",
                    code: "emergency_landing",
                    meaning:
                        "Tàu bay đang hạ cánh khẩn cấp do sự cố kỹ thuật nghiêm trọng hoặc lệnh cưỡng chế hạ cánh.",
                    impact: "Phát thanh cảnh báo ưu tiên cao nhất trên toàn hệ thống, mở hồ sơ tại phân hệ Emergency và ghi hộp đen tần số cao.",
                },
                {
                    status: "completed",
                    code: "completed",
                    meaning: "Tàu bay đã đáp an toàn xuống bãi đích và đóng chuyến bay.",
                    impact: "Giải phóng Drone khỏi trạng thái Đang bay và mở chế độ hậu kiểm hộp đen Replay Dossier cùng lịch sử Audit.",
                },
                {
                    status: "cancelled",
                    code: "cancelled / rejected",
                    meaning:
                        "Chuyến bay bị hủy trước khi hoàn tất, bị Abort hoặc bị ATC từ chối cấp phép (authorizationStatus = rejected).",
                    impact: "Trả lại tài nguyên khung giờ không phận và Drone về trạng thái khả dụng; lưu rõ lý do từ chối/hủy trong nhật ký.",
                },
            ],
        },
        fleet: {
            title: "3. Điều phối Đội bay & Cân bằng tải (Fleet)",
            lead: "Phân hệ Đội bay (Fleet) ngăn tình trạng trạm thiếu tàu bay trong khi trạm khác quá tải chỗ đỗ bằng cách theo dõi tồn kho UAV theo thời gian thực, đề xuất bay chuyển trạm rỗng và tinh chỉnh bộ trọng số chấm điểm tự động.",
            ctaLabel: "Đội bay",
            stepsHeading: "Phân tích bãi đáp & chuyển trạm",
            steps: [
                {
                    title: "Rà soát tỷ lệ lấp đầy từng trạm tại tab Hub Status",
                    detail: "Mở Planning & Assets > Fleet. Kiểm tra số lượng tàu bay đang đỗ so với sức chứa tối đa của từng Vertiport và mở chi tiết trạm để xem danh sách tàu Sẵn sàng, Đang sạc hoặc Bảo trì.",
                    result: "Nhận diện ngay các trạm bị gắn nhãn Thiếu drone (Low stock) hoặc sắp hết chỗ đỗ.",
                },
                {
                    title: "Chạy Analyze Needs để hệ thống đề xuất cân bằng tải",
                    detail: "Chuyển sang tab Rebalancing và bấm Analyze Needs. Thuật toán tự động ghép cặp các trạm dư thừa UAV Sẵn sàng với các trạm đang thiếu hụt.",
                    result: "Sinh danh sách tác vụ điều chuyển ở trạng thái Chờ duyệt (Pending) kèm gợi ý chiếc Drone phù hợp nhất.",
                },
                {
                    title: "Phê duyệt lệnh điều chuyển hoặc tạo Manual Rebalance",
                    detail: "Bấm duyệt và thực thi tác vụ đang chờ (hoặc bấm Manual Rebalance để chọn trực tiếp trạm nguồn, trạm đích và chiếc Drone cần điều động).",
                    result: "Tạo chuyến bay điều chuyển rỗng và theo dõi tiến độ từ Đang chạy tới Hoàn tất.",
                },
                {
                    title: "Cấu hình bộ trọng số chấm điểm tự động tổng bằng 100%",
                    detail: "Mở tab Configuration để chọn cấu hình mẫu hoặc chỉnh tỷ lệ phần trăm ưu tiên (mức pin hiện tại, khoảng cách gần trạm đi, độ khỏe/giờ bay khung máy, độ khớp tải trọng) sao cho tổng đúng bằng 100%.",
                    result: "Quyết định thứ tự xếp hạng Drone khi người dùng bấm Auto-Assign Best Drone ở màn hình Missions.",
                },
            ],
            refHeading: "Trọng số chấm điểm & trạng thái",
            fields: [
                {
                    field: "Tỷ lệ lấp đầy chỗ đỗ & Ngưỡng dự trữ tối thiểu",
                    rule: "Số drone đang đỗ / maxSimultaneousDrones",
                    purpose:
                        "Cảnh báo sớm trạng thái Thiếu drone (Low stock) trước giờ cao điểm để điều hành viên chủ động bổ sung phương tiện.",
                },
                {
                    field: "Bộ trọng số gán tàu đa tiêu chí (Tổng = 100%)",
                    rule: "% Pin · Khoảng cách · SOH/Giờ bay · Dư tải",
                    purpose:
                        "Chấm điểm khách quan từ 0-100 cho từng chiếc Drone đang Sẵn sàng mỗi khi hệ thống tự động chọn phương tiện cho Nhiệm vụ.",
                },
            ],
            statuses: [
                {
                    status: "low_stock",
                    code: "low_stock",
                    meaning:
                        "Số lượng Drone ở trạng thái Sẵn sàng tại trạm thấp hơn ngưỡng dự trữ vận hành tối thiểu.",
                    impact: "Đưa trạm này vào danh sách ưu tiên nhận tàu bay khi chạy Analyze Needs.",
                },
                {
                    status: "pending",
                    code: "pending -> approved",
                    meaning:
                        "Đề xuất chuyển trạm vừa được tạo và đang chờ Hub Operator hoặc Admin phê duyệt.",
                    impact: "Chưa phát sinh chuyển động tàu bay cho tới khi người điều hành xác nhận thực thi.",
                },
                {
                    status: "in_progress",
                    code: "in_progress",
                    meaning: "Chuyến bay điều chuyển đang đưa UAV từ trạm nguồn sang trạm đích.",
                    impact: "Khóa Drone ở trạng thái Đang bay và tính trước vào chỗ đỗ dự kiến của trạm đích.",
                },
                {
                    status: "completed",
                    code: "completed / cancelled / failed",
                    meaning:
                        "Trạng thái kết thúc của tác vụ điều chuyển sau khi tàu hạ cánh, bị hủy tay hoặc lỗi khởi tạo.",
                    impact: "Khi Hoàn tất, trường currentHubId của Drone tự động cập nhật sang trạm đích mới.",
                },
            ],
        },
    },
};
