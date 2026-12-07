import type { enServerEvents } from "../en/serverEvents";

export const viServerEvents: typeof enServerEvents = {
    serverEvents: {
        CONFLICT_PREDICTED_CONVERGENCE:
            "Dự báo hội tụ quỹ đạo 4D giữa chuyến bay {primaryFlight} và {secondaryFlight} (ngang: {horizM}m, TCPA: {tcpaSec}s)",
        CONFLICT_LOSS_OF_SEPARATION:
            "Mất phân cách giữa chuyến bay {primaryFlight} và {secondaryFlight} (ngang: {horizM}m, đứng: {vertM}m)",
        CONFLICT_AIRSPACE_BREACH: "Phát hiện chuyến bay {flight} xâm nhập vùng không phận hạn chế",
        CONFLICT_AIRSPACE_BREACH_REASON: "Chuyến bay {flight}: {reason}",
        ALERT_LOSS_OF_SEPARATION: "Mất phân cách với chuyến bay {flight} ({horizM}m)",
        ALERT_PREDICTED_SEPARATION_LOSS:
            "Dự báo vi phạm phân cách: ngang {horizM}m (tối thiểu {minHorizM}m), đứng {vertM}m.",
        ALERT_AIRSPACE_BREACH_CRITICAL: "Chuyến bay đã xâm nhập vùng không phận hạn chế",
        ALERT_AIRSPACE_VIOLATION_DEFAULT:
            "Chuyến bay vi phạm giới hạn độ cao hoặc ranh giới không phận",
        ALERT_AUTO_FAILSAFE: "Tự động cứu nạn ({action}) · {incidentText}",
        ALERT_CONFIRMATION_REQUIRED:
            "KHẨN CẤP NGUY CẤP: Lệnh {action} đang chờ xác nhận. Tự động xử lý sau {timeoutSec} giây",
        EMERGENCY_NMAC_SEPARATION_LOSS:
            "NGUY CẤP mất phân cách trên không với chuyến bay {otherFlight} (ngang={horizM}m, đứng={vertM}m)",
        EMERGENCY_BATTERY_RAPID_DISCHARGE:
            "Phát hiện tụt pin nhanh bất thường: {rate}%/phút (giảm {drop}% trong {sec}s, hiện còn {current}%)",
        EMERGENCY_BATTERY_ELEVATED_DISCHARGE:
            "Phát hiện tốc độ tiêu hao pin cao: {rate}%/phút (giảm {drop}% trong {sec}s, hiện còn {current}%)",
        EMERGENCY_BATTERY_EXHAUSTION: "Nguy cơ cạn sạch pin khẩn cấp: chỉ còn {pct}%",
        EMERGENCY_BATTERY_CRITICAL: "Vi phạm ngưỡng pin thấp nguy cấp: còn {pct}%",
        EMERGENCY_BATTERY_LOW: "Cảnh báo pin yếu: còn {pct}%",
        EMERGENCY_SIGNAL_LOST:
            "Kết nối điều khiển C2 suy giảm nghiêm trọng / mất sóng: tín hiệu {signal}%",
        EMERGENCY_SIGNAL_WEAK: "Phát hiện chất lượng tín hiệu C2 yếu: {signal}%",
        EMERGENCY_GPS_LOST: "Mất định vị GPS (HDOP={hdop}, vệ tinh={satellites})",
        EMERGENCY_GPS_DEGRADED: "Suy giảm độ chính xác GPS (HDOP={hdop}, vệ tinh={satellites})",
        EMERGENCY_MOTOR_FAILURE_DESCENT:
            "Phát hiện hạ độ cao mất kiểm soát ({vertSpeed} m/s): nghi ngờ hỏng động cơ",
        EMERGENCY_AIRCRAFT_PROXIMITY_CRITICAL:
            "CẢNH BÁO TIẾP CẬN TÀU BAY: {callsign} ở khoảng cách {distanceM}m",
        EMERGENCY_AIRCRAFT_PROXIMITY_WARNING:
            "Phát hiện tàu bay có người lái {callsign} trong phạm vi {distanceM}m",
        SEED_CONFLICT_PREDEPARTURE_GEOFENCE:
            "Rà soát quỹ đạo trước khởi hành: biên trôi gió của chuyến {flight} tiệm cận ranh giới vùng cấm {zoneName} ({zoneCode}) ở khoảng cách {distanceM}m.",
        SEED_CONFLICT_TACTICAL_SEPARATION:
            "Xung đột phân cách chiến thuật giữa {primaryFlight} và {secondaryFlight} trên khu vực {area}; đã giải tỏa bằng cách nâng độ cao {targetFlight} lên {targetAltM}m.",
        SEED_CONFLICT_CORRIDOR_PROXIMITY:
            "Cảnh báo tiệm cận: chuyến {flight} lệch {distanceM}m khỏi hành lang do gió ngang giật; đã phát lệnh GOTO hiệu chỉnh.",
        SEED_CONFLICT_BATTERY_CRITICAL:
            "Hệ thống giám sát hành lang ghi nhận pin nguy cấp ({pct}%) trên chuyến {flight}; đã đóng sau khi hạ cánh khẩn cấp an toàn.",
        SEED_CONFLICT_WEATHER_GUST:
            "Khuyến cáo gió giật đối lưu tức thời từ bản tin METAR {station} đã tan trong khung bay khảo sát {flight}.",
        SEED_ALERT_GEOFENCE_BUFFER:
            "Khuyến cáo vùng đệm Geofence trước bay: biên trôi gió của chuyến {flight} nằm cách vùng nguy hiểm {zoneName} ({zoneCode}) {distanceM}m.",
        SEED_ALERT_INCIDENT_CONFIRM:
            "Sự cố {incidentNumber} đang chờ trực ban xác nhận: khuyến nghị {action} gần vùng đệm tiếp cận {zoneName} ({zoneCode}).",
        SEED_ALERT_BATTERY_CRITICAL:
            "Phát hiện cạn pin nguy cấp ({pct}%) trên chuyến {flight}; đã hoàn tất hạ cánh khẩn cấp tự động.",
        SEED_ALERT_SEPARATION_CPA:
            "Dự báo mất phân cách giữa {primaryFlight} và {secondaryFlight} (CPA: {cpaM}m sau {tcpaSec} giây).",
        SEED_ALERT_CORRIDOR_EXCEEDED:
            "Chuyến bay {flight} lệch ngang ra ngoài hành lang giới hạn {distanceM}m (ngưỡng: {limitM}m).",
        SEED_ALERT_DRONE_MAINTENANCE:
            "Tàu bay {drone} đã chuyển sang trạng thái BẢO TRÌ sau chu kỳ kiểm tra cánh quay {days} ngày.",
        SEED_ALERT_WIND_GUST: "Ghi nhận gió giật tức thời {gustMs} m/s tại {stationName}.",
        SEED_EMERGENCY_BATTERY_CRITICAL:
            "Pin suy giảm nguy cấp còn {pct}% khi tụt áp nhanh. Đã tự động thực thi lệnh {action} an toàn.",
        SEED_EMERGENCY_GEOFENCE_PROXIMITY:
            "Cảnh báo tiệm cận ranh giới Geofence: kế hoạch điều chuyển chuyến {flight} đi qua cách vùng tiếp cận {zoneName} ({zoneCode}) {distanceM}m.",
        SEED_EMERGENCY_MOTOR_VIBRATION:
            "Ghi nhận xung rung động tức thời trên động cơ #{motorIndex} ({vibration}) khi bay lơ lửng giữa sông; chế độ ổn định lơ lửng đã khôi phục vòng tua chuẩn.",
        SEED_EMERGENCY_GNSS_DEGRADED:
            "Chỉ số GNSS HDOP tăng tạm thời lên {hdop} (vệ tinh={satellites}) gần cụm cao tầng ven sông; đã giữ vị trí bằng cảm biến quang học cho tới khi khóa lại RTK.",
        SEED_EMERGENCY_WIND_SPIKE:
            "Ghi nhận xung gió tức thời từ cảm biến ({gust}) tại {location}; đã xác nhận là bài kiểm tra hiệu chuẩn cảm biến.",
        ENERGY_SOLUTION_REDUCE_PAYLOAD_LABEL: "Giảm tải trọng mang theo",
        ENERGY_SOLUTION_REDUCE_PAYLOAD_DETAIL:
            "Giảm tải trọng từ {currentKg} kg xuống dưới {targetKg} kg để đạt ngưỡng dự phòng năng lượng",
        ENERGY_SOLUTION_CHARGING_STOP_LABEL: "Bổ sung điểm dừng sạc trung gian",
        ENERGY_SOLUTION_CHARGING_STOP_DETAIL:
            "Chèn thêm điểm hành trình tại Hub/Vertiport trung gian để sạc pin giữa chặng",
        ENERGY_SOLUTION_OTHER_DRONE_LABEL: "Phân công Drone dung lượng cao hơn",
        ENERGY_SOLUTION_OTHER_DRONE_DETAIL:
            "Chuyển sang mẫu Drone có dung lượng pin lớn hơn hoặc khả năng chịu gió cao hơn",
        ENERGY_SOLUTION_AWAIT_WIND_LABEL: "Chờ điều kiện gió thuận lợi",
        ENERGY_SOLUTION_AWAIT_WIND_DETAIL:
            "Hoãn nhiệm vụ cho đến khi gió duy trì giảm xuống dưới {targetMs} m/s (hiện tại {currentMs} m/s)",
        ENERGY_EXPLANATION_SUMMARY:
            "Pin khả dụng: {usableWh} Wh (dự phòng 20%), Cần thiết: {requiredWh} Wh (bay bằng: {cruiseWh} Wh, treo tại chỗ: {hoverWh} Wh, lấy độ cao: {climbWh} Wh). Biên độ ròng: {marginPct}%. Kết luận: {verdict}.",
        ENERGY_EXPLANATION_WIND_EXCEEDED:
            "Tốc độ gió duy trì {windMs} m/s vượt giới hạn chịu gió của khung thân ({limitMs} m/s).",
        ENERGY_EXPLANATION_PAYLOAD_EXCEEDED:
            "Khối lượng tải trọng {payloadKg} kg vượt tải trọng tối đa của Drone ({maxPayloadKg} kg).",
        WEATHER_ALERT_WIND_CRITICAL_TITLE: "Tốc độ gió vượt ngưỡng",
        WEATHER_ALERT_WIND_CRITICAL_MSG:
            "Gió duy trì {windMs} m/s vượt giới hạn an toàn Drone {limitMs} m/s",
        WEATHER_ALERT_WIND_WARNING_TITLE: "Tốc độ gió cao",
        WEATHER_ALERT_WIND_WARNING_MSG:
            "Gió duy trì {windMs} m/s vượt ngưỡng cảnh báo {limitMs} m/s",
        WEATHER_ALERT_GUST_CRITICAL_TITLE: "Gió giật mạnh nguy hiểm",
        WEATHER_ALERT_GUST_CRITICAL_MSG: "Gió giật {gustMs} m/s vượt trần an toàn {limitMs} m/s",
        WEATHER_ALERT_GUST_WARNING_TITLE: "Gió giật trung bình",
        WEATHER_ALERT_GUST_WARNING_MSG: "Gió giật {gustMs} m/s vượt ngưỡng cảnh báo {limitMs} m/s",
        WEATHER_ALERT_VISIBILITY_CRITICAL_TITLE: "Tầm nhìn kém",
        WEATHER_ALERT_VISIBILITY_CRITICAL_MSG:
            "Tầm nhìn {visibilityM} m thấp hơn mức tối thiểu VLOS {limitM} m",
        WEATHER_ALERT_VISIBILITY_WARNING_TITLE: "Tầm nhìn suy giảm",
        WEATHER_ALERT_VISIBILITY_WARNING_MSG:
            "Tầm nhìn {visibilityM} m thấp hơn tiêu chuẩn VFR {limitM} m",
        WEATHER_ALERT_THUNDERSTORM_TITLE: "Hoạt động giông bão",
        WEATHER_ALERT_THUNDERSTORM_MSG: "Ghi nhận giông bão đang hoạt động tại tọa độ Hub",
        WEATHER_ALERT_RAIN_TITLE: "Mưa vừa đến mưa to",
        WEATHER_ALERT_RAIN_MSG:
            "Lượng mưa có thể làm suy giảm cảm biến quang học và hiệu suất lực đẩy",
        WEATHER_NOGO_WIND: "Gió duy trì {windMs} m/s vượt giới hạn {limitMs} m/s ({source})",
        WEATHER_CAUTION_WIND:
            "Gió duy trì {windMs} m/s vượt ngưỡng cảnh báo {limitMs} m/s ({source})",
        WEATHER_NOGO_GUST: "Gió giật {gustMs} m/s vượt giới hạn {limitMs} m/s",
        WEATHER_CAUTION_GUST: "Gió giật {gustMs} m/s vượt ngưỡng cảnh báo {limitMs} m/s",
        WEATHER_NOGO_VISIBILITY: "Tầm nhìn {visibilityM} m thấp hơn mức tối thiểu {limitM} m",
        WEATHER_CAUTION_VISIBILITY: "Tầm nhìn {visibilityM} m thấp hơn tiêu chuẩn VFR {limitM} m",
        WEATHER_NOGO_FLIGHT_CATEGORY: "Phân loại điều kiện bay tại sân bay là {category}",
        WEATHER_CAUTION_MVFR: "Phân loại điều kiện bay tại sân bay là MVFR",
        WEATHER_NOGO_THUNDERSTORM: "Phát hiện hoạt động giông bão (mã WMO {wmoCode})",
        WEATHER_CAUTION_PRECIPITATION: "Đang có mưa tại khu vực Hub ({condition})",
        WEATHER_NOGO_SIGMET: "SIGMET nguy hiểm đang hiệu lực trong FIR {firId} ({hazard})",
        WEATHER_CAUTION_SIGMET: "Khuyến cáo SIGMET đang hiệu lực trong FIR {firId} ({hazard})",
        WEATHER_NOGO_CEILING: "Trần mây thấp nhất {ceilingFt} ft AGL dưới ngưỡng LIFR {limitFt} ft",
        WEATHER_CAUTION_CEILING: "Trần mây thấp {ceilingFt} ft AGL (dưới chuẩn VFR {limitFt} ft)",
        FLEET_INELIGIBLE_BATTERY: "Mức pin không đủ cho ngưỡng dự phòng nhiệm vụ",
        FLEET_INELIGIBLE_CAPABILITIES: "Thiếu năng lực thiết bị bắt buộc của Drone",
        FLEET_INELIGIBLE_STATUS: "Trạng thái Drone hiện là {status}",
        FLEET_INELIGIBLE_NO_HUB: "Drone hiện không đỗ tại Hub nào",
        FLEET_INELIGIBLE_PAYLOAD:
            "Tải trọng tối đa không đủ ({maxPayloadKg}kg < {requiredPayloadKg}kg)",
        FLEET_INELIGIBLE_RANGE: "Tầm bay tối đa không đủ ({maxRangeM}m < {requiredRangeM}m)",
        FLEET_ASSIGN_DEP_HUB_NOT_FOUND: "Không tìm thấy Hub khởi hành",
        FLEET_ASSIGN_NO_UNASSIGNED_DRONES:
            "Không có Drone chưa phân công nào sẵn sàng trong đội bay",
        FLEET_ASSIGN_NO_ELIGIBLE_DRONES: "Không tìm thấy Drone đủ điều kiện.",
        FLEET_ASSIGN_NO_ELIGIBLE_DRONES_DETAIL: "Không tìm thấy Drone đủ điều kiện. {detail}",
        FLEET_ASSIGN_OVERRIDE_INELIGIBLE: "Drone do điều phái viên chọn không đủ điều kiện",
        FLEET_REBALANCE_LOW_DRONES:
            "Hub {hubName} hiện có {availableDrones} Drone sẵn sàng (tối thiểu: {minDrones})",
        MISSION_WARN_CUMULATIVE_ENERGY:
            "Các chặng liên tiếp không sạc {startLeg}-{endLeg} cần tích lũy {cumulativeWh} Wh (> {usableWh} Wh khả dụng mặc định); hãy thêm điểm dừng Hub RECHARGE/BATTERY_SWAP hoặc gọi /waypoints/auto-plan-hubs",
        MISSION_WARN_LEG_AIRSPACE: "Chặng {leg} vi phạm vùng không phận hạn chế",
        MISSION_WARN_LEG_RANGE:
            "Chặng {leg} vượt quá tầm bay một lần sạc; hãy gọi POST /waypoints/auto-plan-hubs hoặc bật autoSplitByRange",
        MISSION_INELIGIBLE_PAYLOAD:
            "Không đủ tải trọng ({maxPayloadKg} kg < yêu cầu {requiredPayloadKg} kg)",
        MISSION_INELIGIBLE_CAPABILITIES: "Thiếu tính năng bắt buộc: {capabilities}",
        MISSION_INELIGIBLE_BATTERY:
            "Không đủ dung lượng pin ở phân đoạn pin {segment} (chặng {startLeg}-{endLeg}: tích lũy {cumulativeWh} Wh > khả dụng {usableWh} Wh sau dự phòng 20%)",
        CONFLICT_OPT_AIRSPACE_BYPASS:
            "Dịch chuyển vuông góc {offsetM}m sang {direction} theo hướng bay ({headingDeg}°) để thoát vùng không phận hạn chế.",
        CONFLICT_OPT_AIRSPACE_HOLD:
            "Giữ bay lơ lửng tại chỗ {durationSec}s trong khi kiểm soát viên cấp tuyến tránh mới.",
        CONFLICT_OPT_AIRSPACE_RTL:
            "Hủy chặng hiện tại và kích hoạt quay về trạm xuất phát (RTL) an toàn.",
        CONFLICT_OPT_ALTITUDE_CHANGE:
            "Chuyển mực bay từ {currentAltM}m sang {targetAltM}m để tách phân cách đứng {deltaM}m (>30m an toàn) mà không trễ hành trình.",
        CONFLICT_OPT_TRAFFIC_HOLD:
            "Bay chờ tại chỗ {durationSec}s để tàu còn lại vượt qua điểm cắt an toàn (tách ~{gainM}m).",
        CONFLICT_OPT_TRAFFIC_BYPASS:
            "Bay vòng lệch {offsetM}m sang {direction} hướng {headingDeg}° để mở rộng giãn cách ngang đạt ~{gainM}m.",
        CONFLICT_OPT_TRAFFIC_BYPASS_CAUTION:
            "Bay vòng lệch {offsetM}m sang {direction} hướng {headingDeg}° để mở rộng giãn cách ngang đạt ~{gainM}m (lưu ý ranh giới vùng cấm).",
        CONFLICT_GEOMETRY_SUMMARY:
            "Giãn cách {sepM}m ở cao độ {currentAltM}m · Hướng {headingDeg}° · Vận tốc {speedMps}m/s · CPA ~{tcpaSec}s.",
        BRIEFING_BLOCK_WEATHER: "Kết luận thời tiết tại trạm {icao} là NO_GO (gió {windMs} m/s).",
        BRIEFING_COND_WEATHER:
            "Theo dõi chặt chẽ tốc độ gió bề mặt và cập nhật tầm nhìn dọc hành lang khởi hành.",
        BRIEFING_BLOCK_AIRSPACE:
            "Lộ trình bay cắt qua {count} vùng không phận cấm/hạn chế bay nghiêm trọng.",
        BRIEFING_COND_AIRSPACE:
            "Phối hợp huấn lệnh ATC khi bay qua {count} vùng không phận hạn chế/khuyến cáo.",
        BRIEFING_BLOCK_TRAFFIC:
            "Có {count} tàu bay có người lái tầm thấp trong phạm vi 1.5 NM quanh lộ trình dự kiến.",
        BRIEFING_COND_TRAFFIC:
            "Có {count} tàu bay có người lái trong phạm vi 3.0 NM; duy trì giám sát ADS-B liên tục.",
        BRIEFING_SUMMARY_BLOCKED:
            "Chốt chặn an toàn trước chuyến bay từ chối cấp phép cho {flightNumber}: {details}",
        BRIEFING_SUMMARY_CONDITIONS:
            "Chuyến bay {flightNumber} có thể thực hiện kèm biện pháp giảm thiểu rủi ro vận hành: {details}",
        BRIEFING_SUMMARY_CLEAR:
            "Tất cả kiểm tra thời tiết, hàng rào địa lý không phận, lưu lượng ADS-B và NOTAM đều an toàn cho chuyến bay {flightNumber}.",
        BRIEFING_NOTAM_NONE: "Không có NOTAM hiệu lực ảnh hưởng đến lộ trình này",
        BRIEFING_NOTAM_ACTIVE: "Có {count} NOTAM hiệu lực trên lộ trình",
        BRIEFING_NOTAM_ACTIVE_CRITICAL:
            "Có {count} NOTAM hiệu lực trên lộ trình, {criticalCount} khu vực cấm/nguy hiểm",
        FORESIGHT_NO_CONFLICT_SUMMARY: "Không có dữ liệu xung đột dự báo hợp lệ.",
        FORESIGHT_NO_CONFLICT_CAUSE: "Yêu cầu không bao gồm thông tin xung đột cần đánh giá.",
        FORESIGHT_ADVICE_SUMMARY:
            "Mất phân cách dự báo ({minSepM}m) sau {tcpaSec}s tại cao độ {altM}m.",
        FORESIGHT_ADVICE_SUMMARY_WIND:
            "Mất phân cách dự báo ({minSepM}m) sau {tcpaSec}s tại cao độ {altM}m (ống bất định gió {windMs}m/s: ngưỡng {thresholdM}m).",
        FORESIGHT_CAUSE_HEAD_ON: "Đối đầu trực diện đồng cao độ trên hành lang.",
        FORESIGHT_CAUSE_INTERSECTION: "Giao cắt quỹ đạo đồng cao độ tại điểm hội tụ hành lang.",
        FORESIGHT_OPT_HOLD_LABEL: "Giữ chờ tại chỗ {delaySec}s",
        FORESIGHT_OPT_HOLD_RATIONALE:
            "Kiểm chứng 4D: dừng chờ {delaySec}s giúp giãn cách ngang tại điểm cắt đạt ~{sepM}m (ngưỡng {thresholdM}m).",
        FORESIGHT_OPT_HOLD_RATIONALE_DOMINO:
            "Kiểm chứng 4D: dừng chờ {delaySec}s giúp giãn cách ngang tại điểm cắt đạt ~{sepM}m (ngưỡng {thresholdM}m). Cảnh báo: phát sinh {dominoCount} xung đột domino.",
        FORESIGHT_OPT_HOLD_SIDE_EFFECTS:
            "Trễ +{delaySec}s · ΔE +{deltaWh}Wh · J={cost} ({profile})",
        FORESIGHT_OPT_HOLD_SIDE_EFFECTS_DOMINO:
            "Trễ +{delaySec}s · ΔE +{deltaWh}Wh · J={cost} ({profile}) · +{dominoCount} Domino",
        FORESIGHT_OPT_CLIMB_LABEL: "Tăng độ cao lên {targetAltM}m (+{absDeltaM}m)",
        FORESIGHT_OPT_DESCEND_LABEL: "Hạ độ cao xuống {targetAltM}m (-{absDeltaM}m)",
        FORESIGHT_OPT_ALT_RATIONALE:
            "Kiểm chứng 4D: tách phân cách đứng {absDeltaM}m (>{thresholdM}m ngưỡng) trong ~{transitionSec}s chuyển tầng, không làm trễ giờ.",
        FORESIGHT_OPT_ALT_RATIONALE_DOMINO:
            "Kiểm chứng 4D: tách phân cách đứng {absDeltaM}m (>{thresholdM}m ngưỡng) trong ~{transitionSec}s chuyển tầng, không làm trễ giờ. Cảnh báo: phát sinh {dominoCount} xung đột domino.",
        FORESIGHT_OPT_ALT_SIDE_EFFECTS:
            "Không trễ giờ · ~{transitionSec}s · ΔE +{deltaWh}Wh · J={cost} ({profile})",
        FORESIGHT_OPT_ALT_SIDE_EFFECTS_DOMINO:
            "Không trễ giờ · ~{transitionSec}s · ΔE +{deltaWh}Wh · J={cost} ({profile}) · +{dominoCount} Domino",
        FORESIGHT_OPT_LATERAL_ASTAR_LABEL: "Dịch ngang A* tránh NFZ ({offsetM}m)",
        FORESIGHT_OPT_LATERAL_LABEL: "Dịch ngang lộ trình {offsetM}m",
        FORESIGHT_OPT_LATERAL_RATIONALE:
            "Kiểm chứng 4D: bay vòng điểm tránh {offsetM}m, giãn cách ngang đạt ~{sepM}m (ngưỡng {thresholdM}m).",
        FORESIGHT_OPT_LATERAL_RATIONALE_ASTAR:
            "Kiểm chứng 4D: bay vòng điểm tránh {offsetM}m (tối ưu A* né vùng cấm bay), giãn cách ngang đạt ~{sepM}m (ngưỡng {thresholdM}m).",
        FORESIGHT_OPT_LATERAL_RATIONALE_CAUTION:
            "Kiểm chứng 4D: bay vòng điểm tránh {offsetM}m, giãn cách ngang đạt ~{sepM}m (ngưỡng {thresholdM}m) (lưu ý vùng không phận).",
        FORESIGHT_OPT_LATERAL_RATIONALE_DOMINO:
            "Kiểm chứng 4D: bay vòng điểm tránh {offsetM}m, giãn cách ngang đạt ~{sepM}m (ngưỡng {thresholdM}m). Cảnh báo: phát sinh {dominoCount} xung đột domino.",
        FORESIGHT_OPT_LATERAL_SIDE_EFFECTS:
            "Quãng đường +{pathKm} km · Trễ +{delaySec}s · ΔE +{deltaWh}Wh · J={cost} ({profile})",
        FORESIGHT_OPT_LATERAL_SIDE_EFFECTS_ASTAR:
            "Quãng đường +{pathKm} km · Trễ +{delaySec}s · ΔE +{deltaWh}Wh · J={cost} ({profile}) · A* né NFZ",
        FORESIGHT_OPT_LATERAL_SIDE_EFFECTS_DOMINO:
            "Quãng đường +{pathKm} km · Trễ +{delaySec}s · ΔE +{deltaWh}Wh · J={cost} ({profile}) · +{dominoCount} Domino",
        FORESIGHT_OPT_SPEED_LABEL: "Giảm tốc độ còn {speedMps} m/s (-{deltaMps} m/s)",
        FORESIGHT_OPT_SPEED_TOO_CLOSE_RATIONALE:
            "Còn {tcpaSec}s tới CPA: không đủ hành trình giảm tốc an toàn, ưu tiên tách tầng độ cao.",
        FORESIGHT_OPT_SPEED_RATIONALE:
            "Kiểm chứng 4D: giảm tốc xuống {speedMps} m/s giữ nguyên độ cao & hành lang, giãn cách đạt ~{sepM}m (>{thresholdM}m).",
        FORESIGHT_OPT_SPEED_RATIONALE_DOMINO:
            "Kiểm chứng 4D: giảm tốc xuống {speedMps} m/s giữ nguyên độ cao & hành lang, giãn cách đạt ~{sepM}m (>{thresholdM}m). Cảnh báo: phát sinh {dominoCount} xung đột domino.",
        FORESIGHT_OPT_SPEED_SIDE_EFFECTS:
            "Trễ +{delaySec}s · Giữ nguyên độ cao · ΔE +{deltaWh}Wh · J={cost} ({profile})",
        FORESIGHT_OPT_SPEED_SIDE_EFFECTS_DOMINO:
            "Trễ +{delaySec}s · Giữ nguyên độ cao · ΔE +{deltaWh}Wh · J={cost} ({profile}) · +{dominoCount} Domino",
        CONTINGENCY_RTH_BACKTRACK:
            "Đã kích hoạt về trạm {hub} dọc hành lang kế hoạch đã duyệt (dự phòng pin {margin}%)",
        CONTINGENCY_RTH_BACKTRACK_DECONFLICTED:
            "Đã kích hoạt về trạm {hub} dọc hành lang kế hoạch kèm tách độ cao {offset}m tránh đối đầu 4D (dự phòng pin {margin}%)",
        CONTINGENCY_RTH_DIRECT_AIRSPACE_REROUTE:
            "Đoạn quay về trên tuyến gốc gặp vùng cấm động; chuyển sang hành lang RTH trực tiếp 2 pha về {hub} (dự phòng pin {margin}%)",
        CONTINGENCY_RTH_DIRECT:
            "Đang thực hiện hành lang về trạm 2 pha tới {hub} (dự phòng pin {margin}%)",
        CONTINGENCY_RTH_FALLBACK_DIVERT_AIRSPACE:
            "Đường về trạm gốc bị vùng cấm động ({zones}); tự động chuyển hướng sang trạm dự phòng {hub} (dự phòng pin {margin}%)",
        CONTINGENCY_RTH_FALLBACK_DIVERT_BATTERY:
            "Pin không đủ để quay về trạm xuất phát; tự động chuyển hướng sang trạm dự phòng gần hơn {hub} (dự phòng pin {margin}%)",
        CONTINGENCY_RTH_FALLBACK_LAND:
            "Không có trạm gốc hoặc trạm dự phòng khả dụng ({reason}); thực thi hạ cánh có kiểm soát ngay tại chỗ",
        CONTINGENCY_DIVERT_EXECUTED:
            "Hành lang chuyển hướng sang trạm {hub} đã kiểm tra an toàn (dự phòng pin {margin}%)",
        CONTINGENCY_DIVERT_DECONFLICTED:
            "Đang chuyển hướng sang trạm {hub} kèm tách độ cao {offset}m tránh xung đột 4D (dự phòng pin {margin}%)",
    },
};
