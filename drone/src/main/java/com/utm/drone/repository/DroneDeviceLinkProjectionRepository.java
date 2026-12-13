package com.utm.drone.repository;

import com.utm.drone.model.DroneDeviceLinkProjection;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface DroneDeviceLinkProjectionRepository extends JpaRepository<DroneDeviceLinkProjection, String> {

    Optional<DroneDeviceLinkProjection> findByDeviceId(String deviceId);
}
