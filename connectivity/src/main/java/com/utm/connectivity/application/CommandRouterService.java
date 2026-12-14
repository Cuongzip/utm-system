package com.utm.connectivity.application;

import com.utm.commonlibrary.kafka.event.DroneCommandEvent;
import com.utm.connectivity.api.viewmodel.stats.CommandStatsVm;
import com.utm.connectivity.api.viewmodel.stats.ConnectivityStatusVm;
import com.utm.connectivity.api.viewmodel.stats.ProtocolStatsVm;
import com.utm.connectivity.domain.model.NormalizedCommandAck;

public interface CommandRouterService {

    void routeCommand(DroneCommandEvent commandEvent);

    void handleAdapterAck(NormalizedCommandAck ack);

    CommandStatsVm getCommandStats();

    ProtocolStatsVm getProtocolStats();

    ConnectivityStatusVm getConnectivityStatus();
}
