import type { enGuideCoreAndRoles } from "../../en/guide/coreAndRoles";

export const viGuideCoreAndRoles: typeof enGuideCoreAndRoles = {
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
            "Quy trình thao tác chi tiết từng bước, từ điển ý nghĩa từng trường dữ liệu, vòng đời trạng thái, phân quyền 4 vai trò RBAC, bản đồ 3D/4D và kết nối PX4 SITL.",
        activeSessionBanner: "Phiên đang hoạt động: {username} ({roles})",
        guestBanner:
            "Chế độ tra cứu công khai. Đăng nhập để làm nổi bật quyền hạn vai trò của bạn và mở trực tiếp các màn hình nghiệp vụ.",
        sectionNavAria: "Các chương hướng dẫn vận hành",
        prevSection: "Chương trước",
        nextSection: "Chương tiếp theo",
    },
    sections: {
        quickstart: "01. Quy trình tổng thể",
        roles: "02. Phân quyền 4 vai trò",
        registryAssets: "03. Hạ tầng, Drone & Kết nối",
        tacticalMap: "04. Bản đồ 3D, Không phận & Khí tượng",
        flightOperations: "05. Nhiệm vụ, Chuyến bay & Đội bay",
        safetySimulation: "06. Điều hành C2, An toàn & PX4 SITL",
    },
    commonTables: {
        fieldCol: "Trường thông tin / Tham số",
        unitRuleCol: "Quy tắc / Đơn vị",
        purposeCol: "Mục đích nghiệp vụ & cách hệ thống sử dụng",
        statusCol: "Trạng thái",
        meaningCol: "Ý nghĩa trạng thái",
        impactCol: "Khi nào xảy ra & tác động điều phối / C2",
        stepResultLabel: "Kiểm tra hệ thống:",
        allowedRolesLabel: "Phân quyền:",
        openModuleCta: "Mở {screen}",
    },
    toc: {
        sidebarAria: "Mục lục trang hiện tại",
        navAria: "Điều hướng mục lục trên trang",
        title: "Mục lục trang này",
        mobileToggleLabel: "Mục lục trang này",
        chapterCounter: "Chương {current} / {total}",
        relatedRoutesHeading: "Mở nhanh màn hình",
        backToTop: "Lên đầu trang",
        routes: {
            dashboard: "Trung tâm điều hành",
            controlCenter: "Điều hành bay",
            connectivity: "Kết nối thiết bị",
            simulation: "Mô phỏng",
            missions: "Nhiệm vụ",
            newMission: "Tạo nhiệm vụ",
            flights: "Chuyến bay",
            fleet: "Đội bay",
            drones: "Drone",
            hubs: "Trạm Hub",
            organizations: "Tổ chức",
            airspace: "Không phận",
            weather: "Khí tượng & AIS",
            conflicts: "Xung đột",
            emergency: "Khẩn cấp",
            developer: "Cổng OEM",
            settings: "Cài đặt",
        },
        items: {
            qsWorkflow: "Tổng quan vận hành",
            qsHowto: "Cấu trúc sổ tay",
            qsPipeline: "Luồng vận hành 6 bước",
            qsSteps: "Quy trình 6 bước",
            qsChecklist: "Chốt kiểm soát an toàn",
            rolesHandoff: "Bàn giao 4 vai trò",
            rolesMatrix: "Ma trận quyền hạn",
            rolesTiers: "Cấp độ truy cập",
            rolesAccounts: "Tài khoản & Cài đặt",
            regOrganizations: "Tổ chức khai thác",
            regOrganizationsSteps: "Đăng ký & quản trị",
            regOrganizationsRef: "Thông tin & trạng thái",
            regHubs: "Trạm bay Hub",
            regHubsSteps: "Tạo trạm & đặt tọa độ",
            regHubsFields: "Thông số & chuẩn FAA",
            regHubsStatuses: "Trạng thái trạm",
            regDrones: "Quản lý Drone",
            regDronesSteps: "Đăng ký & hiệu chỉnh",
            regDronesFields: "Thông số kỹ thuật",
            regDronesStatuses: "Trạng thái Drone",
            regConnectivity: "Kết nối thiết bị",
            regConnectivitySteps: "Gắn thiết bị & chứng thư",
            regConnectivityRef: "Tần suất & trạng thái",
            mapControls: "Bản đồ 3D/2D",
            mapGestures: "Thao tác & lớp nền",
            mapColors: "Quy ước màu sắc",
            mapAirspace: "Không phận & vùng cấm",
            mapAirspaceSteps: "Vẽ vùng & kiểm tra",
            mapAirspaceDatum: "Mốc AGL/AMSL & thông số",
            mapAirspaceStatuses: "Phân loại & trạng thái",
            mapWeather: "Thời tiết & AIS",
            mapWeatherSteps: "Xem Go/No-Go & NOTAM",
            mapWeatherRef: "Chỉ số & trạng thái",
            opsMissions: "Nhiệm vụ bay",
            opsMissionsSteps: "Tạo tuyến & thực thi",
            opsMissionsFields: "Thông số & điểm sạc",
            opsMissionsStatuses: "Trạng thái nhiệm vụ",
            opsFlights: "Kế hoạch bay & ATC",
            opsFlightsSteps: "Lập kế hoạch & cấp phép",
            opsFlightsFields: "Hành lang 4D & SORA",
            opsFlightsStatuses: "Trạng thái chuyến bay",
            opsFleet: "Điều phối đội bay",
            opsFleetSteps: "Phân tích & điều chuyển",
            opsFleetRef: "Trọng số & trạng thái",
            safeC2: "Điều hành bay & C2",
            safeC2Steps: "Giám sát & gửi lệnh C2",
            safeC2Conformance: "Tuân thủ hành lang 4D",
            safeC2Commands: "Lệnh C2 & phản hồi",
            safeConflicts: "Xung đột không phận",
            safeConflictsSteps: "Quét & giải tỏa xung đột",
            safeConflictsStatuses: "Mức độ & trạng thái",
            safeEmergency: "Ứng phó khẩn cấp",
            safeEmergencySteps: "Xử lý sự cố & hộp đen",
            safeEmergencyStatuses: "Trạng thái sự cố",
            safeSimOem: "Mô phỏng & PX4 SITL",
            safeSimSteps: "Chạy giả lập & tiêm lỗi",
            safePx4Oem: "Kết nối PX4 & cổng OEM",
        },
    },
    navGroups: {
        gettingStarted: "Bắt đầu",
        infrastructure: "Hạ tầng & thiết bị",
        mapAirspace: "Bản đồ & không phận",
        flightOps: "Nhiệm vụ & chuyến bay",
        safetySim: "An toàn & mô phỏng",
    },
    topics: {
        quickstart: {
            title: "Sổ tay vận hành",
            summary:
                "Quy trình thao tác chi tiết từng bước, từ điển trường dữ liệu, vòng đời trạng thái, phân quyền 4 vai trò RBAC, bản đồ 3D/4D và kết nối PX4 SITL.",
        },
        roles: {
            title: "Vai trò & phân quyền",
            summary:
                "Hệ thống áp dụng mô hình phân quyền 4 vai trò, kiểm soát nhất quán từ lúc đăng nhập đến từng thao tác nghiệp vụ.",
        },
        organizations: {
            title: "Tổ chức khai thác",
            summary:
                "Mọi trạm Vertiport Hub, tàu bay Drone và đơn vị điều hành đều gắn với một Tổ chức hợp pháp để quản lý quyền sở hữu, kiểm toán và ngoại lệ vùng trời.",
        },
        hubs: {
            title: "Trạm bay Hub",
            summary:
                "Trạm Vertiport định nghĩa tọa độ cất/hạ cánh và sạc pin cùng trụ không phận bảo vệ 3D và kích thước bãi đáp vật lý theo chuẩn FAA AC 150/5390-2D.",
        },
        drones: {
            title: "Quản lý Drone",
            summary:
                "Mỗi bản ghi Drone lưu dung lượng pin Wh, công suất bay/treo, tốc độ, giới hạn gió và MTOW để phục vụ tính khả thi EnergyMath, thời tiết, SORA và điều phối đội bay.",
        },
        connectivity: {
            title: "Kết nối thiết bị",
            summary:
                "Phân hệ Kết nối gắn bộ phát viễn trắc vật lý hoặc PX4 SITL vào Drone bằng chứng thư X.509 mTLS RSA-2048 hạn 90 ngày và điều chỉnh tần số báo cáo thích ứng.",
        },
        "map-controls": {
            title: "Bản đồ 3D/2D",
            summary:
                "Vận hành bản đồ chiến thuật 3D/2D dùng chung với bảng điều khiển Dark Slate đồng nhất, lưu cấu hình chiếu người dùng, 5 lớp bản đồ nền và quy ước màu tiêu chuẩn.",
        },
        airspace: {
            title: "Không phận & vùng cấm",
            summary:
                "Thiết lập vùng cấm bay 3D, khu vực hạn chế và hành lang trạm Hub theo mốc cao độ AGL hoặc AMSL để tự động kiểm tra mọi Nhiệm vụ và Kế hoạch bay.",
        },
        weather: {
            title: "Thời tiết & AIS",
            summary:
                "Nguồn tin hàng không bên ngoài cập nhật quan trắc khí tượng, điện văn NOTAM và tàu bay ADS-B phục vụ kiểm tra tiền bay tức thì.",
        },
        missions: {
            title: "Nhiệm vụ bay",
            summary:
                "Nhiệm vụ (Mission) là kịch bản tuyến bay 3D/4D tái sử dụng nối giữa các trạm Vertiport, hỗ trợ chèn trạm sạc trung gian và tự động chấm điểm chọn Drone tối ưu.",
        },
        flights: {
            title: "Kế hoạch bay & ATC",
            summary:
                "Mỗi Kế hoạch bay là cam kết quỹ đạo 4D cụ thể gắn chặt một Drone, Phi công, hành lang an toàn, thẩm định EnergyMath, đánh giá SORA v2.5 SAIL và phê duyệt ATC.",
        },
        fleet: {
            title: "Điều phối đội bay",
            summary:
                "Phân hệ Đội bay ngăn tình trạng trạm thiếu tàu bay hoặc quá tải chỗ đỗ bằng cách theo dõi tồn kho thời gian thực, đề xuất bay chuyển trạm và chỉnh trọng số gán tàu.",
        },
        "control-center": {
            title: "Điều hành bay & C2",
            summary:
                "Giám sát nhiều chuyến bay tại Điều hành bay hoặc mở Buồng lái 3D nền tối cho từng tàu bay để theo dõi tuân thủ 4D và phát lệnh C2 trực tiếp.",
        },
        conflicts: {
            title: "Xung đột không phận",
            summary:
                "Bộ máy 4D Foresight chiếu trước quỹ đạo (3, 5, 10 phút) để tính điểm tiếp cận gần nhất CPA, thời gian TCPA và quy tắc nhường đường SERA.3210.",
        },
        emergency: {
            title: "Ứng phó khẩn cấp",
            summary:
                "Quản lý quy trình failsafe tự động hoặc có người xác nhận trên 17 nhóm lỗi (pin, mất C2, GNSS, động cơ, vi phạm vùng trời, va chạm, thời tiết, Remote ID), lệnh đình chỉ bay và tua dữ liệu hộp đen theo từng khung hình.",
        },
        simulation: {
            title: "Mô phỏng & PX4 SITL",
            summary:
                "Diễn tập quy trình bay với dịch vụ Simulation tích hợp, kết nối PX4 SITL + Gazebo qua MAVLink v2 UDP :14540 hoặc cấp khóa API phân quyền cho cổng đối tác OEM.",
        },
    },
    actions: {
        copyPage: "Sao chép trang dạng Markdown",
        copied: "Đã sao chép Markdown",
        copyPageLink: "Sao chép liên kết trang",
        linkCopied: "Đã sao chép liên kết",
        copySectionLink: "Sao chép liên kết mục",
        openMenu: "Mở danh mục hướng dẫn",
        closeMenu: "Đóng danh mục hướng dẫn",
        menuLabel: "Danh mục",
        prevPage: "Trang trước",
        nextPage: "Trang tiếp",
        contextManualLabel: "Sổ tay vận hành UTM",
        contextScopeLabel: "4 vai trò RBAC · EN / VI",
        guestContextNote: "Chế độ tra cứu công khai",
        overviewHeading: "Tổng quan vận hành",
        sidebarNavAria: "Điều hướng sổ tay vận hành",
        paginationAria: "Điều hướng trang sổ tay",
        rolesBadgeLabel: "Vai trò thao tác",
    },
    quickstart: {
        heading: "Quy trình vận hành chuẩn đầu-cuối",
        lead: "Thực hiện tuần tự 6 giai đoạn từ khi đăng nhập ca trực, rà soát hạ tầng, lập lộ trình 4D, xin huấn lệnh ATC đến giám sát viễn trắc 3D và hậu kiểm hộp đen.",
        overviewBody: [
            "Hệ thống điều hành UTM điều phối lưu lượng tàu bay không người lái (UAS) xuyên suốt từ trạm cất hạ cánh Vertiport, vùng trời geofencing 3D, lập quỹ đạo 4D đến điều hành lệnh C2 trực tuyến.",
            "Mỗi mục trong sổ tay gắn trực tiếp với màn hình nghiệp vụ, quy tắc kiểm tra tự động và vòng đời trạng thái. Hãy đăng nhập SSO để làm nổi bật quyền hạn vai trò và mở thẳng từng màn hình.",
        ],
        howToHeading: "Cấu trúc sổ tay",
        howToIntro: "Sổ tay được chia thành năm nhóm chuyên đề vận hành:",
        howToItems: [
            {
                slug: "roles",
                label: "Bắt đầu & phân quyền RBAC",
                description:
                    "Chốt kiểm tra đầu-cuối, trình tự bàn giao ca trực và ma trận 12 phân hệ giữa admin, hub_operator, pilot và atc.",
            },
            {
                slug: "drones",
                label: "Hạ tầng & đội bay",
                description:
                    "Đăng ký tổ chức, hình học bãi đáp FAA, thông số pin/động lực Drone và chứng thư thiết bị X.509 RSA-2048.",
            },
            {
                slug: "airspace",
                label: "Bản đồ, không phận & AIS",
                description:
                    "Thao tác Cesium 3D/2D, thiết lập vùng cấm ED-269 theo mốc cao độ AGL/AMSL và rà soát khí tượng METAR/NOTAM/ADS-B.",
            },
            {
                slug: "flights",
                label: "Nhiệm vụ & điều hành bay",
                description:
                    "Mẫu Nhiệm vụ 4D tái sử dụng, thẩm định năng lượng và SORA v2.5 SAIL cho Kế hoạch bay, phê duyệt ATC và cân bằng đội bay.",
            },
            {
                slug: "control-center",
                label: "C2, an toàn & mô phỏng",
                description:
                    "Giám sát radar và Buồng lái 3D, giải tỏa xung đột 4D Foresight, tua hộp đen sự cố khẩn cấp và tích hợp PX4 SITL / cổng OEM.",
            },
        ],
        railHeading: "Sơ đồ luồng vận hành 6 giai đoạn",
        railAria: "Sơ đồ quy trình vận hành 6 bước",
        stepsHeading: "Quy trình vận hành 6 bước",
        stepsLead:
            "Mỗi giai đoạn đều có chốt kiểm tra tự động trước khi chuyển giao sang vai trò kế tiếp.",
        yourRoleBadge: "Vai trò của bạn",
        openScreen: "Mở {screen}",
        steps: {
            signInClearance: {
                title: "Đăng nhập SSO & kiểm tra phân quyền ca trực",
                summary:
                    "Đăng nhập SSO, mở màn hình Cài đặt để kiểm tra vai trò phiên hiện tại (admin, hub_operator, pilot hoặc atc), đồng thời chọn ngôn ngữ và chế độ chiếu bản đồ 2D/3D mặc định.",
                verification:
                    "Phiên làm việc bảo mật được kích hoạt và tải bảng đối chiếu 12 nhóm quyền tương ứng vai trò của bạn.",
                primaryLabel: "Cài đặt & Phân quyền",
            },
            verifyRegistry: {
                title: "Rà soát hạ tầng hoặc khởi tạo Mô phỏng",
                summary:
                    "Đảm bảo Tổ chức khai thác đang Hoạt động, Trạm đi và Trạm đến (Hub) đang Hoạt động và còn chỗ đỗ trống, Drone ở trạng thái Sẵn sàng (Available) với thông số pin Wh hợp lệ, và các vùng cấm bay NFZ đã được cập nhật.",
                verification:
                    "Bộ đếm tải bãi đáp Hub, huy hiệu định danh/pin của Drone và ranh giới vùng trời ED-269 sẵn sàng cho bước tính khả thi.",
                primaryLabel: "Trạm Hub",
                secondaryLabels: ["Drone", "Không phận", "Mô phỏng"],
            },
            planMission: {
                title: "Thiết kế & thẩm định tuyến Nhiệm vụ 4D",
                summary:
                    "Tại trình soạn thảo Nhiệm vụ 3D, chọn Trạm đi và Trạm đến, đặt chuỗi Waypoint 3D hoặc nối Hub-to-Hub, quan sát biểu đồ Altitude Profile dưới bản đồ để xử lý mọi cảnh báo đỏ ZONE PENETRATION và chèn trạm sạc trung gian nếu vượt tầm pin.",
                verification:
                    "Bộ máy quỹ đạo 4D cục bộ kiểm tra hình học chặng bay và giao cắt trần/sàn không phận trong dưới 5 ms.",
                primaryLabel: "Tạo nhiệm vụ mới",
            },
            submitApproveFlight: {
                title: "Nộp Kế hoạch bay, kiểm tra SORA/Năng lượng & xin ATC cấp phép",
                summary:
                    "Tạo Kế hoạch bay trực tiếp hoặc từ nút Execute Mission. Rà soát kết luận Route Feasibility (Khả thi, Cận biên, Không đạt), mức rủi ro SORA v2.5 SAIL I-VI và hồ sơ Briefing (METAR, NOTAM, ADS-B) trước khi ATC bấm Authorize.",
                verification:
                    "Chuyến bay chuyển từ Dự kiến/Đã lên lịch sang Đã cấp phép (Authorized) và khóa Drone khỏi các khung giờ trùng lặp.",
                primaryLabel: "Tạo chuyến bay mới",
                secondaryLabels: ["Chuyến bay"],
            },
            monitorTelemetrySafety: {
                title: "Giám sát viễn trắc 3D trực tuyến, 4D Foresight & lệnh C2",
                summary:
                    "Bấm Start chuyến bay đã cấp phép (hoặc nhận luồng từ Simulation / PX4 SITL qua UDP :14540). Theo dõi sai lệch ngang XTE, mức pin và dự báo CPA 4D Foresight tại Trung tâm điều hành, Điều hành bay hoặc Buồng lái 3D, phát lệnh C2 khi cần tách giãn.",
                verification:
                    "Dữ liệu tọa độ, trạng thái tuân thủ SLA và phản hồi lệnh C2 cập nhật trực tiếp theo thời gian thực.",
                primaryLabel: "Trung tâm điều hành",
                secondaryLabels: ["Điều hành bay"],
            },
            replayDossier: {
                title: "Hậu kiểm Replay Dossier & nhật ký sự cố sau chuyến bay",
                summary:
                    "Khi chuyến bay chuyển sang Hoàn tất, Đã hủy hoặc Hạ khẩn, mở trang Chi tiết chuyến bay để kéo thanh tua từng khung viễn trắc 3D, kiểm tra lịch sử lệnh C2 và ghi nhận nguyên nhân gốc nếu phát sinh sự cố.",
                verification:
                    "Hệ thống gom chuỗi khung viễn trắc, lịch sử lệnh C2 và cảnh báo an toàn thành hồ sơ Replay Dossier hoàn chỉnh.",
                primaryLabel: "Nhật ký chuyến bay",
            },
        },
        checklistHeading: "Chốt kiểm soát an toàn",
        checklistLead:
            "Đối chiếu 4 chốt nghiệp vụ dưới đây trước khi chuyển trạng thái từ lập kế hoạch sang bay thực tế và đóng ca.",
        checklistItems: [
            {
                field: "Chốt sẵn sàng hạ tầng & phương tiện",
                rule: "Trước khi lập Mission / Flight",
                purpose:
                    "Trạm Hub phải ở trạng thái Hoạt động (Active) và chưa đầy tải; Drone phải ở trạng thái Sẵn sàng (Available) với đầy đủ dung lượng pin Wh, công suất bay/treo W và giới hạn chịu gió m/s; chứng thư X.509 của thiết bị kết nối còn hiệu lực.",
            },
            {
                field: "Chốt thẩm định & cấp phép ATC",
                rule: "Trước khi Authorize / Start",
                purpose:
                    "Kết quả Route Feasibility không ở mức Không đạt (No go), tuyến không cắt qua vùng cấm bay (Prohibited/NFZ), thời tiết tại Hub đạt ngưỡng gió của Drone và khung giờ 4D không trùng xung đột.",
            },
            {
                field: "Chốt giám sát hành lang khi đang bay",
                rule: "Trong khi Active / Diverted",
                purpose:
                    "Giữ trạng thái Conformance ở mức Đúng tuyến (Conforming), theo dõi cảnh báo pin (<= 40% thận trọng, < 20% nguy cấp), độ tươi tín hiệu C2 và hộp thoại đếm ngược xác nhận lệnh cứu nạn trong Supervised Mode.",
            },
            {
                field: "Chốt đóng chuyến & giải phóng đội tàu",
                rule: "Sau khi Hạ cánh / Abort",
                purpose:
                    "Đảm bảo chuyến bay chuyển hẳn sang Hoàn tất (Completed) hoặc Đã hủy (Cancelled) để Drone được giải phóng về Sẵn sàng/Đang sạc, đồng thời lưu kết luận nguyên nhân gốc cho mọi xung đột hoặc sự cố khẩn cấp.",
            },
        ],
    },
    rolesSection: {
        heading: "Ma trận phân quyền 4 vai trò vận hành",
        lead: "Hệ thống áp dụng mô hình phân quyền 4 vai trò, kiểm soát nhất quán từ lúc đăng nhập đến từng thao tác nghiệp vụ.",
        handoffHeading: "Trình tự bàn giao 4 vai trò",
        handoffStepLabel: "Bước {order}",
        activeRoleTag: "Vai trò hiện tại",
        primaryScreensLabel: "Màn hình chính",
        demoAccountLabel: "Tài khoản mẫu",
        capabilityHeading: "Ma trận phân quyền 12 phân hệ",
        matrixMeta: "{roles} vai trò · {domains} phân hệ",
        tiersHeading: "Cấp độ truy cập",
        capabilityCol: "Phân hệ nghiệp vụ",
        accessLabels: {
            full: "Toàn quyền",
            scoped: "Giới hạn",
            read: "Chỉ xem",
            none: "Không cấp",
        },
        accessTierExplain: [
            {
                field: "Toàn quyền (Full control)",
                rule: "Tạo, sửa, phê duyệt, xóa/thu hồi",
                purpose:
                    "Toàn quyền quản trị vòng đời dữ liệu trong phân hệ, bao gồm các thao tác tác động cao như ngưng hoạt động Hub, xóa vùng Không phận, loại biên Drone hoặc cấp khóa API OEM.",
            },
            {
                field: "Giới hạn (Scoped edit)",
                rule: "Tạo & cập nhật trong phạm vi",
                purpose:
                    "Cho phép khởi tạo và chỉnh sửa thông số vận hành (ví dụ Hub Operator cập nhật cấu hình Hub hoặc đăng ký Drone; Pilot xác nhận lệnh ứng phó khẩn cấp) nhưng khóa thao tác xóa vĩnh viễn hoặc sửa quy trình gốc.",
            },
            {
                field: "Chỉ xem (Read only)",
                rule: "Tra cứu, lọc & xem bản đồ",
                purpose:
                    "Cho phép xem bảng dữ liệu, lớp bản đồ 3D, chỉ số khả thi và hồ sơ Replay Dossier để phối hợp liên vai trò nhưng ẩn toàn bộ nút thêm/sửa/xóa.",
            },
            {
                field: "Không cấp (Restricted)",
                rule: "Ẩn menu & chặn truy cập",
                purpose:
                    "Ẩn mục điều hướng trên giao diện và chặn mọi thao tác truy cập trực tiếp.",
            },
        ],
        demoHeading: "Tài khoản mẫu & kiểm tra quyền",
        demoDesc:
            "Liên hệ quản trị viên hệ thống để nhận tài khoản đăng nhập cho từng vai trò, sau đó mở trang Cài đặt để đối chiếu ma trận quyền thực tế của phiên.",
        demoAccountCol: "Tên đăng nhập / Tham chiếu",
        demoRoleCol: "Vai trò được gán",
        demoScopeCol: "Phạm vi vận hành chính",
        hubOperatorDemoNote: "Cấp bởi quản trị viên (hub_operator)",
        openSettingsCta: "Mở Cài đặt & Phân quyền",
        profiles: {
            admin: {
                name: "Quản trị (Admin)",
                responsibility:
                    "Quản trị toàn hệ thống: Tổ chức, tạo/ngưng Hub, xóa Không phận, loại biên Drone, cấu hình quy trình khẩn cấp và khóa API OEM.",
                handoffRole:
                    "Khởi tạo tổ chức khai thác, trạm Hub và khóa tích hợp OEM trước khi mở ca điều hành bay.",
                screens: ["Tổ chức", "Trạm Hub", "Cổng tích hợp OEM"],
            },
            hub_operator: {
                name: "Điều hành trạm Hub (Hub Operator)",
                responsibility:
                    "Vận hành bãi đáp và điều phối đội bay: sửa thông số Hub, cân bằng tải Fleet, đăng ký Drone/thiết bị, lập Mission/Flight và xử lý xung đột.",
                handoffRole:
                    "Duy trì năng lực bãi đáp, trạng thái sẵn sàng đội bay và chứng thư kết nối trước khi phi công nộp kế hoạch.",
                screens: ["Trạm Hub", "Đội bay", "Kết nối thiết bị"],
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
            hubs: "Vòng đời Trạm Hub",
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
};
