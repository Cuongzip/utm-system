package com.utm.registry.airspace.infrastructure.persistence.repository;

import com.utm.registry.airspace.infrastructure.persistence.entity.AirspaceZone;
import com.utm.registry.airspace.domain.model.AirspaceReason;
import com.utm.registry.airspace.domain.model.AirspaceRestriction;
import com.utm.registry.airspace.domain.model.AirspaceZoneStatus;
import com.utm.registry.airspace.domain.model.AirspaceZoneType;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface AirspaceZoneRepository extends JpaRepository<AirspaceZone, String>, JpaSpecificationExecutor<AirspaceZone> {

    boolean existsByName(String name);

    boolean existsByNameAndIdNot(String name, String id);

    boolean existsByCode(String code);

    Optional<AirspaceZone> findByCode(String code);

    List<AirspaceZone> findByStatus(AirspaceZoneStatus status);

    static Specification<AirspaceZone> filterBy(String hubId, String zoneTypeStr, String statusStr) {
        return filterBy(hubId, zoneTypeStr, statusStr, null, null);
    }

    static Specification<AirspaceZone> filterBy(
            String hubId,
            String zoneTypeStr,
            String statusStr,
            String restrictionStr,
            String reasonStr
    ) {
        return (root, query, cb) -> {
            var predicates = cb.conjunction();
            if (hubId != null && !hubId.isBlank()) {
                predicates = cb.and(predicates, cb.equal(root.get("hubId"), hubId));
            }
            if (zoneTypeStr != null && !zoneTypeStr.isBlank()) {
                try {
                    AirspaceZoneType zoneType = AirspaceZoneType.fromValue(zoneTypeStr);
                    predicates = cb.and(predicates, cb.equal(root.get("zoneType"), zoneType));
                } catch (IllegalArgumentException ignored) {
                    predicates = cb.and(predicates, cb.disjunction());
                }
            }
            if (statusStr != null && !statusStr.isBlank()) {
                try {
                    AirspaceZoneStatus status = AirspaceZoneStatus.fromValue(statusStr);
                    predicates = cb.and(predicates, cb.equal(root.get("status"), status));
                } catch (IllegalArgumentException ignored) {
                    predicates = cb.and(predicates, cb.disjunction());
                }
            }
            if (restrictionStr != null && !restrictionStr.isBlank()) {
                try {
                    AirspaceRestriction restriction = AirspaceRestriction.fromValue(restrictionStr);
                    predicates = cb.and(predicates, cb.equal(root.get("restriction"), restriction));
                } catch (IllegalArgumentException ignored) {
                    predicates = cb.and(predicates, cb.disjunction());
                }
            }
            if (reasonStr != null && !reasonStr.isBlank()) {
                try {
                    AirspaceReason reason = AirspaceReason.fromValue(reasonStr);
                    predicates = cb.and(predicates, cb.equal(root.get("reason"), reason));
                } catch (IllegalArgumentException ignored) {
                    predicates = cb.and(predicates, cb.disjunction());
                }
            }
            return predicates;
        };
    }
}
