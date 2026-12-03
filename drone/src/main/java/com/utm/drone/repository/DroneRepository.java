package com.utm.drone.repository;

import com.utm.drone.model.Drone;
import com.utm.drone.model.enumeration.DroneStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface DroneRepository extends JpaRepository<Drone, String>, JpaSpecificationExecutor<Drone> {

    boolean existsByRegistrationNumber(String registrationNumber);

    List<Drone> findAllByStatus(DroneStatus status);
}
