package com.soragae.jipge.domain.conversation.support;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** 첫 질문으로 대화 제목을 만드는 규칙을 검증한다(REQ-060). */
class ConversationTitlesTest {

	@Test
	void 짧은_질문은_그대로_제목이_된다() {
		assertThat(ConversationTitles.from("강남 근처 월세 추천해줘")).isEqualTo("강남 근처 월세 추천해줘");
	}

	@Test
	void 줄바꿈과_연속_공백은_한_칸으로_줄인다() {
		assertThat(ConversationTitles.from("  강남 근처\n\n월세   60만 원\t이하 ")).isEqualTo("강남 근처 월세 60만 원 이하");
	}

	@Test
	void 길이가_딱_맞으면_자르지_않는다() {
		String question = "가".repeat(ConversationTitles.MAX_LENGTH);

		assertThat(ConversationTitles.from(question)).isEqualTo(question);
	}

	@Test
	void 긴_질문은_잘라서_말줄임표를_붙인다() {
		String title = ConversationTitles.from("가".repeat(ConversationTitles.MAX_LENGTH + 1));

		assertThat(title).isEqualTo("가".repeat(ConversationTitles.MAX_LENGTH - 1) + "…");
	}

	@Test
	void 길이는_이모지도_한_글자로_세고_중간에서_자르지_않는다() {
		String title = ConversationTitles.from("🏠".repeat(ConversationTitles.MAX_LENGTH + 5));

		assertThat(title).isEqualTo("🏠".repeat(ConversationTitles.MAX_LENGTH - 1) + "…");
		assertThat(title.codePointCount(0, title.length())).isEqualTo(ConversationTitles.MAX_LENGTH);
	}

	@Test
	void 자른_자리의_공백은_남기지_않는다() {
		String question = "가".repeat(ConversationTitles.MAX_LENGTH - 2) + " 나다라마";

		assertThat(ConversationTitles.from(question)).isEqualTo("가".repeat(ConversationTitles.MAX_LENGTH - 2) + "…");
	}

}
