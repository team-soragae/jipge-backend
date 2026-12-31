package com.soragae.jipge.domain.member.quota;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.util.Assert;

/**
 * AI 질문 사용량 제한 설정. 값은 {@code jipge.quota.*}에 둔다.
 *
 * @param memberDaily 회원 한 명이 하루에 할 수 있는 질문 수(NFR-036)
 * @param memberPerMinute 회원 한 명이 1분에 할 수 있는 질문 수. 외부 테스트 전용이다.
 */
@ConfigurationProperties("jipge.quota")
public record QuotaProperties(int memberDaily, int memberPerMinute) {

	public QuotaProperties {
		Assert.isTrue(memberDaily > 0, "jipge.quota.member-daily must be positive");
		Assert.isTrue(memberPerMinute > 0, "jipge.quota.member-per-minute must be positive");
	}

}
