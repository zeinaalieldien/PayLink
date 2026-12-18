package com.paylink.paylink.biller;

import com.paylink.paylink.account.entity.AccountStatus;
import com.paylink.paylink.account.entity.User;
import com.paylink.paylink.account.entity.VerificationLevel;
import com.paylink.paylink.account.repository.UserRepository;
import com.paylink.paylink.common.security.AuthenticatedActor;
import com.paylink.paylink.security.JwtService;
import com.paylink.paylink.security.Role;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.UUID;

import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@Transactional
class BillerCatalogIntegrationTest {

	@Autowired
	private WebApplicationContext context;
	@Autowired
	private ObjectMapper objectMapper;
	@Autowired
	private UserRepository userRepository;
	@Autowired
	private PasswordEncoder passwordEncoder;
	@Autowired
	private JwtService jwtService;

	private MockMvc mockMvc;

	@BeforeEach
	void setUpMockMvc() {
		mockMvc = MockMvcBuilders.webAppContextSetup(context)
				.apply(springSecurity())
				.build();
	}

	@Test
	void seededExampleBillersAndFullAdminCustomerLifecycle() throws Exception {
		String suffix = UUID.randomUUID().toString().substring(0, 8);
		User admin = createUser(Role.ADMIN, "biller-adm-" + suffix);
		User customer = createUser(Role.CUSTOMER, "biller-cust-" + suffix);
		String adminToken = tokenFor(admin);
		String customerToken = tokenFor(customer);

		// 1. Verify seeded example billers (ElectroCo, AquaCo, TopUpNet)
		mockMvc.perform(get("/api/billers")
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$[*].code", hasItem("ELECTROCO")))
				.andExpect(jsonPath("$[*].code", hasItem("AQUACO")))
				.andExpect(jsonPath("$[*].code", hasItem("TOPUPNET")));

		// 2. Create a new biller with service and required fields
		String uniqueCode = ("GASCO_" + suffix).toUpperCase();
		MvcResult createRes = mockMvc.perform(post("/api/admin/billers")
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{
								  "code": "%s",
								  "name": "GasCo",
								  "description": "Natural gas bill provider",
								  "active": true,
								  "services": [
								    {
								      "serviceCode": "GAS_BILL",
								      "name": "Gas Monthly Bill",
								      "description": "Monthly residential gas bill",
								      "serviceCategory": "ELECTRICITY",
								      "minAmount": 15.00,
								      "maxAmount": 2500.00,
								      "active": true,
								      "requiredFields": [
								        {
								          "fieldKey": "contractNumber",
								          "label": "Contract Number",
								          "fieldType": "TEXT",
								          "required": true,
								          "validationRegex": "^[0-9]{6,10}$",
								          "displayOrder": 1
								        }
								      ]
								    }
								  ]
								}
								""".formatted(uniqueCode)))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.code").value(uniqueCode))
				.andExpect(jsonPath("$.services[0].serviceCode").value("GAS_BILL"))
				.andReturn();

		JsonNode createdNode = objectMapper.readTree(createRes.getResponse().getContentAsString());
		String billerId = createdNode.get("billerId").asString();
		String serviceId = createdNode.get("services").get(0).get("serviceId").asString();

		// 3. Duplicate biller code -> 409 Conflict
		mockMvc.perform(post("/api/admin/billers")
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{
								  "code": "%s",
								  "name": "Duplicate GasCo"
								}
								""".formatted(uniqueCode.toLowerCase())))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("DUPLICATE_BILLER_CODE"));

		// 4. Update biller metadata
		mockMvc.perform(put("/api/admin/billers/{billerId}", billerId)
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{
								  "code": "%s",
								  "name": "GasCo Egypt",
								  "description": "Updated gas utility provider",
								  "active": true
								}
								""".formatted(uniqueCode)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.name").value("GasCo Egypt"));

		// 5. Retrieve services and required fields
		mockMvc.perform(get("/api/billers/{billerId}/services", billerId)
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$[0].serviceCode").value("GAS_BILL"));

		mockMvc.perform(get("/api/billers/{billerId}/services/{serviceId}/fields", billerId, serviceId)
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$[0].fieldKey").value("contractNumber"));

		// 6. Disable biller -> hidden from active list, visible in admin list, payment blocked
		mockMvc.perform(patch("/api/admin/billers/{billerId}/status", billerId)
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"active\": false}"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.active").value(false));

		mockMvc.perform(get("/api/billers")
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$[*].code", not(hasItem(uniqueCode))));

		mockMvc.perform(get("/api/admin/billers")
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$[*].code", hasItem(uniqueCode)));

		mockMvc.perform(post("/api/billers/{billerId}/services/{serviceId}/validate", billerId, serviceId)
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken)
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{
								  "amount": 100.00,
								  "inputs": { "contractNumber": "123456" }
								}
								"""))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("BILLER_OR_SERVICE_DISABLED"));

		// 7. Re-enable biller, disable service -> payment still blocked
		mockMvc.perform(patch("/api/admin/billers/{billerId}/status", billerId)
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"active\": true}"))
				.andExpect(status().isOk());

		mockMvc.perform(patch("/api/admin/billers/{billerId}/services/{serviceId}/status", billerId, serviceId)
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"active\": false}"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.active").value(false));

		mockMvc.perform(post("/api/billers/{billerId}/services/{serviceId}/validate", billerId, serviceId)
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken)
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{
								  "amount": 100.00,
								  "inputs": { "contractNumber": "123456" }
								}
								"""))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("BILLER_OR_SERVICE_DISABLED"));

		// 8. Re-enable service -> invalid amounts and invalid required fields rejected, valid accepted
		mockMvc.perform(patch("/api/admin/billers/{billerId}/services/{serviceId}/status", billerId, serviceId)
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"active\": true}"))
				.andExpect(status().isOk());

		mockMvc.perform(post("/api/billers/{billerId}/services/{serviceId}/validate", billerId, serviceId)
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken)
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{
								  "amount": 5.00,
								  "inputs": { "contractNumber": "123456" }
								}
								"""))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("INVALID_OPERATION"));

		mockMvc.perform(post("/api/billers/{billerId}/services/{serviceId}/validate", billerId, serviceId)
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken)
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{
								  "amount": 150.00,
								  "inputs": {}
								}
								"""))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("INVALID_OPERATION"));

		mockMvc.perform(post("/api/billers/{billerId}/services/{serviceId}/validate", billerId, serviceId)
						.header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken)
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{
								  "amount": 150.00,
								  "inputs": { "contractNumber": "12345678" }
								}
								"""))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.eligible").value(true))
				.andExpect(jsonPath("$.billerCode").value(uniqueCode))
				.andExpect(jsonPath("$.serviceCode").value("GAS_BILL"));
	}

	private User createUser(Role role, String prefix) {
		User u = new User();
		u.setFullName(prefix);
		u.setEmail(prefix + "@paylink.eg");
		u.setPhoneNumber("018" + String.format("%08d", Math.abs(prefix.hashCode() % 100_000_000)));
		u.setPasswordHash(passwordEncoder.encode("secret123"));
		u.setRole(role);
		u.setStatus(AccountStatus.ACTIVE);
		u.setVerificationLevel(VerificationLevel.VERIFIED);
		return userRepository.saveAndFlush(u);
	}

	private String tokenFor(User u) {
		return jwtService.generateToken(new AuthenticatedActor(u.getUserId(), u.getEmail(), u.getRole().name()));
	}
}
