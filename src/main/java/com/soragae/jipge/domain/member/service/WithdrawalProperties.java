package com.soragae.jipge.domain.member.service;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.util.Assert;

/**
 * 외부 테스트 전용 탈퇴 설정. 값은 {@code jipge.withdrawal.*}에 둔다.
 *
 * @param conversationRetention 탈퇴한 회원의 대화를 남겨 두는 기간
 * @param purgeInterval 기간이 지난 대화를 지우는 작업의 주기
 */
@ConfigurationProperties("jipge.withdrawal")
public record WithdrawalProperties(Duration conversationRetention, Duration purgeInterval) {

	public WithdrawalProperties {
		Assert.isTrue(conversationRetention != null && conversationRetention.isPositive(),
				"jipge.withdrawal.conversation-retention must be positive");
		Assert.isTrue(purgeInterval != null && purgeInterval.isPositive(),
				"jipge.withdrawal.purge-interval must be positive");
	}

}
