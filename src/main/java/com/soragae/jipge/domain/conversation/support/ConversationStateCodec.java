package com.soragae.jipge.domain.conversation.support;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;

import org.springframework.stereotype.Component;

import com.soragae.jipge.global.crypto.SensitiveDataCipher;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;
import tools.jackson.databind.node.StringNode;

/**
 * 회원 대화 상태({@code conversations.state})를 DB에 저장할 형식으로 바꾸고 되돌린다(상태 설계서 2절 "소득·자산").
 *
 * <p>소득·자산이 들어 있는 조건 묶음을 통째로 암호화한다. 묶음 안의 필드는 FastAPI가 정하므로 필드별로 다루지 않는다.
 *
 * <pre>
 * 원래 값  {"conditions": {"budget": {...}, "income": {"householdMonthlyKrw": 2500000}}, ...}
 * 저장 값  {"conditions": {"budget": {...}, "income": "enc:AbC..."}, ...}
 * </pre>
 *
 * <p>API와 FastAPI에는 항상 되돌린 값을 준다. 암호문은 저장할 때마다 달라지므로 조건이 바뀌었는지도 되돌린 값으로
 * 비교해야 한다.
 */
@Component
public class ConversationStateCodec {

	/** 암호화하는 조건 묶음(상태 설계서 2절의 {@code conditions.income.*}, {@code conditions.asset.*}). */
	private static final List<String> SENSITIVE_CONDITIONS = List.of("income", "asset");

	private static final String PREFIX = "enc:";

	private final SensitiveDataCipher cipher;

	private final JsonMapper jsonMapper;

	public ConversationStateCodec(SensitiveDataCipher cipher, JsonMapper jsonMapper) {
		this.cipher = cipher;
		this.jsonMapper = jsonMapper;
	}

	/**
	 * 저장할 JSON 문자열을 만든다. {@code state}는 바꾸지 않는다.
	 *
	 * @param conversationId 대화 ID. 다른 대화에 옮겨 붙인 암호문이 복호화되지 않게 함께 인증한다.
	 */
	public String encode(String conversationId, JsonNode state) {
		JsonNode encoded = replaceSensitive(state, (key, value) -> {
			byte[] encrypted = this.cipher.encrypt(this.jsonMapper.writeValueAsBytes(value),
					context(conversationId, key));
			return StringNode.valueOf(PREFIX + Base64.getEncoder().encodeToString(encrypted));
		});
		return this.jsonMapper.writeValueAsString(encoded);
	}

	/** 저장한 JSON 문자열을 원래 상태로 되돌린다. 암호화 도입 전에 저장한 값은 그대로 읽고, 다음 저장 때 암호화한다. */
	public JsonNode decode(String conversationId, String storedState) {
		return replaceSensitive(this.jsonMapper.readTree(storedState), (key, value) -> {
			if (!value.isString() || !value.stringValue().startsWith(PREFIX)) {
				return value;
			}
			byte[] encrypted = Base64.getDecoder().decode(value.stringValue().substring(PREFIX.length()));
			return this.jsonMapper.readTree(this.cipher.decrypt(encrypted, context(conversationId, key)));
		});
	}

	private static JsonNode replaceSensitive(JsonNode state, Replacement replacement) {
		if (!(state.get(ConversationStates.CONDITIONS_KEY) instanceof ObjectNode)) {
			return state;
		}
		JsonNode copy = state.deepCopy();
		ObjectNode conditions = (ObjectNode) copy.get(ConversationStates.CONDITIONS_KEY);
		for (String key : SENSITIVE_CONDITIONS) {
			JsonNode value = conditions.get(key);
			if (value != null && !value.isNull()) {
				conditions.set(key, replacement.apply(key, value));
			}
		}
		return copy;
	}

	private static String context(String conversationId, String key) {
		return "conversations.state.conditions." + key + ":" + conversationId;
	}

	@FunctionalInterface
	private interface Replacement {

		JsonNode apply(String key, JsonNode value);

	}

}
