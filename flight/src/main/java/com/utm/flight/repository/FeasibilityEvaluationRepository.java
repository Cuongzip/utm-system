package com.utm.flight.repository;

import com.utm.flight.model.FeasibilityEvaluation;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.stereotype.Repository;

@Repository
public interface FeasibilityEvaluationRepository extends JpaRepository<FeasibilityEvaluation, String>, JpaSpecificationExecutor<FeasibilityEvaluation> {
}
