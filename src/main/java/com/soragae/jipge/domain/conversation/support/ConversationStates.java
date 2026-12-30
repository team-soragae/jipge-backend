package com.soragae.jipge.domain.conversation.support;

import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import org.jspecify.annotations.Nullable;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * 대화 상태({@code conversations.state})의 초기값과 검사 규칙(상태 설계서 3절).
 *
 * <p>Spring은 형식(JSON 객체), 최상위 키, 크기만 검사한다. 안쪽 필드와 타입은 FastAPI가 책임진다.
 */
public final class ConversationStates {

	/** {@code state}의 크기 상한(32KB). */
	public static final int MAX_BYTES = 32 * 1024;

	static final String CONDITIONS_KEY = "conditions";

	private static final String SHOWN_RESULTS_KEY = "shownResults";

	private static final Set<String> ALLOWED_KEYS = Set.of(CONDITIONS_KEY, SHOWN_RESULTS_KEY, "pendingQuestion",
			"summary", "profileSaveAsked");

	private ConversationStates() {
	}

	/**
	 * 새 대화의 상태를 만든다. 최상위 키 5개를 모두 채운다.
	 *
	 * @param conditions 초기 조건. 주거 프로필이 없으면 빈 객체다.
	 */
	public static ObjectNode initial(ObjectNode conditions) {
		ObjectNode state = JsonNodeFactory.instance.objectNode();
		state.set(CONDITIONS_KEY, conditions);
		state.putArray(SHOWN_RESULTS_KEY);
		state.putNull("pendingQuestion");
		state.putNull("summary");
		state.putArray("profileSaveAsked");
		return state;
	}

	/**
	 * 완료 보고의 대화 상태를 검사한다.
	 *
	 * @param state 보고된 대화 상태
	 * @param json {@code state}를 저장할 JSON 문자열. 크기를 이 문자열의 UTF-8 바이트 수로 잰다.
	 * @return 문제가 없으면 {@code null}, 있으면 사유(로그용, 사용자 입력 값은 담지 않는다)
	 */
	public static @Nullable String findViolation(JsonNode state, String json) {
		if (!state.isObject()) {
			return "state must be a JSON object";
		}
		for (Map.Entry<String, JsonNode> property : state.properties()) {
			if (!ALLOWED_KEYS.contains(property.getKey())) {
				return "state has an unknown top-level key";
			}
		}
		if (json.getBytes(StandardCharsets.UTF_8).length > MAX_BYTES) {
			return "state exceeds " + MAX_BYTES + " bytes";
		}
		return null;
	}

	/**
	 * 현재 유효한 결과 카드 목록({@code shownResults})에 카드를 더한 상태를 만든다. {@code state}는 바꾸지 않는다.
	 *
	 * <p>이미 있는 카드({@code componentId})는 다시 넣지 않는다. 목록이 없으면 새로 만들고, 배열이 아니면 안쪽 형식을
	 * FastAPI가 책임지므로 건드리지 않는다.
	 */
	public static JsonNode withShownResults(JsonNode state, List<ShownResult> shownResults) {
		JsonNode current = state.get(SHOWN_RESULTS_KEY);
		if (shownResults.isEmpty() || !state.isObject()
				|| (current != null && !current.isNull() && !current.isArray())) {
			return state;
		}
		ObjectNode merged = (ObjectNode) state.deepCopy();
		ArrayNode array = (current != null && current.isArray()) ? (ArrayNode) merged.get(SHOWN_RESULTS_KEY)
				: merged.putArray(SHOWN_RESULTS_KEY);
		Set<String> componentIds = new HashSet<>();
		array.forEach((shown) -> componentIds.add(shown.path("componentId").asString("")));
		for (ShownResult shown : shownResults) {
			if (componentIds.add(shown.componentId())) {
				array.addObject()
					.put("componentId", shown.componentId())
					.put("resultId", shown.resultId())
					.put("type", shown.type())
					.put("stateVersion", shown.stateVersion());
			}
		}
		return merged;
	}

	/**
	 * {@code shownResults} 한 항목(상태 설계서 3.1절).
	 *
	 * @param stateVersion 카드가 딸린 AI 메시지를 만든 턴의 조건 버전
	 */
	public record ShownResult(String componentId, @Nullable String resultId, String type, int stateVersion) {

	}

	/** 조건({@code conditions})이 실제로 바뀌었는지 비교한다. 키가 없는 것과 {@code null}은 같은 것으로 본다. */
	public static boolean conditionsChanged(JsonNode before, JsonNode after) {
		return !Objects.equals(conditionsOf(before), conditionsOf(after));
	}

	private static @Nullable JsonNode conditionsOf(JsonNode state) {
		JsonNode conditions = state.get(CONDITIONS_KEY);
		return (conditions == null || conditions.isNull()) ? null : conditions;
	}

}
