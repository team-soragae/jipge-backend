package com.soragae.jipge.domain.conversation.support;

import java.security.SecureRandom;

/**
 * ULID를 만든다. 대화({@code c_})·턴({@code t_})·메시지({@code msg_}) ID에 쓴다(테이블 정의서).
 *
 * <p>ULID는 26자의 Crockford Base32 문자열이다. 앞 10자는 밀리초 단위 시각, 뒤 16자는 난수라서 만든 순서대로 정렬되고
 * 추측하기 어렵다. 같은 밀리초 안의 순서는 보장하지 않으므로, 순서가 필요한 곳은 {@code seq} 컬럼으로 정렬한다.
 */
public final class Ulids {

	public static final String CONVERSATION_PREFIX = "c_";

	public static final String TURN_PREFIX = "t_";

	public static final String MESSAGE_PREFIX = "msg_";

	private static final char[] ALPHABET = "0123456789ABCDEFGHJKMNPQRSTVWXYZ".toCharArray();

	private static final int TIME_LENGTH = 10;

	private static final int RANDOM_LENGTH = 16;

	private static final SecureRandom RANDOM = new SecureRandom();

	private Ulids() {
	}

	/** 접두어를 붙인 새 ID를 만든다. 예: {@code c_01JEXAMPLE...} */
	public static String next(String prefix, long epochMillis) {
		char[] chars = new char[TIME_LENGTH + RANDOM_LENGTH];
		long time = epochMillis;
		for (int i = TIME_LENGTH - 1; i >= 0; i--) {
			chars[i] = ALPHABET[(int) (time & 31)];
			time >>>= 5;
		}
		for (int i = TIME_LENGTH; i < chars.length; i++) {
			chars[i] = ALPHABET[RANDOM.nextInt(ALPHABET.length)];
		}
		return prefix + new String(chars);
	}

}
