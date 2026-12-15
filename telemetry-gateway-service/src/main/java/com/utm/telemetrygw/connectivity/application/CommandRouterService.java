package com.utm.telemetrygw.connectivity.application;

import com.utm.commonlibrary.kafka.event.DroneCommandEvent;
import com.utm.telemetrygw.connectivity.api.viewmodel.stats.CommandStatsVm;
import com.utm.telemetrygw.connectivity.api.viewmodel.stats.ConnectivityStatusVm;
import com.utm.telemetrygw.connectivity.api.viewmodel.stats.ProtocolStatsVm;
import com.utm.telemetrygw.connectivity.domain.model.NormalizedCommandAck;

public interface CommandRouterService {

    void routeCommand(DroneCommandEvent commandEvent);

    void handleAdapterAck(NormalizedCommandAck ack);

    CommandStatsVm getCommandStats();

    ProtocolStatsVm getProtocolStats();

    ConnectivityStatusVm getConnectivityStatus();
}
