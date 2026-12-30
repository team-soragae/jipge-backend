package com.soragae.jipge.domain.conversation.store;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

import com.soragae.jipge.domain.conversation.entity.Conversation;
import com.soragae.jipge.domain.conversation.entity.Message;
import com.soragae.jipge.domain.conversation.entity.Turn;
import com.soragae.jipge.domain.conversation.entity.UiComponent;

/**
 * Valkey에 두는 비회원 대화 하나와 딸린 데이터. DB 행과 같은 필드를 담는다(테이블 정의서 "테이블로 만들지 않는 것").
 * 목록은 모두 만든 순서로 담는다.
 *
 * @param conversation 대화. 회원 ID는 아직 없어 0이고, 회원 계정으로 옮길 때 채운다.
 * @param resultIds 이 대화에서 만들었거나 카드가 가리키는 결과 ID. 결과는 다른 키에 두므로 옮길 때 이 목록으로 찾는다.
 */
public record GuestConversation(Conversation conversation, List<Turn> turns, List<Message> messages,
		List<UiComponent> components, Set<String> resultIds) {

	/** 새 비회원 대화를 만든다. */
	public static GuestConversation create(Conversation conversation) {
		return new GuestConversation(conversation, new ArrayList<>(), new ArrayList<>(), new ArrayList<>(),
				new TreeSet<>());
	}

}
