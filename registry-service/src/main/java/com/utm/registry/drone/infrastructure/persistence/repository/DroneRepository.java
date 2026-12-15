package com.utm.registry.drone.infrastructure.persistence.repository;

import com.utm.registry.drone.domain.model.DroneStatus;
import com.utm.registry.drone.infrastructure.persistence.entity.Drone;
import jakarta.persistence.criteria.Predicate;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

@Repository
public interface DroneRepository extends JpaRepository<Drone, String>, JpaSpecificationExecutor<Drone> {

    static Specification<Drone> filterBy(DroneStatus status, String homeHubId, String currentHubId,
            String ownerId, String search) {
        return (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            if (status != null) {
                predicates.add(cb.equal(root.get("status"), status));
            }
            if (homeHubId != null && !homeHubId.trim().isBlank()) {
                predicates.add(cb.equal(root.get("homeHubId"), homeHubId.trim()));
            }
            if (currentHubId != null && !currentHubId.trim().isBlank()) {
                String hubId = currentHubId.trim();
                predicates.add(cb.or(
                        cb.equal(root.get("currentHubId"), hubId),
                        cb.and(cb.isNull(root.get("currentHubId")), cb.equal(root.get("homeHubId"), hubId))));
            }
            if (ownerId != null && !ownerId.trim().isBlank()) {
                predicates.add(cb.equal(root.get("ownerId"), ownerId.trim()));
            }
            if (search != null && !search.trim().isBlank()) {
                String searchPattern = "%" + search.trim().toLowerCase(Locale.ROOT) + "%";
                predicates.add(cb.or(
                        cb.like(cb.lower(root.get("registrationNumber")), searchPattern),
                        cb.like(cb.lower(root.get("model")), searchPattern),
                        cb.like(cb.lower(root.get("manufacturer")), searchPattern)));
            }
            return cb.and(predicates.toArray(new Predicate[0]));
        };
    }

    boolean existsByRegistrationNumber(String registrationNumber);

    List<Drone> findAllByStatus(DroneStatus status);

    boolean existsByOwnerIdAndStatus(String ownerId, DroneStatus status);

    @Query("""
            SELECT COUNT(d) FROM Drone d
            WHERE d.currentHubId = :hubId
               OR (d.currentHubId IS NULL AND d.homeHubId = :hubId)
            """)
    long countStationedAtHub(@Param("hubId") String hubId);

    @Query("""
            SELECT COUNT(d) > 0 FROM Drone d
            WHERE d.status = :status
              AND (d.currentHubId = :hubId OR d.homeHubId = :hubId)
            """)
    boolean existsByHubIdAndStatus(@Param("hubId") String hubId, @Param("status") DroneStatus status);
}
