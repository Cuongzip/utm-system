package com.utm.intelligence.foresight.domain.model;

public final class ForesightConstants {

    private ForesightConstants() {
    }

    public static final double EARTH_RADIUS_M = 6371000.0;
    public static final double METERS_PER_DEG_LAT = EARTH_RADIUS_M * Math.PI / 180.0;
    public static final double KNOTS_TO_MPS = 0.514444;
    public static final double FTMIN_TO_MPS = 0.00508;
    public static final double FT_TO_M = 0.3048;

    public static final int MAX_HORIZON_SEC = 1800;
    public static final int MIN_STEP_SEC = 1;
    public static final int MAX_STEP_SEC = 60;
    public static final int MAX_MANEUVERS = 16;

    public static final double DEMO_CRUISE_ALT_M = 100.0;
    public static final double DEMO_CRUISE_SPEED_MPS = 16.0;

    public static final int AUTO_ACTIVATION_TCPA_SEC = 120;
    public static final int AUTO_HARD_TCPA_FLOOR_SEC = 50;
    public static final int AUTO_MONITOR_HORIZON_SEC = 600;
    public static final long AUTO_RESOLVE_COOLDOWN_MS = 20_000L;
    public static final long LAST_AUTO_RESOLUTION_TTL_SEC = 120L;
    public static final long AI_INTENT_CACHE_TTL_MS = 300_000L;

    public static final long ALTITUDE_RESUME_MIN_HOLD_SEC = 18L;
    public static final long ALTITUDE_RESUME_POLL_SEC = 5L;
    public static final long ALTITUDE_RESUME_MAX_WAIT_SEC = 240L;
    public static final double ALTITUDE_RESUME_HORIZ_BUFFER_M = 250.0;
    public static final double ALTITUDE_RESUME_CONVERGENCE_WINDOW_SEC = 90.0;
    public static final int ALTITUDE_RESUME_PREDICT_HORIZON_SEC = 240;
    public static final int ALTITUDE_RESUME_PREDICT_STEP_SEC = 2;

    public static final double ALTITUDE_TACTICAL_CLIMB_RATE_MPS = 4.0;
    public static final double ALTITUDE_TACTICAL_DESCENT_RATE_MPS = 3.5;
    public static final int ALTITUDE_TACTICAL_WELL_CLEAR_ENTRY_SEC = 14;
    public static final int ALTITUDE_TACTICAL_STABILIZE_MARGIN_SEC = 10;
    public static final int ALTITUDE_TACTICAL_MIN_LEAD_SEC = 35;
    public static final int ALTITUDE_TACTICAL_MAX_LEAD_SEC = 50;
    public static final long ALTITUDE_ARMED_POLL_SEC = 2L;
    public static final double ALTITUDE_ARMED_HORIZ_TRIGGER_M = 900.0;
    public static final int ALTITUDE_ARMED_CANCEL_CONSECUTIVE_CLEAR = 2;

    public static final long SPEED_RESTORE_MIN_HOLD_SEC = 18L;
    public static final long SPEED_RESTORE_POLL_SEC = 5L;
    public static final long SPEED_RESTORE_MAX_WAIT_SEC = 240L;
}
