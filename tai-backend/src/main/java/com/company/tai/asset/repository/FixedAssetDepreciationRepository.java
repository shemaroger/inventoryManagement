package com.company.tai.asset.repository;

import com.company.tai.asset.entity.FixedAssetDepreciation;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface FixedAssetDepreciationRepository extends JpaRepository<FixedAssetDepreciation, Long> {

    List<FixedAssetDepreciation> findByAssetIdOrderByPeriodAsc(Long assetId);

    Optional<FixedAssetDepreciation> findByAssetIdAndPeriod(Long assetId, LocalDate period);

    boolean existsByAssetId(Long assetId);

    // [assetId, total charged]
    @Query("SELECT d.asset.id, SUM(d.amount) FROM FixedAssetDepreciation d GROUP BY d.asset.id")
    List<Object[]> totalsByAsset();

    @Query("SELECT MAX(d.period) FROM FixedAssetDepreciation d")
    Optional<LocalDate> lastPeriod();
}
