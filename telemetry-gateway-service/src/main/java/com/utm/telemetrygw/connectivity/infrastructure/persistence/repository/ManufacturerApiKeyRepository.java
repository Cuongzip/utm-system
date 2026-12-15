package com.utm.telemetrygw.connectivity.infrastructure.persistence.repository;

import com.utm.telemetrygw.connectivity.infrastructure.persistence.entity.ManufacturerApiKey;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.time.ZonedDateTime;
import java.util.List;
import java.util.Optional;

@Repository
public interface ManufacturerApiKeyRepository extends JpaRepository<ManufacturerApiKey, String> {

    Optional<ManufacturerApiKey> findByKeyHash(String keyHash);

    List<ManufacturerApiKey> findAllByOrderByCreatedOnDesc();

    @Transactional
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE ManufacturerApiKey k SET k.lastUsedAt = :lastUsedAt WHERE k.id = :id")
    int touchLastUsedAt(@Param("id") String id, @Param("lastUsedAt") ZonedDateTime lastUsedAt);
}
