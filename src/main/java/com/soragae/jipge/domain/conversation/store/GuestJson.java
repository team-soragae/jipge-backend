package com.soragae.jipge.domain.conversation.store;

import org.springframework.stereotype.Component;

import com.fasterxml.jackson.annotation.JsonAutoDetect.Visibility;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.soragae.jipge.domain.conversation.entity.AssignedIdEntity;

import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.PropertyNamingStrategies;
import tools.jackson.databind.json.JsonMapper;

/**
 * 비회원의 대화·결과를 DB 행과 같은 JSON으로 바꾼다. 엔티티의 필드를 그대로 쓰며 키는 컬럼처럼 snake_case다.
 *
 * <p>엔티티의 필드 이름을 바꾸면 이미 저장한 값을 읽지 못할 수 있다. 비회원 데이터는 24시간 뒤 사라지므로 변환하지 않는다.
 */
@Component
class GuestJson {

	private final JsonMapper jsonMapper = JsonMapper.builder()
		.propertyNamingStrategy(PropertyNamingStrategies.SNAKE_CASE)
		.changeDefaultVisibility((visibility) -> visibility.withFieldVisibility(Visibility.ANY)
			.withGetterVisibility(Visibility.NONE)
			.withIsGetterVisibility(Visibility.NONE)
			.withSetterVisibility(Visibility.NONE))
		.disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
		.addMixIn(AssignedIdEntity.class, AssignedIdMixIn.class)
		.build();

	String write(Object value) {
		return this.jsonMapper.writeValueAsString(value);
	}

	<T> T read(String json, Class<T> type) {
		return this.jsonMapper.readValue(json, type);
	}

	/** 새 행인지 표시하는 값은 컬럼이 아니므로 뺀다. */
	private abstract static class AssignedIdMixIn {

		@JsonIgnore
		private boolean isNew;

	}

}
