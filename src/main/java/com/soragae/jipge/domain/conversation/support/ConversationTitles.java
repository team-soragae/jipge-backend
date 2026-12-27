package com.soragae.jipge.domain.conversation.support;

/**
 * 대화 제목을 첫 질문으로 만든다(REQ-060).
 *
 * <p>[확인] 문서에는 "첫 질문 기반 자동 생성"만 있고 만드는 규칙이 없다. LLM을 쓰지 않고 질문 앞부분을 그대로 쓴다.
 * 줄바꿈과 연속 공백은 한 칸으로 줄이고, {@value #MAX_LENGTH}자를 넘으면 잘라 말줄임표를 붙인다. 길이는 대화 목록 한 줄에
 * 들어가는 정도로 정한 값이다.
 */
public final class ConversationTitles {

	/** 제목 최대 길이(코드 포인트 수, 말줄임표 포함). {@code conversations.title}은 {@code VARCHAR(100)}이다. */
	public static final int MAX_LENGTH = 30;

	private static final String ELLIPSIS = "…";

	private ConversationTitles() {
	}

	/**
	 * @param question 사용자의 첫 질문. 공백이 아닌 문자가 있어야 한다.
	 */
	public static String from(String question) {
		String oneLine = question.strip().replaceAll("\\s+", " ");
		if (oneLine.codePointCount(0, oneLine.length()) <= MAX_LENGTH) {
			return oneLine;
		}
		int end = oneLine.offsetByCodePoints(0, MAX_LENGTH - 1);
		return oneLine.substring(0, end).stripTrailing() + ELLIPSIS;
	}

}
