package com.squirrel.tickting.domain.audit;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.squirrel.tickting.global.security.AccountType;
import com.squirrel.tickting.global.security.CustomUserDetails;
import com.squirrel.tickting.support.IntegrationTestSupport;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** 내 사업체 변경 이력. 다른 사업체의 로그나 판매자와 상관없는 관리자 로그가 섞여 보이면 안 된다. */
class SellerAuditLogQueryApiTest extends IntegrationTestSupport {

	private static final long MY_BUSINESS = 981L;
	private static final long OTHER_BUSINESS = 982L;
	private static final long STAFF = 61L;

	@Test
	@DisplayName("담당자도 내 사업체 로그만 최신순으로 보고, 관리자가 우리 회차를 바꾼 로그는 보이며 다른 사업체·사업체 없는 로그는 안 보인다")
	void showsOnlyMyBusinessLogs() throws Exception {
		long created = insertLog("SELLER", STAFF, MY_BUSINESS, "SCHEDULE", "CREATE", null,
			"{\"startAt\": \"2026-12-24T19:00:00\"}", "2026-12-01 10:00:00");
		long canceledByAdmin = insertLog("ADMIN", 1L, MY_BUSINESS, "SCHEDULE", "CANCEL",
			"{\"status\": \"ON_SALE\"}", "{\"status\": \"CANCELED\"}", "2026-12-01 11:00:00");
		insertLog("SELLER", 99L, OTHER_BUSINESS, "SCHEDULE", "CANCEL", null, null, "2026-12-01 12:00:00");
		insertLog("ADMIN", 1L, null, "SELLER_BUSINESS", "APPROVE", null, null, "2026-12-01 13:00:00");

		mockMvc.perform(get("/api/v1/seller/audit-logs")
				.cookie(sessionCookie(new CustomUserDetails(STAFF, AccountType.SELLER, "STAFF", MY_BUSINESS))))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.data.totalElements").value(2))
			.andExpect(jsonPath("$.data.content[*].auditLogId").value(contains((int)canceledByAdmin, (int)created)))
			.andExpect(jsonPath("$.data.content[0].actorType").value("ADMIN"))
			.andExpect(jsonPath("$.data.content[0].before.status").value("ON_SALE"))
			.andExpect(jsonPath("$.data.content[0].after.status").value("CANCELED"))
			.andExpect(jsonPath("$.data.content[1].before").value(nullValue()));
	}

	private long insertLog(String actorType, Long actorId, Long businessId, String targetType, String action,
		String before, String after, String createdAt) {
		return jdbc.queryForObject("""
			INSERT INTO audit_log (actor_type, actor_id, business_id, target_type, target_id, action,
			                       before_value, after_value, created_at)
			VALUES (?, ?, ?, ?, 1, ?, CAST(? AS jsonb), CAST(? AS jsonb), CAST(? AS timestamp))
			RETURNING id
			""", Long.class, actorType, actorId, businessId, targetType, action, before, after, createdAt);
	}
}
