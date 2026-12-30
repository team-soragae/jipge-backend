package com.soragae.jipge.domain.conversation.support;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.util.Assert;

/**
 * 대화·턴 처리 설정. 값은 {@code jipge.conversation.*}에 둔다.
 *
 * @param runningTurnTimeout 보고 없이 이 시간이 지난 실행 중 턴은 다음 턴 접수 때 중단 처리한다(상태 설계서 4.2절).
 * @param recentTurns 턴 접수 응답에 담는 최근 턴 수(상태 설계서 7절)
 */
@ConfigurationProperties("jipge.conversation")
public record ConversationProperties(Duration runningTurnTimeout, int recentTurns) {

	public ConversationProperties {
		Assert.isTrue(runningTurnTimeout != null && runningTurnTimeout.isPositive(),
				"jipge.conversation.running-turn-timeout must be positive");
		Assert.isTrue(recentTurns > 0, "jipge.conversation.recent-turns must be positive");
	}

}
