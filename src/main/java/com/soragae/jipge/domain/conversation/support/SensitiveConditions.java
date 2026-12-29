package com.soragae.jipge.domain.conversation.support;

import java.util.List;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * 대화 조건에서 소득·자산으로 다루는 묶음(상태 설계서 2절의 {@code conditions.income.*}, {@code conditions.asset.*},
 * {@code conditions.originHousehold.*}).
 */
public final class SensitiveConditions {

	static final List<String> KEYS = List.of("income", "asset", "originHousehold");

	private SensitiveConditions() {
	}

	/**
	 * 카드 제출값에서 소득·자산만 뺀 사본을 만든다. {@code input}은 바꾸지 않는다.
	 *
	 * <p>묶음이 놓이는 자리가 입력마다 달라({@code conditions}, {@code payload}, {@code payload.whatIf}) 위치와 관계없이
	 * 이름으로 찾아 뺀다.
	 */
	public static JsonNode removeFrom(JsonNode input) {
		JsonNode copy = input.deepCopy();
		removeAll(copy);
		return copy;
	}

	private static void removeAll(JsonNode node) {
		if (node instanceof ObjectNode object) {
			object.remove(KEYS);
		}
		node.forEach(SensitiveConditions::removeAll);
	}

}
