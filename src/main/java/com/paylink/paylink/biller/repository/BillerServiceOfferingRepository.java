package com.paylink.paylink.biller.repository;

import com.paylink.paylink.biller.entity.BillerServiceOffering;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface BillerServiceOfferingRepository extends JpaRepository<BillerServiceOffering, UUID> {

	List<BillerServiceOffering> findByBiller_BillerIdOrderByNameAsc(UUID billerId);

	List<BillerServiceOffering> findByBiller_BillerIdAndActiveTrueOrderByNameAsc(UUID billerId);

	Optional<BillerServiceOffering> findByServiceIdAndBiller_BillerId(UUID serviceId, UUID billerId);

	boolean existsByBiller_BillerIdAndServiceCodeIgnoreCase(UUID billerId, String serviceCode);
}
