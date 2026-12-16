package com.paylink.paylink.pricing.service;

import com.paylink.paylink.audit.AuditService;
import com.paylink.paylink.common.exception.InvalidOperationException;
import com.paylink.paylink.common.exception.ResourceNotFoundException;
import com.paylink.paylink.pricing.dto.PricingDtos.FeeQuoteResponse;
import com.paylink.paylink.pricing.dto.PricingDtos.FeeRuleResponse;
import com.paylink.paylink.pricing.dto.PricingDtos.PromotionRequest;
import com.paylink.paylink.pricing.dto.PricingDtos.PromotionResponse;
import com.paylink.paylink.pricing.dto.PricingDtos.UpdateFeeRuleRequest;
import com.paylink.paylink.pricing.entity.FeeRule;
import com.paylink.paylink.pricing.entity.FeeStrategyType;
import com.paylink.paylink.pricing.entity.Promotion;
import com.paylink.paylink.pricing.entity.ServiceCategory;
import com.paylink.paylink.pricing.repository.FeeRuleRepository;
import com.paylink.paylink.pricing.repository.PromotionRepository;
import com.paylink.paylink.pricing.strategy.FeeCalculationStrategy;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Calculates dynamic service fees via the Fee Strategy pattern and applies active promotions (FR-8, FR-25).
 */
@Service
public class FeeService {

	private static final BigDecimal ZERO_MONEY = new BigDecimal("0.00");

	private final FeeRuleRepository feeRuleRepository;
	private final PromotionRepository promotionRepository;
	private final AuditService auditService;
	private final Map<FeeStrategyType, FeeCalculationStrategy> strategies;
	private final Clock clock;

	@Autowired
	public FeeService(
			FeeRuleRepository feeRuleRepository,
			PromotionRepository promotionRepository,
			AuditService auditService,
			List<FeeCalculationStrategy> strategyList
	) {
		this(feeRuleRepository, promotionRepository, auditService, strategyList, Clock.systemUTC());
	}

	public FeeService(
			FeeRuleRepository feeRuleRepository,
			PromotionRepository promotionRepository,
			AuditService auditService,
			List<FeeCalculationStrategy> strategyList,
			Clock clock
	) {
		this.feeRuleRepository = feeRuleRepository;
		this.promotionRepository = promotionRepository;
		this.auditService = auditService;
		this.clock = clock;
		this.strategies = new EnumMap<>(FeeStrategyType.class);
		for (FeeCalculationStrategy strategy : strategyList) {
			this.strategies.put(strategy.supports(), strategy);
		}
	}

	@Transactional(readOnly = true)
	public FeeQuoteResponse calculateFee(ServiceCategory category, BigDecimal amount, String promoCode) {
		if (category == null) {
			throw new InvalidOperationException("Service category is required");
		}
		if (amount == null || amount.compareTo(BigDecimal.ZERO) <= 0) {
			throw new InvalidOperationException("Amount must be positive");
		}
		BigDecimal normalizedAmount = amount.setScale(2, RoundingMode.HALF_UP);

		FeeRule rule = feeRuleRepository.findByServiceCategory(category)
				.orElseThrow(() -> new ResourceNotFoundException("Fee rule not found for " + category));

		BigDecimal originalFee = ZERO_MONEY;
		if (rule.isActive()) {
			FeeCalculationStrategy strategy = strategies.get(rule.getStrategyType());
			if (strategy == null) {
				throw new IllegalStateException("No FeeCalculationStrategy registered for " + rule.getStrategyType());
			}
			originalFee = strategy.calculateFee(normalizedAmount, rule).setScale(2, RoundingMode.HALF_UP);
		}

		Optional<Promotion> promotion = resolvePromotion(category, promoCode);
		BigDecimal discountAmount = promotion.isPresent() ? originalFee : ZERO_MONEY;
		BigDecimal finalFee = originalFee.subtract(discountAmount);
		BigDecimal totalAmount = normalizedAmount.add(finalFee);

		return new FeeQuoteResponse(
				category,
				normalizedAmount,
				originalFee,
				discountAmount,
				finalFee,
				totalAmount,
				promotion.map(Promotion::getCode).orElse(null),
				rule.getStrategyType()
		);
	}

	@Transactional(readOnly = true)
	public List<FeeRuleResponse> listFeeRules() {
		return feeRuleRepository.findAll().stream()
				.map(this::toFeeRuleResponse)
				.toList();
	}

