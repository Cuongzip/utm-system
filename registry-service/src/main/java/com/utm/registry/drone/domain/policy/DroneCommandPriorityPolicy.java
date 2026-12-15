package com.utm.registry.drone.domain.policy;

import com.utm.registry.drone.domain.model.CommandStatus;
import com.utm.registry.drone.domain.model.CommandType;

public final class DroneCommandPriorityPolicy {

    private DroneCommandPriorityPolicy() {
    }

    public static int defaultPriority(CommandType commandType) {
        if (commandType == null) {
            return 2;
        }
        return switch (commandType) {
            case EMERGENCY_STOP, LAND -> 0;
            case RTL, HOVER, PAUSE -> 1;
            case TAKEOFF, GOTO, SET_ALTITUDE, RESUME -> 2;
            case UPDATE_MISSION, SET_HOME, CONFIGURE -> 3;
        };
    }

    public static int defaultTimeoutMs(int priority) {
        return switch (priority) {
            case 0 -> 500;
            case 1 -> 1000;
            case 2 -> 2000;
            default -> 5000;
        };
    }

    public static int defaultMaxRetries(int priority) {
        return switch (priority) {
            case 0 -> 3;
            case 1, 2 -> 2;
            default -> 1;
        };
    }

    public static int statusRank(CommandStatus status) {
        if (status == null) {
            return -1;
        }
        return switch (status) {
            case PENDING -> 0;
            case SENT -> 1;
            case ACKNOWLEDGED -> 2;
            case EXECUTING -> 3;
            case COMPLETED, FAILED, CANCELLED -> 4;
        };
    }

    public static boolean isTerminal(CommandStatus status) {
        return status == CommandStatus.COMPLETED
                || status == CommandStatus.FAILED
                || status == CommandStatus.CANCELLED;
    }

    public static boolean isCancellable(CommandStatus status) {
        return status == CommandStatus.PENDING || status == CommandStatus.SENT;
    }

    public static boolean isConfigOnlyCommand(CommandType commandType) {
        return commandType == CommandType.UPDATE_MISSION;
    }
}
