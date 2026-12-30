package com.soragae.jipge.domain.conversation.support;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.time.Duration;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.io.ClassPathResource;

/** 기본 설정값이 명세와 같고, 잘못된 값으로는 서버가 시작되지 않는지 검증한다. */
class ConversationPropertiesTest {

	private static final Duration TIMEOUT = Duration.ofSeconds(150);

	private static final Duration RETENTION = Duration.ofDays(7);

	private static final Duration INTERVAL = Duration.ofHours(1);

	@Test
	void 기본값은_실행_상한_150초_최근_5턴_삭제_뒤_7일_보관_1시간마다_정리다() throws IOException {
		StandardEnvironment environment = new StandardEnvironment();
		new YamlPropertySourceLoader().load("application", new ClassPathResource("application.yaml"))
			.forEach(environment.getPropertySources()::addLast);

		assertThat(Binder.get(environment).bind("jipge.conversation", ConversationProperties.class).get())
			.isEqualTo(new ConversationProperties(TIMEOUT, 5, RETENTION, INTERVAL));
	}

	@Test
	void 시간이나_턴_수가_없거나_0_이하이면_실패한다() {
		assertThatThrownBy(() -> new ConversationProperties(null, 5, RETENTION, INTERVAL))
			.hasMessageContaining("running-turn-timeout");
		assertThatThrownBy(() -> new ConversationProperties(Duration.ZERO, 5, RETENTION, INTERVAL))
			.hasMessageContaining("running-turn-timeout");
		assertThatThrownBy(() -> new ConversationProperties(TIMEOUT, 0, RETENTION, INTERVAL))
			.hasMessageContaining("recent-turns");
		assertThatThrownBy(() -> new ConversationProperties(TIMEOUT, 5, null, INTERVAL))
			.hasMessageContaining("deleted-retention");
		assertThatThrownBy(() -> new ConversationProperties(TIMEOUT, 5, Duration.ZERO, INTERVAL))
			.hasMessageContaining("deleted-retention");
		assertThatThrownBy(() -> new ConversationProperties(TIMEOUT, 5, RETENTION, null))
			.hasMessageContaining("purge-interval");
		assertThatThrownBy(() -> new ConversationProperties(TIMEOUT, 5, RETENTION, Duration.ZERO))
			.hasMessageContaining("purge-interval");
	}

}