	@Transactional
	public FeeRuleResponse updateFeeRule(
			ServiceCategory category,
			UpdateFeeRuleRequest request,
			UUID adminUserId
	) {
		FeeRule rule = feeRuleRepository.findByServiceCategory(category)
				.orElseThrow(() -> new ResourceNotFoundException("Fee rule not found for " + category));

		rule.setStrategyType(request.strategyType());
		rule.setFlatAmount(request.flatAmount());
		rule.setRatePercent(request.ratePercent());
		rule.setMinFee(request.minFee());
		rule.setThresholdAmount(request.thresholdAmount());
		rule.setAboveThresholdFee(request.aboveThresholdFee());
		rule.setActive(request.active());

		FeeRule saved = feeRuleRepository.save(rule);
		auditService.record(adminUserId, "FEE_RULE_UPDATED", "FEE_RULE", category.name(),
				"Updated strategy=" + saved.getStrategyType() + ", active=" + saved.isActive());
		return toFeeRuleResponse(saved);
	}

	@Transactional(readOnly = true)
	public List<PromotionResponse> listPromotions() {
		return promotionRepository.findAll().stream()
				.map(this::toPromotionResponse)
				.toList();
	}

	@Transactional
	public PromotionResponse createPromotion(PromotionRequest request, UUID adminUserId) {
		validatePromotionWindow(request);
		String code = request.code().trim().toUpperCase();
		if (promotionRepository.findByCodeIgnoreCase(code).isPresent()) {
			throw new InvalidOperationException("Promotion code already exists: " + code);
		}
		Promotion promotion = new Promotion();
		applyPromotionFields(promotion, request, code);
		Promotion saved = promotionRepository.save(promotion);

		auditService.record(adminUserId, "PROMOTION_CREATED", "PROMOTION", saved.getPromotionId().toString(),
				"Created promotion " + saved.getCode());
		return toPromotionResponse(saved);
	}

	@Transactional
	public PromotionResponse updatePromotion(UUID promotionId, PromotionRequest request, UUID adminUserId) {
		validatePromotionWindow(request);
		Promotion promotion = promotionRepository.findById(promotionId)
				.orElseThrow(() -> new ResourceNotFoundException("Promotion not found: " + promotionId));
		String code = request.code().trim().toUpperCase();
		promotionRepository.findByCodeIgnoreCase(code)
				.filter(existing -> !existing.getPromotionId().equals(promotionId))
				.ifPresent(existing -> {
					throw new InvalidOperationException("Promotion code already exists: " + code);
				});

		applyPromotionFields(promotion, request, code);
		Promotion saved = promotionRepository.save(promotion);
		auditService.record(adminUserId, "PROMOTION_UPDATED", "PROMOTION", saved.getPromotionId().toString(),
				"Updated promotion " + saved.getCode() + " active=" + saved.isActive());
		return toPromotionResponse(saved);
	}

	private Optional<Promotion> resolvePromotion(ServiceCategory category, String promoCode) {
		Instant now = clock.instant();
		if (promoCode != null && !promoCode.isBlank()) {
			Promotion promo = promotionRepository.findByCodeIgnoreCase(promoCode.trim().toUpperCase())
					.orElseThrow(() -> new InvalidOperationException("Invalid promotion code: " + promoCode));
			if (!promo.isApplicableAt(now, category)) {
				throw new InvalidOperationException("Promotion is expired, inactive, or not valid for " + category);
			}
			return Optional.of(promo);
		}
		return promotionRepository.findByAutoApplyTrueAndActiveTrue().stream()
				.filter(p -> p.isApplicableAt(now, category))
				.findFirst();
	}

	private void validatePromotionWindow(PromotionRequest request) {
		if (!request.validTo().isAfter(request.validFrom())) {
			throw new InvalidOperationException("validTo must be after validFrom");
		}
	}

	private void applyPromotionFields(Promotion promotion, PromotionRequest request, String normalizedCode) {
		promotion.setCode(normalizedCode);
		promotion.setServiceCategory(request.serviceCategory());
		promotion.setWaiveFee(request.waiveFee());
		promotion.setAutoApply(request.autoApply());
		promotion.setValidFrom(request.validFrom());
		promotion.setValidTo(request.validTo());
		promotion.setActive(request.active());
	}

	private FeeRuleResponse toFeeRuleResponse(FeeRule r) {
		return new FeeRuleResponse(
				r.getRuleId(), r.getServiceCategory(), r.getStrategyType(),
				r.getFlatAmount(), r.getRatePercent(), r.getMinFee(),
				r.getThresholdAmount(), r.getAboveThresholdFee(), r.isActive()
		);
	}

	private PromotionResponse toPromotionResponse(Promotion p) {
		return new PromotionResponse(
				p.getPromotionId(), p.getCode(), p.getServiceCategory(),
				p.isWaiveFee(), p.isAutoApply(), p.getValidFrom(), p.getValidTo(), p.isActive()
		);
	}
}
