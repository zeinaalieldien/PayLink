package com.paylink.paylink.biller.repository;

import com.paylink.paylink.biller.entity.BillerServiceField;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface BillerServiceFieldRepository extends JpaRepository<BillerServiceField, UUID> {

	List<BillerServiceField> findByBillerService_ServiceIdOrderByDisplayOrderAscFieldKeyAsc(UUID serviceId);
}
