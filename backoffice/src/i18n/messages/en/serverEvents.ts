export const enServerEvents = {
    serverEvents: {
        CONFLICT_PREDICTED_CONVERGENCE:
            "Predicted 4D convergence between flight {primaryFlight} and {secondaryFlight} (horiz: {horizM}m, TCPA: {tcpaSec}s)",
        CONFLICT_LOSS_OF_SEPARATION:
            "Loss of separation between flight {primaryFlight} and {secondaryFlight} (horiz: {horizM}m, vert: {vertM}m)",
        CONFLICT_AIRSPACE_BREACH:
            "Airspace breach detected for flight {flight} into restricted zone",
        CONFLICT_AIRSPACE_BREACH_REASON: "Flight {flight}: {reason}",
        ALERT_LOSS_OF_SEPARATION: "Loss of separation with flight {flight} ({horizM}m)",
        ALERT_PREDICTED_SEPARATION_LOSS:
            "Predicted separation loss: {horizM}m horizontal (min {minHorizM}m), {vertM}m vertical",
        ALERT_AIRSPACE_BREACH_CRITICAL: "Flight breached restricted airspace zone",
        ALERT_AIRSPACE_VIOLATION_DEFAULT: "Flight violated airspace altitude or boundary rule",
        ALERT_AUTO_FAILSAFE: "Auto failsafe ({action}) · {incidentText}",
        ALERT_CONFIRMATION_REQUIRED:
            "CRITICAL EMERGENCY: Action {action} awaits confirmation. Timeout in {timeoutSec}s",
        EMERGENCY_NMAC_SEPARATION_LOSS:
            "CRITICAL mid-air separation loss with flight {otherFlight} (horiz={horizM}m, vert={vertM}m)",
        EMERGENCY_BATTERY_RAPID_DISCHARGE:
            "Rapid battery discharge detected: {rate}%/min (dropped {drop}% in {sec}s, current {current}%)",
        EMERGENCY_BATTERY_ELEVATED_DISCHARGE:
            "Elevated battery discharge detected: {rate}%/min (dropped {drop}% in {sec}s, current {current}%)",
        EMERGENCY_BATTERY_EXHAUSTION: "Emergency battery exhaustion imminent: {pct}% remaining",
        EMERGENCY_BATTERY_CRITICAL: "Critical low battery threshold breached: {pct}% remaining",
        EMERGENCY_BATTERY_LOW: "Low battery warning: {pct}% remaining",
        EMERGENCY_SIGNAL_LOST: "C2 link critically degraded / lost: signal {signal}%",
        EMERGENCY_SIGNAL_WEAK: "Weak C2 signal quality detected: {signal}%",
        EMERGENCY_GPS_LOST: "GPS fix lost (HDOP={hdop}, satellites={satellites})",
        EMERGENCY_GPS_DEGRADED: "GPS precision degraded (HDOP={hdop}, satellites={satellites})",
        EMERGENCY_MOTOR_FAILURE_DESCENT:
            "Rapid uncontrolled descent detected ({vertSpeed} m/s): suspected motor failure",
        EMERGENCY_AIRCRAFT_PROXIMITY_CRITICAL:
            "AIRCRAFT PROXIMITY ALERT: {callsign} at {distanceM}m",
        EMERGENCY_AIRCRAFT_PROXIMITY_WARNING:
            "Manned aircraft {callsign} detected within {distanceM}m",
        SEED_CONFLICT_PREDEPARTURE_GEOFENCE:
            "Pre-departure trajectory review: wind-drift buffer for {flight} approaches {zoneName} ({zoneCode}) perimeter by {distanceM}m.",
        SEED_CONFLICT_TACTICAL_SEPARATION:
            "Tactical separation conflict between {primaryFlight} and {secondaryFlight} over {area}; resolved by climbing {targetFlight} to {targetAltM}m.",
        SEED_CONFLICT_CORRIDOR_PROXIMITY:
            "Proximity notice: {flight} deviated {distanceM}m from corridor under crosswind gust; corrective GOTO issued.",
        SEED_CONFLICT_BATTERY_CRITICAL:
            "Conformance watchdog flagged critical battery depletion ({pct}%) on {flight}; resolved after safe emergency landing.",
        SEED_CONFLICT_WEATHER_GUST:
            "Transient convective gust advisory from {station} METAR dissipated during {flight} survey window.",
        SEED_ALERT_GEOFENCE_BUFFER:
            "Pre-flight geofence buffer advisory: {flight} wind-drift envelope sits {distanceM}m from {zoneName} hazard zone {zoneCode}.",
        SEED_ALERT_INCIDENT_CONFIRM:
            "Incident {incidentNumber} awaiting operator confirmation: {action} advised near {zoneName} approach buffer ({zoneCode}).",
        SEED_ALERT_BATTERY_CRITICAL:
            "Critical battery depletion ({pct}%) detected on {flight}; autonomous emergency landing completed.",
        SEED_ALERT_SEPARATION_CPA:
            "Projected loss of separation between {primaryFlight} and {secondaryFlight} (CPA: {cpaM}m in {tcpaSec}s).",
        SEED_ALERT_CORRIDOR_EXCEEDED:
            "Flight {flight} exceeded lateral containment corridor by {distanceM}m (limit: {limitM}m).",
        SEED_ALERT_DRONE_MAINTENANCE:
            "Drone {drone} placed in MAINTENANCE status after passing {days}-day rotor inspection interval.",
        SEED_ALERT_WIND_GUST: "Transient wind gust {gustMs} m/s reported at {stationName}.",
        SEED_EMERGENCY_BATTERY_CRITICAL:
            "Critical battery depletion reached {pct}% remaining during rapid discharge event. Autonomous {action} executed safely.",
        SEED_EMERGENCY_GEOFENCE_PROXIMITY:
            "Geofence boundary proximity warning: repositioning plan {flight} passes within {distanceM}m of {zoneName} approach zone ({zoneCode}).",
        SEED_EMERGENCY_MOTOR_VIBRATION:
            "Motor #{motorIndex} transient vibration spike ({vibration}) observed during mid-river loiter; hover stabilization restored nominal RPM.",
        SEED_EMERGENCY_GNSS_DEGRADED:
            "Transient GNSS HDOP rose to {hdop} (satellites={satellites}) near riverfront high-rises; optical-flow lock held until RTK re-acquired.",
        SEED_EMERGENCY_WIND_SPIKE:
            "Automated anemometer spike ({gust}) flagged on {location}; confirmed sensor calibration test.",
        ENERGY_SOLUTION_REDUCE_PAYLOAD_LABEL: "Reduce Payload",
        ENERGY_SOLUTION_REDUCE_PAYLOAD_DETAIL:
            "Reduce payload from {currentKg} kg to below {targetKg} kg to meet energy margin threshold",
        ENERGY_SOLUTION_CHARGING_STOP_LABEL: "Plan Intermediate Charging Stop",
        ENERGY_SOLUTION_CHARGING_STOP_DETAIL:
            "Insert an intermediate vertiport waypoint for mid-mission battery recharging",
        ENERGY_SOLUTION_OTHER_DRONE_LABEL: "Assign Higher-Capacity Drone",
        ENERGY_SOLUTION_OTHER_DRONE_DETAIL:
            "Switch to an airframe model with larger battery capacity or greater wind tolerance",
        ENERGY_SOLUTION_AWAIT_WIND_LABEL: "Await Favorable Wind Conditions",
        ENERGY_SOLUTION_AWAIT_WIND_DETAIL:
            "Postpone mission until sustained wind drops below {targetMs} m/s (currently {currentMs} m/s)",
        ENERGY_EXPLANATION_SUMMARY:
            "Usable battery: {usableWh} Wh (reserve 20%), Required: {requiredWh} Wh (cruise: {cruiseWh} Wh, hover: {hoverWh} Wh, climb: {climbWh} Wh). Net margin: {marginPct}%. Verdict: {verdict}.",
        ENERGY_EXPLANATION_WIND_EXCEEDED:
            "Sustained wind speed of {windMs} m/s exceeds airframe limit ({limitMs} m/s).",
        ENERGY_EXPLANATION_PAYLOAD_EXCEEDED:
            "Payload weight {payloadKg} kg exceeds max airframe payload ({maxPayloadKg} kg).",
        WEATHER_ALERT_WIND_CRITICAL_TITLE: "Excessive Wind Speed",
        WEATHER_ALERT_WIND_CRITICAL_MSG:
            "Sustained wind {windMs} m/s exceeds {limitMs} m/s drone limit",
        WEATHER_ALERT_WIND_WARNING_TITLE: "Elevated Wind Speed",
        WEATHER_ALERT_WIND_WARNING_MSG:
            "Sustained wind {windMs} m/s exceeds {limitMs} m/s caution threshold",
        WEATHER_ALERT_GUST_CRITICAL_TITLE: "Severe Wind Gusts",
        WEATHER_ALERT_GUST_CRITICAL_MSG:
            "Wind gusts {gustMs} m/s exceed {limitMs} m/s safety ceiling",
        WEATHER_ALERT_GUST_WARNING_TITLE: "Moderate Wind Gusts",
        WEATHER_ALERT_GUST_WARNING_MSG:
            "Wind gusts {gustMs} m/s exceed {limitMs} m/s caution threshold",
        WEATHER_ALERT_VISIBILITY_CRITICAL_TITLE: "Poor Visibility",
        WEATHER_ALERT_VISIBILITY_CRITICAL_MSG:
            "Visibility {visibilityM} m is below {limitM} m VLOS minimum",
        WEATHER_ALERT_VISIBILITY_WARNING_TITLE: "Reduced Visibility",
        WEATHER_ALERT_VISIBILITY_WARNING_MSG:
            "Visibility {visibilityM} m is below {limitM} m VFR standard",
        WEATHER_ALERT_THUNDERSTORM_TITLE: "Thunderstorm Activity",
        WEATHER_ALERT_THUNDERSTORM_MSG: "Active thunderstorm reported at hub coordinates",
        WEATHER_ALERT_RAIN_TITLE: "Moderate to Heavy Rain",
        WEATHER_ALERT_RAIN_MSG:
            "Precipitation may degrade optical sensors and propulsion efficiency",
        WEATHER_NOGO_WIND: "Sustained wind {windMs} m/s exceeds {limitMs} m/s limit ({source})",
        WEATHER_CAUTION_WIND:
            "Sustained wind {windMs} m/s exceeds {limitMs} m/s caution threshold ({source})",
        WEATHER_NOGO_GUST: "Wind gusts {gustMs} m/s exceed {limitMs} m/s limit",
        WEATHER_CAUTION_GUST: "Wind gusts {gustMs} m/s exceed {limitMs} m/s caution threshold",
        WEATHER_NOGO_VISIBILITY: "Visibility {visibilityM} m is below {limitM} m minimum",
        WEATHER_CAUTION_VISIBILITY: "Visibility {visibilityM} m is below {limitM} m VFR standard",
        WEATHER_NOGO_FLIGHT_CATEGORY: "Aerodrome flight category is {category}",
        WEATHER_CAUTION_MVFR: "Aerodrome flight category is MVFR",
        WEATHER_NOGO_THUNDERSTORM: "Thunderstorm activity detected (WMO code {wmoCode})",
        WEATHER_CAUTION_PRECIPITATION: "Active precipitation at hub ({condition})",
        WEATHER_NOGO_SIGMET: "Active severe SIGMET in FIR {firId} ({hazard})",
        WEATHER_CAUTION_SIGMET: "Active SIGMET advisory in FIR {firId} ({hazard})",
        WEATHER_NOGO_CEILING:
            "Lowest cloud ceiling {ceilingFt} ft AGL is below {limitFt} ft LIFR minimum",
        WEATHER_CAUTION_CEILING:
            "Low broken/overcast cloud ceiling {ceilingFt} ft AGL (< {limitFt} ft VFR)",
        FLEET_INELIGIBLE_BATTERY: "Insufficient battery level for mission reserve",
        FLEET_INELIGIBLE_CAPABILITIES: "Missing required drone capabilities",
        FLEET_INELIGIBLE_STATUS: "Drone status is {status}",
        FLEET_INELIGIBLE_NO_HUB: "Drone is not stationed at a hub",
        FLEET_INELIGIBLE_PAYLOAD:
            "Insufficient payload capacity ({maxPayloadKg}kg < {requiredPayloadKg}kg)",
        FLEET_INELIGIBLE_RANGE: "Insufficient range ({maxRangeM}m < {requiredRangeM}m)",
        FLEET_ASSIGN_DEP_HUB_NOT_FOUND: "Departure hub not found",
        FLEET_ASSIGN_NO_UNASSIGNED_DRONES: "No unassigned drones available in fleet",
        FLEET_ASSIGN_NO_ELIGIBLE_DRONES: "No eligible drones found.",
        FLEET_ASSIGN_NO_ELIGIBLE_DRONES_DETAIL: "No eligible drones found. {detail}",
        FLEET_ASSIGN_OVERRIDE_INELIGIBLE: "Operator-selected drone is not eligible",
        FLEET_REBALANCE_LOW_DRONES:
            "Hub {hubName} has {availableDrones} available drones (minimum: {minDrones})",
        MISSION_WARN_CUMULATIVE_ENERGY:
            "Consecutive non-charging legs {startLeg}-{endLeg} require {cumulativeWh} Wh cumulative (> {usableWh} Wh default usable); add a RECHARGE/BATTERY_SWAP hub stopover or call /waypoints/auto-plan-hubs",
        MISSION_WARN_LEG_AIRSPACE: "Leg {leg} has restricted airspace violations",
        MISSION_WARN_LEG_RANGE:
            "Leg {leg} exceeds single-charge battery range; call POST /waypoints/auto-plan-hubs or enable autoSplitByRange",
        MISSION_INELIGIBLE_PAYLOAD:
            "Insufficient payload capacity ({maxPayloadKg} kg < {requiredPayloadKg} kg required)",
        MISSION_INELIGIBLE_CAPABILITIES: "Missing required capabilities: {capabilities}",
        MISSION_INELIGIBLE_BATTERY:
            "Insufficient battery range on battery segment {segment} (legs {startLeg}-{endLeg}: cumulative {cumulativeWh} Wh > usable {usableWh} Wh with 20% reserve)",
        CONFLICT_OPT_AIRSPACE_BYPASS:
            "Lateral bypass {offsetM}m {direction} perpendicular to track ({headingDeg}°) to clear restricted boundary.",
        CONFLICT_OPT_AIRSPACE_HOLD:
            "Hold position in hover for {durationSec}s while ATC issues updated corridor clearance.",
        CONFLICT_OPT_AIRSPACE_RTL:
            "Abort active segment and return directly to departure hub (RTL).",
        CONFLICT_OPT_ALTITUDE_CHANGE:
            "Adjust cruise altitude from {currentAltM}m to {targetAltM}m for {deltaM}m vertical separation (>30m buffer) with zero route detour.",
        CONFLICT_OPT_TRAFFIC_HOLD:
            "Hold primary flight in hover for {durationSec}s until conflicting traffic clears CPA (~{gainM}m separation).",
        CONFLICT_OPT_TRAFFIC_BYPASS:
            "Apply {offsetM}m {direction} perpendicular offset along track {headingDeg}° for ~{gainM}m horizontal clearance.",
        CONFLICT_OPT_TRAFFIC_BYPASS_CAUTION:
            "Apply {offsetM}m {direction} perpendicular offset along track {headingDeg}° for ~{gainM}m horizontal clearance (verify airspace zone).",
        CONFLICT_GEOMETRY_SUMMARY:
            "Separation {sepM}m at {currentAltM}m alt · Track {headingDeg}° · Speed {speedMps}m/s · CPA ~{tcpaSec}s.",
        BRIEFING_BLOCK_WEATHER: "Weather verdict at station {icao} is NO_GO (wind {windMs} m/s).",
        BRIEFING_COND_WEATHER:
            "Monitor local surface winds and visibility updates along departure corridor.",
        BRIEFING_BLOCK_AIRSPACE:
            "Flight path intersects {count} critical prohibited/no-fly airspace zone(s).",
        BRIEFING_COND_AIRSPACE:
            "Coordinate ATC clearance through {count} restricted/advisory zone(s).",
        BRIEFING_BLOCK_TRAFFIC:
            "{count} low-altitude manned aircraft within 1.5 NM of planned route.",
        BRIEFING_COND_TRAFFIC:
            "{count} manned aircraft within 3.0 NM; maintain active ADS-B monitoring.",
        BRIEFING_SUMMARY_BLOCKED:
            "Pre-flight safety gates blocked authorization for {flightNumber}: {details}",
        BRIEFING_SUMMARY_CONDITIONS:
            "Flight {flightNumber} may proceed with operational mitigations: {details}",
        BRIEFING_SUMMARY_CLEAR:
            "All weather, airspace geofence, ADS-B traffic, and NOTAM checks are clear for flight {flightNumber}.",
        BRIEFING_NOTAM_NONE: "No active NOTAMs affecting this route",
        BRIEFING_NOTAM_ACTIVE: "{count} active NOTAM(s) on route",
        BRIEFING_NOTAM_ACTIVE_CRITICAL:
            "{count} active NOTAM(s) on route, {criticalCount} restricted/danger area",
        FORESIGHT_NO_CONFLICT_SUMMARY: "No valid predicted conflict was provided.",
        FORESIGHT_NO_CONFLICT_CAUSE: "The request did not include a conflict to assess.",
        FORESIGHT_ADVICE_SUMMARY:
            "Predicted separation loss ({minSepM}m) in {tcpaSec}s at {altM}m altitude.",
        FORESIGHT_ADVICE_SUMMARY_WIND:
            "Predicted separation loss ({minSepM}m) in {tcpaSec}s at {altM}m altitude ({windMs}m/s wind uncertainty tube: {thresholdM}m).",
        FORESIGHT_CAUSE_HEAD_ON: "Co-altitude head-on corridor convergence.",
        FORESIGHT_CAUSE_INTERSECTION:
            "Co-altitude trajectory convergence at corridor intersection.",
        FORESIGHT_OPT_HOLD_LABEL: "Hold position for {delaySec}s",
        FORESIGHT_OPT_HOLD_RATIONALE:
            "4D-verified: {delaySec}s hold increases crossing clearance to ~{sepM}m (threshold {thresholdM}m).",
        FORESIGHT_OPT_HOLD_RATIONALE_DOMINO:
            "4D-verified: {delaySec}s hold increases crossing clearance to ~{sepM}m (threshold {thresholdM}m). Warning: triggers {dominoCount} domino conflict(s).",
        FORESIGHT_OPT_HOLD_SIDE_EFFECTS:
            "Delay +{delaySec}s · ΔE +{deltaWh}Wh · J={cost} ({profile})",
        FORESIGHT_OPT_HOLD_SIDE_EFFECTS_DOMINO:
            "Delay +{delaySec}s · ΔE +{deltaWh}Wh · J={cost} ({profile}) · +{dominoCount} Domino",
        FORESIGHT_OPT_CLIMB_LABEL: "Climb to {targetAltM}m (+{absDeltaM}m)",
        FORESIGHT_OPT_DESCEND_LABEL: "Descend to {targetAltM}m (-{absDeltaM}m)",
        FORESIGHT_OPT_ALT_RATIONALE:
            "4D-verified: establishes {absDeltaM}m vertical separation (>{thresholdM}m threshold) within ~{transitionSec}s level change, zero delay.",
        FORESIGHT_OPT_ALT_RATIONALE_DOMINO:
            "4D-verified: establishes {absDeltaM}m vertical separation (>{thresholdM}m threshold) within ~{transitionSec}s level change, zero delay. Warning: triggers {dominoCount} domino conflict(s).",
        FORESIGHT_OPT_ALT_SIDE_EFFECTS:
            "Zero delay · ~{transitionSec}s · ΔE +{deltaWh}Wh · J={cost} ({profile})",
        FORESIGHT_OPT_ALT_SIDE_EFFECTS_DOMINO:
            "Zero delay · ~{transitionSec}s · ΔE +{deltaWh}Wh · J={cost} ({profile}) · +{dominoCount} Domino",
        FORESIGHT_OPT_LATERAL_ASTAR_LABEL: "A* NFZ-safe lateral bypass ({offsetM}m)",
        FORESIGHT_OPT_LATERAL_LABEL: "Lateral path offset {offsetM}m",
        FORESIGHT_OPT_LATERAL_RATIONALE:
            "4D-verified: flies {offsetM}m bypass, opening horizontal clearance to ~{sepM}m (threshold {thresholdM}m).",
        FORESIGHT_OPT_LATERAL_RATIONALE_ASTAR:
            "4D-verified: flies {offsetM}m bypass (local A* NFZ avoidance), opening horizontal clearance to ~{sepM}m (threshold {thresholdM}m).",
        FORESIGHT_OPT_LATERAL_RATIONALE_CAUTION:
            "4D-verified: flies {offsetM}m bypass, opening horizontal clearance to ~{sepM}m (threshold {thresholdM}m) (check airspace boundary).",
        FORESIGHT_OPT_LATERAL_RATIONALE_DOMINO:
            "4D-verified: flies {offsetM}m bypass, opening horizontal clearance to ~{sepM}m (threshold {thresholdM}m). Warning: triggers {dominoCount} domino conflict(s).",
        FORESIGHT_OPT_LATERAL_SIDE_EFFECTS:
            "Path +{pathKm} km · Delay +{delaySec}s · ΔE +{deltaWh}Wh · J={cost} ({profile})",
        FORESIGHT_OPT_LATERAL_SIDE_EFFECTS_ASTAR:
            "Path +{pathKm} km · Delay +{delaySec}s · ΔE +{deltaWh}Wh · J={cost} ({profile}) · A* NFZ bypass",
        FORESIGHT_OPT_LATERAL_SIDE_EFFECTS_DOMINO:
            "Path +{pathKm} km · Delay +{delaySec}s · ΔE +{deltaWh}Wh · J={cost} ({profile}) · +{dominoCount} Domino",
        FORESIGHT_OPT_SPEED_LABEL: "Reduce speed to {speedMps} m/s (-{deltaMps} m/s)",
        FORESIGHT_OPT_SPEED_TOO_CLOSE_RATIONALE:
            "{tcpaSec}s to CPA is too close for speed-only spacing; prefer vertical/lateral separation.",
        FORESIGHT_OPT_SPEED_RATIONALE:
            "4D-verified: reducing speed to {speedMps} m/s keeps altitude and corridor unchanged with ~{sepM}m separation (>{thresholdM}m).",
        FORESIGHT_OPT_SPEED_RATIONALE_DOMINO:
            "4D-verified: reducing speed to {speedMps} m/s keeps altitude and corridor unchanged with ~{sepM}m separation (>{thresholdM}m). Warning: triggers {dominoCount} domino conflict(s).",
        FORESIGHT_OPT_SPEED_SIDE_EFFECTS:
            "Delay +{delaySec}s · Keeps altitude · ΔE +{deltaWh}Wh · J={cost} ({profile})",
        FORESIGHT_OPT_SPEED_SIDE_EFFECTS_DOMINO:
            "Delay +{delaySec}s · Keeps altitude · ΔE +{deltaWh}Wh · J={cost} ({profile}) · +{dominoCount} Domino",
        CONTINGENCY_RTH_BACKTRACK:
            "Return-to-Home active along approved planned corridor toward {hub} (battery margin {margin}%)",
        CONTINGENCY_RTH_BACKTRACK_DECONFLICTED:
            "Return-to-Home active along planned corridor toward {hub} with {offset}m vertical separation (battery margin {margin}%)",
        CONTINGENCY_RTH_DIRECT_AIRSPACE_REROUTE:
            "Planned return segment blocked by dynamic airspace; executing direct 2-phase RTH to {hub} (battery margin {margin}%)",
        CONTINGENCY_RTH_DIRECT:
            "Executing 2-phase Return-to-Home corridor toward {hub} (battery margin {margin}%)",
        CONTINGENCY_RTH_FALLBACK_DIVERT_AIRSPACE:
            "Return-to-Home blocked by dynamic airspace ({zones}); automatically diverted to alternate vertiport {hub} (battery margin {margin}%)",
        CONTINGENCY_RTH_FALLBACK_DIVERT_BATTERY:
            "Insufficient battery to reach departure hub; automatically diverted to nearer vertiport {hub} (battery margin {margin}%)",
        CONTINGENCY_RTH_FALLBACK_LAND:
            "No safe return or alternate vertiport reachable ({reason}); executing controlled immediate landing",
        CONTINGENCY_DIVERT_EXECUTED:
            "Diversion corridor verified clear and active toward vertiport {hub} (battery margin {margin}%)",
        CONTINGENCY_DIVERT_DECONFLICTED:
            "Diversion corridor active toward vertiport {hub} with {offset}m vertical separation (battery margin {margin}%)",
    },
};
