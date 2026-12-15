package com.utm.flightops.flight.infrastructure.persistence.repository;

import com.utm.flightops.flight.infrastructure.persistence.entity.FeasibilityEvaluation;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.stereotype.Repository;

@Repository
public interface FeasibilityEvaluationRepository extends JpaRepository<FeasibilityEvaluation, String>, JpaSpecificationExecutor<FeasibilityEvaluation> {
}
