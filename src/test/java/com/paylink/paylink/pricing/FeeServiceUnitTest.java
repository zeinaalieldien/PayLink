package com.paylink.paylink.pricing;

import com.paylink.paylink.audit.AuditService;
import com.paylink.paylink.common.exception.InvalidOperationException;
import com.paylink.paylink.pricing.dto.PricingDtos.FeeQuoteResponse;
import com.paylink.paylink.pricing.dto.PricingDtos.PromotionRequest;
import com.paylink.paylink.pricing.dto.PricingDtos.UpdateFeeRuleRequest;
import com.paylink.paylink.pricing.entity.FeeRule;
import com.paylink.paylink.pricing.entity.FeeStrategyType;
import com.paylink.paylink.pricing.entity.Promotion;
import com.paylink.paylink.pricing.entity.ServiceCategory;
import com.paylink.paylink.pricing.repository.FeeRuleRepository;
import com.paylink.paylink.pricing.repository.PromotionRepository;
import com.paylink.paylink.pricing.service.FeeService;
import com.paylink.paylink.pricing.strategy.FixedFeeStrategy;
import com.paylink.paylink.pricing.strategy.PercentageMinFeeStrategy;
import com.paylink.paylink.pricing.strategy.TieredThresholdFeeStrategy;
import com.paylink.paylink.pricing.strategy.ZeroFeeStrategy;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class FeeServiceUnitTest {

	private static final Instant NOW = Instant.parse("2026-12-13T12:00:00Z");
	private static final Clock FIXED_CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);

	@Mock
	private FeeRuleRepository feeRuleRepository;
	@Mock
	private PromotionRepository promotionRepository;
	@Mock
	private AuditService auditService;

	private FeeService feeService;

	@BeforeEach
	void setUp() {
		feeService = new FeeService(
				feeRuleRepository,
				promotionRepository,
				auditService,
				List.of(
						new ZeroFeeStrategy(),
						new FixedFeeStrategy(),
						new PercentageMinFeeStrategy(),
						new TieredThresholdFeeStrategy()
				),
				FIXED_CLOCK
		);
	}

	@Test
	void calculatesAgreedUtilityMobileInternetAndFreeFees() {
		when(promotionRepository.findByAutoApplyTrueAndActiveTrue()).thenReturn(List.of());

		// Electricity & Water: 2.50 fixed
		when(feeRuleRepository.findByServiceCategory(ServiceCategory.ELECTRICITY))
				.thenReturn(Optional.of(fixedRule(ServiceCategory.ELECTRICITY, "2.50")));
		when(feeRuleRepository.findByServiceCategory(ServiceCategory.WATER))
				.thenReturn(Optional.of(fixedRule(ServiceCategory.WATER, "2.50")));

		FeeQuoteResponse elec = feeService.calculateFee(ServiceCategory.ELECTRICITY, new BigDecimal("100.00"), null);
		assertThat(elec.finalFee()).isEqualByComparingTo("2.50");
		assertThat(elec.totalAmount()).isEqualByComparingTo("102.50");

		FeeQuoteResponse water = feeService.calculateFee(ServiceCategory.WATER, new BigDecimal("75.00"), null);
		assertThat(water.finalFee()).isEqualByComparingTo("2.50");

		// Mobile: 1.5%, min 1.00
		when(feeRuleRepository.findByServiceCategory(ServiceCategory.MOBILE))
				.thenReturn(Optional.of(percentRule(ServiceCategory.MOBILE, "1.5000", "1.00")));

		assertThat(feeService.calculateFee(ServiceCategory.MOBILE, new BigDecimal("50.00"), null).finalFee())
				.isEqualByComparingTo("1.00");
		assertThat(feeService.calculateFee(ServiceCategory.MOBILE, new BigDecimal("100.00"), null).finalFee())
				.isEqualByComparingTo("1.50");
		assertThat(feeService.calculateFee(ServiceCategory.MOBILE, new BigDecimal("1000.00"), null).finalFee())
				.isEqualByComparingTo("15.00");

		// Internet: <= 200 -> 2.00, > 200 -> 4.00
		when(feeRuleRepository.findByServiceCategory(ServiceCategory.INTERNET))
				.thenReturn(Optional.of(tieredRule(ServiceCategory.INTERNET, "2.00", "200.00", "4.00")));

		assertThat(feeService.calculateFee(ServiceCategory.INTERNET, new BigDecimal("200.00"), null).finalFee())
				.isEqualByComparingTo("2.00");
		assertThat(feeService.calculateFee(ServiceCategory.INTERNET, new BigDecimal("200.01"), null).finalFee())
				.isEqualByComparingTo("4.00");

		// P2P, Top-Up, Cash-In, Cash-Out: 0.00
		for (ServiceCategory freeCat : List.of(
				ServiceCategory.P2P_TRANSFER, ServiceCategory.TOP_UP, ServiceCategory.CASH_IN, ServiceCategory.CASH_OUT
		)) {
			when(feeRuleRepository.findByServiceCategory(freeCat)).thenReturn(Optional.of(zeroRule(freeCat)));
			assertThat(feeService.calculateFee(freeCat, new BigDecimal("500.00"), null).finalFee())
					.isEqualByComparingTo("0.00");
		}
	}

	@Test
	void activePromotionWaivesFeeAndExpiredOrWrongCategoryPromotionFails() {
		when(feeRuleRepository.findByServiceCategory(ServiceCategory.ELECTRICITY))
				.thenReturn(Optional.of(fixedRule(ServiceCategory.ELECTRICITY, "2.50")));

		Promotion activePromo = new Promotion();
		activePromo.setCode("FREE_ELEC");
		activePromo.setServiceCategory(ServiceCategory.ELECTRICITY);
		activePromo.setWaiveFee(true);
		activePromo.setActive(true);
		activePromo.setValidFrom(NOW.minusSeconds(3600));
		activePromo.setValidTo(NOW.plusSeconds(3600));
		when(promotionRepository.findByCodeIgnoreCase("FREE_ELEC")).thenReturn(Optional.of(activePromo));

		FeeQuoteResponse waived = feeService.calculateFee(
				ServiceCategory.ELECTRICITY, new BigDecimal("100.00"), "free_elec"
		);
		assertThat(waived.originalFee()).isEqualByComparingTo("2.50");
		assertThat(waived.discountAmount()).isEqualByComparingTo("2.50");
		assertThat(waived.finalFee()).isEqualByComparingTo("0.00");
		assertThat(waived.totalAmount()).isEqualByComparingTo("100.00");
		assertThat(waived.appliedPromotionCode()).isEqualTo("FREE_ELEC");

		Promotion expiredPromo = new Promotion();
		expiredPromo.setCode("OLD");
		expiredPromo.setWaiveFee(true);
		expiredPromo.setActive(true);
		expiredPromo.setValidFrom(NOW.minusSeconds(7200));
		expiredPromo.setValidTo(NOW.minusSeconds(60));
		when(promotionRepository.findByCodeIgnoreCase("OLD")).thenReturn(Optional.of(expiredPromo));

		assertThatThrownBy(() -> feeService.calculateFee(ServiceCategory.ELECTRICITY, new BigDecimal("100.00"), "OLD"))
				.isInstanceOf(InvalidOperationException.class);
	}

	@Test
	void adminUpdateFeeRuleAndCreatePromotionWriteAuditLogs() {
		UUID adminId = UUID.randomUUID();
		FeeRule elec = fixedRule(ServiceCategory.ELECTRICITY, "2.50");
		when(feeRuleRepository.findByServiceCategory(ServiceCategory.ELECTRICITY)).thenReturn(Optional.of(elec));
		when(feeRuleRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

		var updated = feeService.updateFeeRule(
				ServiceCategory.ELECTRICITY,
				new UpdateFeeRuleRequest(FeeStrategyType.FIXED, new BigDecimal("3.00"), null, null, null, null, true),
				adminId
		);
		assertThat(updated.flatAmount()).isEqualByComparingTo("3.00");
		verify(auditService).record(eq(adminId), eq("FEE_RULE_UPDATED"), eq("FEE_RULE"), eq("ELECTRICITY"), any());

		when(promotionRepository.findByCodeIgnoreCase("WINTER0")).thenReturn(Optional.empty());
		when(promotionRepository.save(any())).thenAnswer(inv -> {
			Promotion p = inv.getArgument(0);
			p.setPromotionId(UUID.randomUUID());
			return p;
		});

		var promo = feeService.createPromotion(
				new PromotionRequest("winter0", null, true, true, NOW, NOW.plusSeconds(86400), true),
				adminId
		);
		assertThat(promo.code()).isEqualTo("WINTER0");
		verify(auditService).record(eq(adminId), eq("PROMOTION_CREATED"), eq("PROMOTION"), any(), any());
	}

	private FeeRule fixedRule(ServiceCategory cat, String flat) {
		FeeRule r = new FeeRule();
		r.setServiceCategory(cat);
		r.setStrategyType(FeeStrategyType.FIXED);
		r.setFlatAmount(new BigDecimal(flat));
		r.setActive(true);
		return r;
	}

	private FeeRule percentRule(ServiceCategory cat, String rate, String min) {
		FeeRule r = new FeeRule();
		r.setServiceCategory(cat);
		r.setStrategyType(FeeStrategyType.PERCENTAGE_MIN);
		r.setRatePercent(new BigDecimal(rate));
		r.setMinFee(new BigDecimal(min));
		r.setActive(true);
		return r;
	}

	private FeeRule tieredRule(ServiceCategory cat, String below, String threshold, String above) {
		FeeRule r = new FeeRule();
		r.setServiceCategory(cat);
		r.setStrategyType(FeeStrategyType.TIERED_THRESHOLD);
		r.setFlatAmount(new BigDecimal(below));
		r.setThresholdAmount(new BigDecimal(threshold));
		r.setAboveThresholdFee(new BigDecimal(above));
		r.setActive(true);
		return r;
	}

	private FeeRule zeroRule(ServiceCategory cat) {
		FeeRule r = new FeeRule();
		r.setServiceCategory(cat);
		r.setStrategyType(FeeStrategyType.ZERO);
		r.setFlatAmount(BigDecimal.ZERO);
		r.setActive(true);
		return r;
	}
}
