import type { enGuide } from "../en/guide";

export const viGuide: typeof enGuide = {
    guide: {
        metaTitle: "Hướng dẫn vận hành",
        topBar: {
            brandLabel: "Sổ tay vận hành",
            signIn: "Đăng nhập",
            openOperationsCenter: "Trung tâm điều hành",
            signedInAs: "Đang đăng nhập: {username}",
            skipToContent: "Bỏ qua tới nội dung hướng dẫn vận hành",
            langSwitchAria: "Chọn ngôn ngữ tài liệu",
            langEn: "EN",
            langVi: "VI",
        },
        masthead: {
            title: "Hướng dẫn vận hành UTM",
            subtitle:
                "Quy trình điều hành đầu-cuối, phân quyền 4 vai trò RBAC, bản đồ 3D Cesium và lập kế hoạch 4D, giám sát an toàn và tích hợp PX4 SITL.",
            activeSessionBanner: "Phiên đang hoạt động: {username} ({roles})",
            guestBanner:
                "Chế độ tra cứu công khai. Đăng nhập để làm nổi bật quyền hạn vai trò của bạn và mở trực tiếp các màn hình nghiệp vụ.",
            sectionNavAria: "Các phần hướng dẫn vận hành",
            prevSection: "Phần trước",
            nextSection: "Phần tiếp theo",
        },
        sections: {
            quickstart: "01. Quy trình nhanh 5 phút",
            roles: "02. Ma trận 4 vai trò",
            tacticalMap: "03. Bản đồ 3D & Kế hoạch 4D",
            safetySimulation: "04. An toàn & PX4 SITL",
        },
        quickstart: {
            heading: "Quy trình vận hành chuẩn trong 5 phút",
            lead: "Thực hiện theo 6 bước tuần tự từ kiểm tra phân quyền ban đầu đến phân tích hộp đen sau chuyến bay.",
            railAria: "Sơ đồ quy trình vận hành 6 bước",
            yourRoleBadge: "Vai trò của bạn",
            openScreen: "Mở {screen}",
            steps: {
                signInClearance: {
                    title: "Đăng nhập & kiểm tra phân quyền",
                    summary:
                        "Xác thực qua Keycloak SSO, kiểm tra vai trò được gán tại Settings và xác nhận các quyền thao tác hợp lệ trong ca trực.",
                    primaryLabel: "Cài đặt & Phân quyền",
                },
                verifyRegistry: {
                    title: "Kiểm tra Hạ tầng hoặc chạy Mô phỏng",
                    summary:
                        "Rà soát Tổ chức, Trạm Hub, Drone và Không phận đang hoạt động, hoặc khởi tạo phiên Simulation để bay thử nghiệm.",
                    primaryLabel: "Trạm bay (Hub)",
                    secondaryLabels: ["Drone", "Không phận", "Mô phỏng"],
                },
                planMission: {
                    title: "Lập & thẩm định Nhiệm vụ 4D",
                    summary:
                        "Chọn trạm đi và trạm đến, đặt điểm bay 3D, kiểm tra mặt cắt cao độ và đánh giá xung đột quỹ đạo 4D cục bộ.",
                    primaryLabel: "Tạo nhiệm vụ mới",
                },
                submitApproveFlight: {
                    title: "Đăng ký & phê duyệt Chuyến bay",
                    summary:
                        "Tạo kế hoạch bay, kiểm tra khả thi năng lượng và hồ sơ tiền bay (Briefing), sau đó trình ATC cấp phép trước khi cất cánh.",
                    primaryLabel: "Tạo chuyến bay mới",
                    secondaryLabels: ["Chuyến bay"],
                },
                monitorTelemetrySafety: {
                    title: "Giám sát 3D trực tuyến & An toàn",
                    summary:
                        "Theo dõi tàu bay trực tiếp trên Tổng quan, quan sát dự báo CPA 4D Foresight, trạng thái Conformance và phát lệnh C2.",
                    primaryLabel: "Trung tâm điều hành",
                    secondaryLabels: ["Điều hành bay"],
                },
                replayDossier: {
                    title: "Tra cứu Replay Dossier sau bay",
                    summary:
                        "Mở lại các chuyến bay đã hoàn thành, hủy hoặc hạ khẩn cấp để tua từng khung viễn trắc, lịch sử lệnh C2 và sự kiện an toàn.",
                    primaryLabel: "Nhật ký chuyến bay",
                },
            },
        },
        rolesSection: {
            heading: "Ma trận 4 vai trò vận hành",
            lead: "Hệ thống áp dụng hợp đồng phân quyền RBAC gồm đúng 4 vai trò chuẩn được đồng bộ giữa Keycloak, BFF và các dịch vụ backend.",
            handoffHeading: "Trình tự bàn giao theo vai trò trong ca trực",
            handoffStepLabel: "Bước {order}",
            activeRoleTag: "Vai trò hiện tại",
            primaryScreensLabel: "Màn hình chính",
            demoAccountLabel: "Tài khoản mẫu",
            capabilityHeading: "Bảng đối chiếu quyền hạn nghiệp vụ",
            capabilityCol: "Phân hệ nghiệp vụ",
            accessLabels: {
                full: "Toàn quyền",
                scoped: "Giới hạn",
                read: "Chỉ xem",
                none: "Không cấp",
            },
            demoHeading: "Tài khoản demo cục bộ & Keycloak Realm",
            demoDesc:
                "Môi trường cục bộ dùng realm UTM cấu hình sẵn trong Keycloak. Tra cứu README.md hoặc Keycloak Admin Console (realm UTM) để xem thông tin đăng nhập mẫu.",
            demoAccountCol: "Tên đăng nhập / Tham chiếu",
            demoRoleCol: "Vai trò được gán",
            demoScopeCol: "Phạm vi vận hành chính",
            hubOperatorDemoNote: "Keycloak realm UTM (hub_operator)",
            profiles: {
                admin: {
                    name: "Quản trị (Admin)",
                    responsibility:
                        "Quản trị toàn hệ thống: Tổ chức, tạo/ngưng Hub, xóa Không phận, loại biên Drone, cấu hình quy trình khẩn cấp và khóa API OEM.",
                    handoffRole:
                        "Khởi tạo tổ chức khai thác, trạm Hub và khóa tích hợp OEM trước khi mở ca điều hành bay.",
                    screens: ["Tổ chức", "Trạm bay (Hub)", "Cổng tích hợp OEM"],
                },
                hub_operator: {
                    name: "Điều hành bãi (Hub Operator)",
                    responsibility:
                        "Vận hành bãi đáp và điều phối đội bay: sửa thông số Hub, cân bằng tải Fleet, đăng ký Drone/thiết bị, lập Mission/Flight và xử lý xung đột.",
                    handoffRole:
                        "Duy trì năng lực bãi đáp, trạng thái sẵn sàng đội bay và chứng thư kết nối trước khi phi công nộp kế hoạch.",
                    screens: ["Trạm bay (Hub)", "Đội bay", "Kết nối thiết bị"],
                },
                pilot: {
                    name: "Phi công (Pilot)",
                    responsibility:
                        "Chuẩn bị và thực thi chuyến bay: đăng ký Drone, lập Mission 4D, nộp kế hoạch bay, chạy Simulation, giám sát Control Center và xác nhận khẩn cấp.",
                    handoffRole:
                        "Xây dựng quỹ đạo 4D, nộp kế hoạch bay chờ ATC cấp phép và giám sát thực thi lệnh C2.",
                    screens: ["Tạo nhiệm vụ mới", "Chuyến bay", "Điều hành bay"],
                },
                atc: {
                    name: "Kiểm soát không lưu (ATC)",
                    responsibility:
                        "Kiểm soát không phận và phân cách: vẽ/sửa vùng Không phận, cấp phép hoặc từ chối chuyến bay, giám sát 4D Foresight, giải tỏa xung đột và điều hành khẩn cấp.",
                    handoffRole:
                        "Thẩm định xung đột không phận và tính khả thi, cấp phép cất cánh và can thiệp khi xảy ra mất phân cách.",
                    screens: ["Chuyến bay", "Không phận", "Xung đột không phận"],
                },
            },
            capabilities: {
                organizations: "Quản trị Tổ chức khai thác",
                hubs: "Vòng đời Trạm bay (Hub)",
                drones: "Đăng ký & thông số Drone",
                airspace: "Không phận & vùng cấm bay NFZ",
                fleet: "Điều phối đội bay & cân bằng Hub",
                missions: "Lập kế hoạch Nhiệm vụ 4D",
                flightsCreate: "Đăng ký & sửa Kế hoạch bay",
                flightsAuthorize: "Cấp phép & ghi đè quyết định ATC",
                conflicts: "Giải tỏa Xung đột & cảnh báo 4D",
                emergency: "Ứng phó Khẩn cấp & quy trình failsafe",
                simulation: "Mô phỏng & kiểm chuẩn 4D Foresight",
                developer: "Khóa API OEM & Cổng nhà phát triển",
            },
        },
        tacticalMapSection: {
            heading: "Bản đồ tác chiến 3D Cesium & Lập kế hoạch 4D",
            lead: "Các màn hình bản đồ dùng chung nền tảng Cesium 3D/2D với thanh công cụ tối sắc nét và lưu tùy chọn góc nhìn theo người dùng.",
            controlsHeading: "Thao tác Camera, Bàn phím & Thanh công cụ bản đồ",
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
                    mode3d: "Thay đổi khoảng cách camera từ toàn cảnh xuống cận mặt đất.",
                },
                orbitTilt: {
                    gesture: "Ctrl + Chuột trái / Giữ con lăn",
                    mode2d: "Khóa góc nhìn thẳng đứng từ trên xuống.",
                    mode3d: "Xoay phương vị và đổi góc nghiêng tự do để quan sát rèm độ cao.",
                },
                selectEntity: {
                    gesture: "Nhấp trái vào đối tượng",
                    mode2d: "Mở MapInspector xem thông tin tàu bay, tuyến bay, Hub hoặc xung đột.",
                    mode3d: "Chọn trực tiếp drone 3D, cột gióng điểm bay hoặc khối hành lang.",
                },
                modeSwitch: {
                    gesture: "Công tắc 3D | 2D",
                    mode2d: "Chuyển sang góc nhìn phối cảnh hành lang 3D.",
                    mode3d: "Chuyển về bản đồ phẳng 2D.",
                },
                compassTilt: {
                    gesture: "La bàn & 48° | 90°",
                    mode2d: "Nhấp la bàn để đưa bản đồ về chính Bắc (0°).",
                    mode3d: "Đưa về chính Bắc (0°) hoặc chuyển nhanh giữa góc nghiêng 48° và đỉnh 90°.",
                },
                basemapReset: {
                    gesture: "Lớp nền, Đặt lại & Esc",
                    mode2d: "Chọn 1 trong 5 lớp nền, căn khung vùng tác chiến hoặc thoát toàn màn hình (Esc).",
                    mode3d: "Giữ 5 lớp nền kèm công tắc OSM 3D Buildings và World Terrain khi có Ion token.",
                },
            },
            airspaceHeading: "Vùng không phận / NFZ & Dải độ cao AGL / AMSL",
            airspaceSummary:
                "Định nghĩa vùng giới hạn bằng bán kính Hình tròn hoặc các đỉnh Đa giác trong Airspace Editor, sau đó khóa dải cao độ Floor và Ceiling.",
            aglNote:
                "AGL (Above Ground Level): độ cao tính từ mặt đất thực tế ngay bên dưới tàu bay hoặc vùng không phận.",
            amslNote:
                "AMSL (Above Mean Sea Level): mốc cao độ mực nước biển trung bình dùng chung với dữ liệu ADS-B và địa hình.",
            openAirspaceEditor: "Mở trình sửa Không phận",
            schematicAria: "Sơ đồ dải độ cao AGL và AMSL theo phương đứng",
            schematicAmslLabel: "Trần bay AMSL",
            schematicBandLabel: "Vùng bảo vệ [Floor - Ceiling]",
            schematicTerrainLabel: "Mặt đất tại chỗ (0 m AGL)",
            schematicMslLabel: "Mực nước biển (0 m AMSL)",
            missionHeading: "Dựng điểm bay 4D & Kiểm tra xung đột cục bộ",
            missionPoints: [
                "Chọn Trạm đi và Trạm đến, sau đó bấm Hub-to-Hub hoặc nhấp bản đồ để tạo chuỗi điểm bay theo cao độ mét.",
                "Chỉnh độ cao từng điểm bay; đường gióng đứng và biểu đồ Altitude Profile giúp phát hiện giao cắt trần/sàn không phận.",
                "Trước khi lưu hoặc thực thi, Flight Ops chạy kiểm tra phân cách quỹ đạo 4D cục bộ theo tọa độ và khung thời gian.",
            ],
            openMissionEditor: "Mở trình tạo Nhiệm vụ",
        },
        safetySimulationSection: {
            heading: "Giám sát an toàn, Cảnh báo & Mô phỏng / PX4 SITL",
            lead: "Theo dõi tuân thủ hành lang 4D, dự báo xung đột sớm, quy trình ứng phó khẩn cấp và luồng kết nối mô phỏng hoặc PX4 thật.",
            conformanceTitle: "Hành lang tuân thủ 4D (Conformance)",
            conformanceDesc:
                "Hệ thống đối chiếu vị trí GNSS và độ cao AGL/AMSL trực tuyến với bán kính hành lang đã duyệt, tính sai lệch ngang XTE, lệch cao và tỷ lệ SLA.",
            conformanceStates: [
                {
                    status: "conforming",
                    detail: "Tàu bay nằm trong bán kính ngang và biên độ cao cho phép.",
                },
                {
                    status: "non_conforming",
                    detail: "Vượt ngưỡng XTE ngang hoặc lệch trần/sàn; phát cảnh báo cho ATC.",
                },
                {
                    status: "contingent",
                    detail: "Đang thực thi lộ trình chuyển hướng hoặc quy trình dự phòng đã duyệt.",
                },
            ],
            foresightTitle: "Dự báo 4D Foresight & Giải tỏa xung đột",
            foresightDesc:
                "Bộ dự báo nội suy quỹ đạo tương lai để xác định điểm tiếp cận gần nhất (CPA) và thời gian tới CPA (TCPA) trước khi mất phân cách.",
            foresightPoints: [
                "Xem trước trực quan 4D các phương án né tránh (đổi độ cao, lệch ngang, giảm tốc hoặc trễ giờ cất cánh) trước khi gửi lệnh.",
                "Dùng trang Conflicts để quét toàn không phận ngay lập tức, ghi nhận cảnh báo và kiểm tra quy tắc nhường đường SERA.3210.",
            ],
            controlTitle: "Điều hành C2 & Xử lý khẩn cấp",
            controlDesc:
                "Phát lệnh C2 trực tiếp (Takeoff, HOVER, RESUME, RTH, LAND, ESTOP) tại Control Center hoặc Cockpit, và điều chỉnh Supervised Mode tại Emergency.",
            controlLinks: {
                controlCenter: "Điều hành bay",
                conflicts: "Xung đột",
                emergency: "Khẩn cấp",
            },
            simulationTitle: "Dịch vụ Mô phỏng tích hợp (Simulation)",
            simulationDesc:
                "Sử dụng Simulation để chạy kịch bản bay giả lập trên kế hoạch đã cấp phép khi không kết nối phần cứng autopilot ngoài.",
            simulationPoints: [
                "Khởi chạy phiên mô phỏng với tốc độ bay, hệ số thời gian (x) và mức pin ban đầu tùy chỉnh, hoặc bật/tắt thiết bị ảo.",
                "Tiêm sự cố thử nghiệm (GPS Failure, Battery Drain, C2 Link Lost, Motor Failure, Geofence Breach) để kiểm thử cảnh báo và failsafe.",
                "Chạy kiểm chuẩn Monte Carlo 4D Foresight trong tab Benchmark.",
            ],
            openSimulation: "Mở Mô phỏng",
            sitlTitle: "Kết nối PX4 / Gazebo SITL ngoài (MAVLink v2)",
            sitlDesc:
                "Kết nối trực tiếp PX4 SITL + Gazebo tới Telemetry Gateway qua MAVLink v2 UDP trên cùng quy trình kế hoạch bay UTM.",
            sitlSpecs: [
                { label: "Cổng MAVLink UDP", value: "UDP :14540" },
                { label: "Ánh xạ hệ thống", value: "PX4-1 / MAV_SYS_ID=1" },
                { label: "Nguồn viễn trắc", value: 'source = "mavlink"' },
                { label: "Xác nhận lệnh", value: "COMMAND_ACK (#77)" },
            ],
            sitlNote:
                'Đăng ký thiết bị trong Connectivity với mã PX4-1 (hoặc khai báo metadata mavlinkSystemId). Khi Telemetry Gateway nhận source = "mavlink", Simulation tự động nhường luồng để không ghi đè dữ liệu PX4.',
            openConnectivity: "Mở Kết nối thiết bị",
        },
    },
    contextualHelp: {
        openHelp: "Mở hướng dẫn màn hình",
        closeHelp: "Đóng ngăn hướng dẫn",
        drawerTitle: "Hướng dẫn ngữ cảnh",
        screenPurpose: "Mục đích màn hình",
        operatingRoles: "Vai trò thao tác",
        yourRoleTag: "Vai trò của bạn",
        operationalSteps: "Các bước vận hành chính",
        mapShortcutsTitle: "Phím tắt bản đồ Cesium 3D/2D",
        openFullGuide: "Mở sổ tay đầy đủ",
        guideSectionRef: "Mục liên quan",
        routeLabel: "Đường dẫn",
        topics: {
            dashboard: {
                title: "Trung tâm điều hành",
                purpose:
                    "Theo dõi toàn cảnh chuyến bay đang hoạt động, trạm Hub trực tuyến, đội bay, xung đột phân cách và lưu lượng 3D Cesium trực tiếp.",
                steps: [
                    "Kiểm tra nhãn trạng thái ở tiêu đề để biết số luồng WebSocket trực tiếp hoặc cảnh báo suy giảm dịch vụ.",
                    "Nhấp vào các ô KPI để chuyển nhanh tới Chuyến bay, Trạm Hub, Drone hoặc Xung đột đang mở.",
                    "Dùng thanh công cụ bản đồ để bật dự báo 4D Foresight, đổi chế độ 3D/2D hoặc đặt lại góc nhìn.",
                    "Nhấp vào tàu bay trên bản đồ để xem nhanh tọa độ, độ cao, pin và nhật ký chuyến bay.",
                ],
            },
            controlCenter: {
                title: "Điều hành bay & Lệnh C2",
                purpose:
                    "Giám sát các chuyến bay đang thực thi trên Operations Radar, theo dõi thông số viễn trắc và phát lệnh C2 tới tàu bay.",
                steps: [
                    "Chọn chuyến bay đang hoạt động ở cột Live Telemetry hoặc nhấp trực tiếp lên vệt bay trên bản đồ.",
                    "Bật/tắt các lớp Follow UAV, Airspace, Hubs và ADS-B trên thanh đầu bản đồ để tối ưu quan sát.",
                    "Kiểm tra trạng thái kết nối C2 và sai lệch hành lang (XTE và chênh cao) trước khi gửi lệnh.",
                    "Dùng bảng Flight Control để gửi lệnh Takeoff, Hover, Resume, RTH, Land hoặc ESTOP có xác nhận.",
                    "Theo dõi Recent Commands và Active Alerts bên dưới để xác nhận phản hồi COMMAND_ACK.",
                ],
            },
            connectivity: {
                title: "Kết nối thiết bị",
                purpose:
                    "Đăng ký thiết bị viễn trắc trên drone hoặc cầu nối PX4/MAVLink, cấp phát chứng thư mTLS X.509 và điều chỉnh tần suất gửi dữ liệu.",
                steps: [
                    "Bấm Register Device, chọn Drone liên kết và nhập mã định danh (ví dụ PX4-1 tương ứng MAVLink sysId=1).",
                    "Mở mục X.509 Certificate trong menu thao tác để cấp mới, xoay vòng chứng thư 90 ngày và tải Root CA.",
                    "Điều chỉnh Telemetry Mode (Idle, Normal 1 Hz, Enhanced 2 Hz, Emergency 10 Hz) theo giai đoạn bay.",
                    "Gửi Ping Heartbeat kiểm tra kết nối hoặc thu hồi thiết bị khi cần ngắt phiên.",
                ],
            },
            simulation: {
                title: "Mô phỏng chuyến bay",
                purpose:
                    "Chạy các chuyến bay giả lập trên kế hoạch đã cấp phép, tiêm lỗi thử nghiệm, bật/tắt thiết bị ảo và chạy kiểm chuẩn 4D Foresight.",
                steps: [
                    "Bấm Launch Simulation, chọn chuyến bay đã được ATC cấp phép và thiết lập tốc độ, hệ số thời gian (x) và mức pin đầu.",
                    "Mở chi tiết phiên đang chạy để tiêm kịch bản lỗi (GPS Failure, Battery Drain, C2 Link Lost, Motor Failure, Geofence Breach).",
                    "Chuyển sang tab Virtual Devices để bật hoặc tắt nguồn các thiết bị mô phỏng.",
                    "Chuyển sang tab Benchmark để chạy thử nghiệm Monte Carlo 4D Foresight.",
                ],
            },
            missions: {
                title: "Quản lý nhiệm vụ",
                purpose:
                    "Quản lý mẫu nhiệm vụ nhiều chặng, nhân bản tuyến bay, lập lịch khởi hành và kích hoạt điều phối đội bay tự động.",
                steps: [
                    "Tìm kiếm nhiệm vụ theo mã, tên hoặc trạng thái, hoặc bấm New Mission để mở trình dựng tuyến 3D.",
                    "Bấm Execute Mission trên mẫu sẵn sàng để xem trước từng chặng bay, biên pin và giao cắt không phận.",
                    "Chọn tự động gán drone tối ưu hoặc chọn thủ công, bật Auto-Split qua trạm sạc nếu cần rồi khởi chạy.",
                    "Dùng menu thao tác dòng để lên lịch, đưa về bản nháp hoặc nhân bản nhiệm vụ.",
                ],
            },
            missionEditor: {
                title: "Trình soạn thảo Nhiệm vụ 3D",
                purpose:
                    "Thiết kế tuyến nhiệm vụ 3D nối các trạm Hub, cấu hình điểm dừng trung gian, hồ sơ vận hành và kiểm tra mặt cắt độ cao.",
                steps: [
                    "Nhập thông tin nhiệm vụ, chọn Trạm đi/đến và cấu hình chế độ VLOS/BVLOS cùng phương án mất liên kết C2.",
                    "Dùng thanh công cụ bản đồ (Add, Draw, Hub-to-Hub) để đặt điểm bay theo độ cao chuẩn mét.",
                    "Kiểm tra biểu đồ Altitude Profile dưới bản đồ để phát hiện vùng vi phạm trần hoặc sàn không phận.",
                    "Mở tab Waypoints để chèn trạm sạc trung gian hoặc chạy Auto-Plan, sau đó lưu hoặc thực thi.",
                ],
            },
            flights: {
                title: "Quản lý chuyến bay",
                purpose:
                    "Theo dõi toàn bộ chuyến bay từ dự kiến, đã cấp phép, đang bay đến hoàn thành; thẩm định tiền bay và cấp phép ATC.",
                steps: [
                    "Lọc danh sách theo số hiệu chuyến bay, mã drone, trạm Hub hoặc trạng thái vận hành.",
                    "Bấm New Flight Plan để đăng ký chuyến bay đơn tuyến kèm khung giờ 4D dự kiến.",
                    "Mở chuyến bay chờ duyệt để kiểm tra Route Feasibility và đánh giá rủi ro SORA v2.5 trước khi ATC cấp phép.",
                    "Từ thao tác dòng, mở Flight Cockpit cho chuyến đang bay hoặc Replay Dossier sau khi hạ cánh.",
                ],
            },
            flightEditor: {
                title: "Trình lập Kế hoạch bay",
                purpose:
                    "Tạo hoặc cập nhật kế hoạch bay 4D, kiểm tra tính khả thi năng lượng, vùng trời và trình kiểm soát không lưu phê duyệt.",
                steps: [
                    "Chọn Drone khả dụng, Trạm đi, Trạm đến, Pilot ID, độ cao hành trình và biên hành lang an toàn.",
                    "Đặt hoặc chỉnh sửa các điểm bay trên bản đồ Cesium và đối chiếu mặt cắt độ cao.",
                    "Thiết lập khung giờ cất cánh và hạ cánh 4D trong tab Schedule.",
                    "Lưu kế hoạch bay, mở Briefing kiểm tra thời tiết/NOTAM/không phận và chờ ATC cấp phép.",
                ],
            },
            flightDetail: {
                title: "Chi tiết & Replay Chuyến bay",
                purpose:
                    "Kiểm tra kế hoạch bay, tính khả thi, SORA và cấp phép ATC khi chưa kết thúc, hoặc tua lại hộp đen Replay Dossier sau khi bay.",
                steps: [
                    "Kiểm tra kết luận Feasibility (FEASIBLE / MARGINAL / NO GO) và chỉ số SORA v2.5 trước khi cấp phép hoặc cất cánh.",
                    "Mở Briefing để xem tổng hợp METAR/TAF, lưu lượng ADS-B, NOTAM và vùng không phận dọc tuyến.",
                    "Với chuyến đã cấp phép hoặc đang bay, mở Flight Cockpit để điều hành với đồng hồ HUD trực tuyến.",
                    "Với chuyến đã kết thúc, dùng thanh tua Replay Dossier và tab Audit để rà soát viễn trắc, lệnh C2 và sự kiện an toàn.",
                ],
            },
            flightCockpit: {
                title: "Buồng lái tác chiến 3D",
                purpose:
                    "Điều hành chuyên sâu một chuyến bay trên nền tối tương phản cao với đồng hồ HUD trực tuyến, chỉ số tuân thủ 4D SLA và lệnh C2.",
                steps: [
                    "Theo dõi tuân thủ 4D trên thanh đỉnh (XTE và lệch độ cao), trạng thái C2 link và cảnh báo tức thời.",
                    "Dùng các nút trên thanh đỉnh để bật/tắt Follow UAV, Fit Route, Airspace, Hubs và ADS-B.",
                    "Mở ngăn bên với 3 tab Telemetry, Tactical C2 và Safety để đổi độ cao/tốc độ hoặc chọn điểm GOTO trên bản đồ.",
                    "Thực hiện cấp phép nhanh (ATC/Admin) hoặc kích hoạt Abort khi biên an toàn bị vượt.",
                ],
            },
            fleet: {
                title: "Điều phối đội bay (Fleet)",
                purpose:
                    "Cân đối số lượng UAV sẵn sàng giữa các trạm Hub, điều phối chuyển trạm và cấu hình trọng số chấm điểm tự động.",
                steps: [
                    "Theo dõi mức sử dụng bãi đáp và danh sách drone đang đỗ tại mỗi trạm trong tab Hub Status.",
                    "Mở tab Rebalancing và bấm Analyze Needs để phát hiện trạm thiếu hụt và đề xuất chuyển trạm.",
                    "Phê duyệt thực thi tác vụ điều phối hoặc tạo Manual Rebalance giữa trạm nguồn và trạm đích.",
                    "Mở Configuration để kích hoạt hồ sơ mẫu hoặc chỉnh bộ trọng số chấm điểm tổng bằng 100%.",
                ],
            },
            drones: {
                title: "Danh sách Drone",
                purpose:
                    "Đăng ký tàu bay UAV, khai báo thông số pin và lực đẩy, gán trạm gốc và xác thực định danh Remote ID.",
                steps: [
                    "Bấm Register Drone để nhập số đăng bạ, hãng sản xuất, mẫu tàu bay, Home Hub và dung lượng pin (Wh).",
                    "Mở mục Advanced Energy & Performance để cập nhật tốc độ bay, công suất và giới hạn gió cho bài toán khả thi.",
                    "Điền mã CTA-2063-A, mã đăng ký VN và trọng lượng cất cánh MTOW ở phần quy chuẩn.",
                    "Lọc danh sách theo trạng thái hoặc loại biên tàu bay ngưng khai thác (chỉ Admin).",
                ],
            },
            hubs: {
                title: "Trạm bay (Vertiport Hubs)",
                purpose:
                    "Quản lý tọa độ bãi đáp, vùng trụ bảo vệ không phận, sức chứa đồng thời và tiêu chuẩn hình học FAA AC 150/5390-2D.",
                steps: [
                    "Chuyển đổi giữa chế độ Split (bảng kèm bản đồ Cesium) và Table ở góc trên phải.",
                    "Chọn một trạm trên bảng hoặc bản đồ để làm nổi bật trụ bảo vệ không phận và tải bãi đáp.",
                    "Bấm Add Hub (Admin) hoặc Edit Specifications (Admin / Hub Operator) rồi nhấp bản đồ để đặt tọa độ.",
                    "Kiểm tra kích thước TLOF, FATO, Safety Area và ngưỡng Floor/Ceiling trước khi lưu hoặc chuyển sang Maintenance.",
                ],
            },
            organizations: {
                title: "Tổ chức khai thác",
                purpose:
                    "Quản lý danh mục đơn vị khai thác UAV, đối tác và cơ quan quản lý trong hệ sinh thái UTM.",
                steps: [
                    "Tìm kiếm tổ chức theo tên, mã đăng ký hoặc thông tin liên hệ.",
                    "Bấm Register Organization (Admin) để khai báo đơn vị khai thác, khách hàng doanh nghiệp hoặc nhà chức trách.",
                    "Cập nhật phân loại tổ chức, trạng thái hoạt động và đầu mối liên hệ khi có thay đổi.",
                    "Ngưng kích hoạt tổ chức từ menu thao tác dòng khi chấm dứt khai thác.",
                ],
            },
            airspace: {
                title: "Không phận & Geofencing",
                purpose:
                    "Tra cứu vùng cấm bay NFZ, vùng hạn chế và hành lang Hub, đồng thời chạy kiểm tra giao cắt không phận 4D trước khi bay.",
                steps: [
                    "Lọc danh sách vùng trời theo mã, tên, trạng thái hoặc mức độ hạn chế ED-269.",
                    "Bấm Pre-Flight Check để kiểm tra tuyến 4D giữa hai tọa độ có cắt vùng cấm hay hạn chế hay không.",
                    "Bấm Add Zone (Admin / ATC) để mở trình vẽ vùng cấm hình tròn hoặc đa giác 3D.",
                    "Mở chi tiết từng vùng để xem mốc cao độ (AGL/AMSL), khung giờ hiệu lực và đơn vị chủ quản.",
                ],
            },
            airspaceEditor: {
                title: "Trình vẽ Không phận 3D",
                purpose:
                    "Vẽ vùng cấm hoặc hành lang không phận dạng tròn/đa giác trên Cesium, khóa dải cao độ AGL/AMSL và thuộc tính ED-269.",
                steps: [
                    "Nhập mã vùng, tên, phân loại (như No-fly zone hoặc Hub corridor) và cao độ Floor/Ceiling theo mét.",
                    "Chọn mốc cao độ (AGL hoặc AMSL), mức hạn chế ED-269, lý do và thời gian hiệu lực.",
                    "Mở tab Boundary, chọn Circle hoặc Polygon rồi nhấp trên bản đồ Cesium để đặt tâm hoặc các đỉnh bao.",
                    "Dùng Undo hoặc Clear trên thanh bản đồ để tinh chỉnh hình học trước khi lưu (Admin/ATC) hoặc xóa (chỉ Admin).",
                ],
            },
            weather: {
                title: "Thời tiết & Tin tức hàng không",
                purpose:
                    "Đánh giá điều kiện Go/No-Go tại trạm Hub, đọc bản tin METAR/TAF/SIGMET, lọc thông báo NOTAM và theo dõi lưu lượng ADS-B.",
                steps: [
                    "Kiểm tra ma trận Go/No-Go và chọn một Hub để xem tốc độ gió, gió giật, tầm nhìn, QNH và dự báo 24 giờ.",
                    "Mở tab METAR / TAF / SIGMET để theo dõi quan trắc sân bay và cảnh báo thời tiết nguy hiểm.",
                    "Chuyển sang NOTAM Board để lọc theo FIR, mức độ nghiêm trọng hoặc khu vực hạn chế UAS TFR.",
                    "Mở Live ADS-B Traffic để giám sát độ cao, mã squawk và trạng thái tàu bay có người lái lân cận.",
                ],
            },
            conflicts: {
                title: "Xung đột không phận",
                purpose:
                    "Phát hiện, mô phỏng trước và giải tỏa mất phân cách 4D hoặc xâm phạm vùng trời dựa trên CPA/TCPA và quy tắc SERA.3210.",
                steps: [
                    "Bấm Run Airspace Scan để kích hoạt quét phân cách và vùng cấm ngay trên toàn bộ lưu lượng đang bay.",
                    "Chọn một xung đột đang mở để đưa bản đồ tới điểm CPA, xác định tàu bay phải nhường đường theo SERA.3210.",
                    "Bấm Resolve để xem các phương án đề xuất từ Tactical Advisor (hover, đổi độ cao, chỉnh tốc độ, đổi tuyến).",
                    "Áp dụng phương án giải tỏa để gửi lệnh C2 và chuyển hồ sơ sang lịch sử đã xử lý.",
                ],
            },
            emergency: {
                title: "Ứng phó khẩn cấp",
                purpose:
                    "Xử lý sự cố UAV khẩn cấp, bật/tắt chế độ giám sát Supervised Mode, xem lại hộp đen sự cố và cấu hình quy trình tự động.",
                steps: [
                    "Bật Supervised Mode trên thanh tiêu đề khi cần người điều hành xác nhận trước khi chạy lệnh failsafe.",
                    "Xác nhận hoặc từ chối các lệnh đang chờ (RTH, LAND, HOVER, ESTOP) trước khi hết thời gian đếm ngược.",
                    "Mở Protocols để chỉnh hành động ứng phó mặc định và thời gian chờ theo từng loại sự cố.",
                    "Dùng tab Incident History và Trend Analysis để phát lại khung hộp đen và lưu kết luận nguyên nhân gốc.",
                ],
            },
            developer: {
                title: "Cổng nhà phát triển",
                purpose:
                    "Cấp khóa API cho nhà sản xuất OEM, kiểm thử trực tiếp endpoint tại API Playground và tải chứng thư Root CA (chỉ Admin).",
                steps: [
                    "Bấm Create API Key, nhập tên nhà sản xuất, thời hạn hiệu lực và sao chép ngay khóa bí mật hiển thị một lần.",
                    "Chọn đúng phạm vi quyền (ghi viễn trắc, đăng ký drone, đọc trạng thái) cho cầu nối OEM.",
                    "Mở API Playground để thử nghiệm gửi request HTTP kèm header X-API-Key tới các endpoint.",
                    "Chuyển sang Docs & Root CA để tải chứng thư gốc và mở tài liệu Swagger API.",
                ],
            },
            settings: {
                title: "Cài đặt & Phân quyền",
                purpose:
                    "Kiểm tra hồ sơ tài khoản và ma trận 12 quyền RBAC hiện hành, chuyển ngôn ngữ EN/VI và đặt chế độ bản đồ mặc định.",
                steps: [
                    "Kiểm tra Operator Profile và Ma trận phân quyền RBAC để nắm rõ các thao tác được cấp cho vai trò của bạn.",
                    "Chuyển ngôn ngữ hiển thị giữa English và Tiếng Việt đồng bộ toàn giao diện và thông báo lỗi.",
                    "Đặt Default Projection (2D Flat hoặc 3D Globe) và lớp nền mặc định cho toàn bộ bản đồ tác chiến.",
                    "Truy cập nhanh Swagger UI hoặc đăng xuất an toàn khi kết thúc ca làm việc.",
                ],
            },
        },
    },
};
