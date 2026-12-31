package com.soragae.jipge.domain.guest;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.util.Assert;

/**
 * 비회원 설정. 값은 {@code jipge.guest.*}에 둔다.
 *
 * @param enabled 비회원 이용을 받을지. 외부 테스트에서는 끈다.
 * @param sessionTtl 비회원 세션과 대화를 유지하는 시간(D-16). 세션을 만든 때부터 세며, 써도 늘어나지 않는다.
 * @param questionLimit 세션 하나로 할 수 있는 질문 수(NFR-008)
 * @param ipDailyLimit IP 하나로 하루(한국 시간 자정 기준)에 할 수 있는 비회원 질문 수(NFR-008)
 */
@ConfigurationProperties("jipge.guest")
public record GuestProperties(boolean enabled, Duration sessionTtl, int questionLimit, int ipDailyLimit) {

	public GuestProperties {
		Assert.isTrue(sessionTtl != null && sessionTtl.isPositive(), "jipge.guest.session-ttl must be positive");
		Assert.isTrue(questionLimit > 0, "jipge.guest.question-limit must be positive");
		Assert.isTrue(ipDailyLimit > 0, "jipge.guest.ip-daily-limit must be positive");
	}

}
