package com.utm.registry.drone.application;

import com.utm.registry.drone.api.viewmodel.command.DroneCommandListVm;
import com.utm.registry.drone.api.viewmodel.command.DroneCommandPostVm;
import com.utm.registry.drone.api.viewmodel.command.DroneCommandVm;
import com.utm.registry.drone.domain.model.CommandStatus;
import com.utm.registry.drone.domain.model.CommandType;

import java.util.List;

public interface DroneCommandService {

    DroneCommandVm sendCommand(String droneId, DroneCommandPostVm postVm);

    DroneCommandListVm getCommands(String droneId, CommandStatus status, CommandType commandType, int limit, int offset);

    default DroneCommandListVm getCommands(String droneId, CommandStatus status, CommandType commandType,
            String flightId, int limit, int offset) {
        return getCommands(droneId, status, commandType, limit, offset);
    }

    List<DroneCommandVm> getCommandsByFlightId(String flightId);

    DroneCommandVm getCommandById(String droneId, String commandId);

    DroneCommandVm cancelCommand(String droneId, String commandId);

    List<DroneCommandVm> getActiveCommands(String droneId);
}
