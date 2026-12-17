package com.paylink.paylink.biller.repository;

import com.paylink.paylink.biller.entity.Biller;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface BillerRepository extends JpaRepository<Biller, UUID> {

	boolean existsByCodeIgnoreCase(String code);

	Optional<Biller> findByCodeIgnoreCase(String code);

	Optional<Biller> findByBillerIdAndActiveTrue(UUID billerId);

	List<Biller> findAllByOrderByNameAsc();

	List<Biller> findByActiveTrueOrderByNameAsc();
}
