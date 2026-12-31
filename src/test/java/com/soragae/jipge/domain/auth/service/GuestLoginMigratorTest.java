package com.soragae.jipge.domain.auth.service;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** 로그인 후 돌아갈 경로에서 보고 있던 대화를 찾는지 검증한다. 옮기는 과정은 {@code GuestMigrationFlowTest}에서 검증한다. */
class GuestLoginMigratorTest {

	@ParameterizedTest
	@ValueSource(strings = { "/chat/c_01ABC", "/chat/c_01ABC/", "/chat/c_01ABC?card=1", "/chat/c_01ABC#m1" })
	void 대화_화면_경로면_대화_ID를_꺼낸다(String returnTo) {
		assertThat(GuestLoginMigrator.viewedConversationId(returnTo)).isEqualTo("c_01ABC");
	}

	@ParameterizedTest
	@ValueSource(strings = { "/", "/chat", "/chat/", "/region", "/chat/c_*", "/chat/c_01ABC/more", "/chat/c_01:turn" })
	void 다른_화면이거나_대화_ID가_아니면_없다(String returnTo) {
		assertThat(GuestLoginMigrator.viewedConversationId(returnTo)).isNull();
	}

}
