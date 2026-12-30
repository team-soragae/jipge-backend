package com.soragae.jipge.domain.guest;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

import com.soragae.jipge.global.crypto.IpHasher;
import com.soragae.jipge.global.exception.BusinessException;

import tools.jackson.databind.json.JsonMapper;

/**
 * 비회원 질문 수 제한(NFR-008, D-16). 세션 하나의 질문 수와 IP 하나의 하루 질문 수를 함께 제한한다.
 *
 * <pre>
 * guest:{비회원 ID}의 questions → 세션에서 사용한 질문 수(세션과 함께 만료)
 * guest:{비회원 ID}의 ip:{턴 ID} → 그 질문을 센 IP 카운터 키. 돌려줄 때 같은 카운터를 줄인다.
 * {@value #IP_KEY_PREFIX}{IP 해시}:{날짜} (문자열, 한국 시간 자정에 만료) → 그날 사용한 질문 수
 * </pre>
 *
 * <p>쿠키를 지우고 새 세션을 만들어도 IP 상한은 그대로 적용된다. IP 원문은 저장하거나 로그에 남기지 않는다.
 *
 * <p>이 클래스는 무엇을 세고 돌려줄지만 정하고, 실제 변경은 대화를 저장하는 스크립트가 함께 처리한다.
 */
@Component
public class GuestQuota {

	static final String IP_KEY_PREFIX = "quota:guest-ip:";

	private static final ZoneId ZONE = ZoneId.of("Asia/Seoul");

	private final GuestProperties properties;

	private final IpHasher ipHasher;

	private final JsonMapper jsonMapper;

	private final Clock clock;

	public GuestQuota(GuestProperties properties, IpHasher ipHasher, JsonMapper jsonMapper, Clock clock) {
		this.properties = properties;
		this.ipHasher = ipHasher;
		this.jsonMapper = jsonMapper;
		this.clock = clock;
	}

	/**
	 * 접수한 질문을 1회로 센다.
	 *
	 * @param acceptedAt 접수 시각. IP는 이 시각의 날짜로 센다.
	 * @param interruptedTurnIds 이번 접수 때 중단 처리해 돌려줄 질문들
	 */
	public Change consume(String turnId, String clientIp, Instant acceptedAt, Collection<String> interruptedTurnIds) {
		LocalDate today = LocalDate.ofInstant(acceptedAt, ZONE);
		String counter = IP_KEY_PREFIX + this.ipHasher.hash(clientIp) + ":" + today;
		return new Change(turnId, counter, today.plusDays(1).atStartOfDay(ZONE).toInstant(),
				List.copyOf(interruptedTurnIds));
	}

	/** 실패하거나 중단된 질문을 돌려준다. 이미 돌려준 질문은 다시 돌려주지 않는다. */
	public Change refund(Collection<String> turnIds) {
		return new Change(null, null, null, List.copyOf(turnIds));
	}

	/** 질문 수를 바꾸지 않는다. */
	public Change none() {
		return refund(List.of());
	}

	/** 대화를 저장할 때 함께 반영할 질문 수 변경. */
	public final class Change {

		private final @Nullable String turnId;

		private final @Nullable String ipCounter;

		private final @Nullable Instant ipResetAt;

		private final List<String> refunds;

		private Change(@Nullable String turnId, @Nullable String ipCounter, @Nullable Instant ipResetAt,
				List<String> refunds) {
			this.turnId = turnId;
			this.ipCounter = ipCounter;
			this.ipResetAt = ipResetAt;
			this.refunds = refunds;
		}

		/** 새로 세는 질문의 턴 ID. 세지 않으면 {@code null}이다. */
		public @Nullable String turnId() {
			return this.turnId;
		}

		/** 저장 스크립트에 넘길 값. */
		public String toJson() {
			Map<String, Object> values = new LinkedHashMap<>();
			values.put("refunds", this.refunds);
			if (this.turnId != null && this.ipCounter != null && this.ipResetAt != null) {
				values.put("turnId", this.turnId);
				values.put("ipCounter", this.ipCounter);
				values.put("ipResetAt", this.ipResetAt.toEpochMilli());
				values.put("sessionLimit", GuestQuota.this.properties.questionLimit());
				values.put("ipLimit", GuestQuota.this.properties.ipDailyLimit());
			}
			return GuestQuota.this.jsonMapper.writeValueAsString(values);
		}

		/**
		 * 상한 초과 오류를 만든다. 문구는 세션과 IP 초과가 같다(정책정의서 13절).
		 *
		 * @param availableAt 다시 질문할 수 있는 시각(epoch ms). 세션 초과는 세션 만료, IP 초과는 다음 자정이다.
		 */
		public BusinessException exceeded(long availableAt) {
			Duration retryAfter = Duration.between(Instant.now(GuestQuota.this.clock),
					Instant.ofEpochMilli(availableAt));
			return new BusinessException(GuestErrorCode.QUOTA_EXCEEDED, "비회원은 질문을 "
					+ GuestQuota.this.properties.questionLimit() + "회까지 할 수 있어요. 로그인 후 계속 이용해주세요.", retryAfter);
		}

	}

}
