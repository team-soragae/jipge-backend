package com.soragae.jipge.domain.auth.history;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.util.Assert;

/**
 * 로그인 기록 설정. 값은 {@code jipge.login-history.*}에 둔다.
 *
 * @param retention 기록을 남겨 두는 기간. 지나면 정리 작업이 지운다(테이블 정의서 3절).
 * @param purgeInterval 정리 작업을 실행하는 주기
 */
@ConfigurationProperties("jipge.login-history")
public record LoginHistoryProperties(Duration retention, Duration purgeInterval) {

	public LoginHistoryProperties {
		Assert.isTrue(retention != null && retention.isPositive(), "jipge.login-history.retention must be positive");
		Assert.isTrue(purgeInterval != null && purgeInterval.isPositive(),
				"jipge.login-history.purge-interval must be positive");
	}

}
