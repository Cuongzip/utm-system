package com.utm.registry.drone.infrastructure.persistence.repository;

import com.utm.registry.drone.infrastructure.persistence.entity.DroneDeviceLinkProjection;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface DroneDeviceLinkProjectionRepository extends JpaRepository<DroneDeviceLinkProjection, String> {

    Optional<DroneDeviceLinkProjection> findByDeviceId(String deviceId);
}
