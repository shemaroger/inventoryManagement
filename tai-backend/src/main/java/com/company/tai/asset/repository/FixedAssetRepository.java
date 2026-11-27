package com.company.tai.asset.repository;

import com.company.tai.asset.entity.AssetStatus;
import com.company.tai.asset.entity.FixedAsset;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface FixedAssetRepository extends JpaRepository<FixedAsset, Long> {

    List<FixedAsset> findAllByOrderByAcquisitionDateDescIdDesc();

    List<FixedAsset> findByStatus(AssetStatus status);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT a FROM FixedAsset a WHERE a.id = :id")
    Optional<FixedAsset> findByIdForUpdate(@Param("id") Long id);
}
