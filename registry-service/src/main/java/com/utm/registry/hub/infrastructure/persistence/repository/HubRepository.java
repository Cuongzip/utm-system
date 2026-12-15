package com.utm.registry.hub.infrastructure.persistence.repository;

import com.utm.registry.hub.infrastructure.persistence.entity.Hub;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.stereotype.Repository;

@Repository
public interface HubRepository extends JpaRepository<Hub, String>, JpaSpecificationExecutor<Hub> {

    boolean existsByCode(String code);
}
