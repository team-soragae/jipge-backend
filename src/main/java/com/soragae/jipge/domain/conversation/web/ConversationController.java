package com.soragae.jipge.domain.conversation.web;

import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.soragae.jipge.domain.auth.web.CurrentGuest;
import com.soragae.jipge.domain.auth.web.CurrentMember;
import com.soragae.jipge.domain.auth.web.CurrentUser;
import com.soragae.jipge.domain.conversation.dto.ConversationCreatedResponse;
import com.soragae.jipge.domain.conversation.dto.ConversationDetailResponse;
import com.soragae.jipge.domain.conversation.dto.ConversationListResponse;
import com.soragae.jipge.domain.conversation.dto.MessagesResponse;
import com.soragae.jipge.domain.conversation.service.ConversationService;
import com.soragae.jipge.domain.conversation.service.GuestConversationService;
import com.soragae.jipge.global.exception.BusinessException;
import com.soragae.jipge.global.exception.CommonErrorCode;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;

/**
 * 대화 API(API 명세 "대화·결과·핀"). 목록과 삭제는 회원만, 나머지는 회원과 비회원이 쓴다.
 */
@Tag(name = "대화")
@RestController
@RequestMapping("/api/v1/conversations")
public class ConversationController {

	private final ConversationService conversationService;

	private final GuestConversationService guestConversationService;

	public ConversationController(ConversationService conversationService,
			GuestConversationService guestConversationService) {
		this.conversationService = conversationService;
		this.guestConversationService = guestConversationService;
	}

	@Operation(summary = "새 대화", description = "새 대화를 만든다. 회원은 주거 프로필이 있으면 초기 조건으로 채운다. "
			+ "질문은 FastAPI의 턴 API로 보낸다.")
	@ApiResponse(responseCode = "201", description = "대화 생성")
	@ApiResponse(responseCode = "401", description = "LOGIN_REQUIRED, SESSION_EXPIRED")
	@ApiResponse(responseCode = "403", description = "TERMS_REQUIRED: 약관 동의 전 회원")
	@ApiResponse(responseCode = "410", description = "GUEST_EXPIRED: 비회원 세션 만료")
	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	public ConversationCreatedResponse create(@Parameter(hidden = true) CurrentUser user) {
		return switch (user) {
			case CurrentMember member -> this.conversationService.create(member.requireActive().memberId());
			case CurrentGuest guest -> this.guestConversationService.create(guest.guestId());
		};
	}

	@Operation(summary = "대화 목록",
			description = "내 대화를 마지막 메시지가 최근인 순으로 조회한다. 제목은 첫 질문으로 만들며, 조건 입력 카드만 제출한 대화는 "
					+ "null이다. 아무것도 보내지 않은 대화는 나오지 않는다. "
					+ "nextCursor가 있으면 그 값을 cursor로 보내 다음 쪽을 읽는다.")
	@ApiResponse(responseCode = "200", description = "대화 목록")
	@ApiResponse(responseCode = "401", description = "LOGIN_REQUIRED, SESSION_EXPIRED")
	@ApiResponse(responseCode = "403", description = "TERMS_REQUIRED: 약관 동의 전 회원")
	@ApiResponse(responseCode = "422", description = "VALIDATION_FAILED: size 범위 오류, 잘못된 cursor")
	@GetMapping
	public ConversationListResponse list(@Parameter(hidden = true) CurrentMember member,
			@Parameter(description = "앞 쪽 응답의 nextCursor") @RequestParam(required = false) @Nullable String cursor,
			@Parameter(description = "조회할 개수(1~100)") @RequestParam(
					defaultValue = "" + ConversationService.DEFAULT_LIST_SIZE) int size) {
		if (size < 1 || size > ConversationService.MAX_PAGE_SIZE) {
			throw new BusinessException(CommonErrorCode.VALIDATION_FAILED);
		}
		return this.conversationService.list(member.requireActive().memberId(), cursor, size);
	}

	@Operation(summary = "대화 상세", description = "대화의 제목과 현재 조건(state), 조건 버전을 조회한다. 목록에서 고른 대화를 "
			+ "이어서 할 때 쓴다.")
	@ApiResponse(responseCode = "200", description = "대화 상세")
	@ApiResponse(responseCode = "401", description = "LOGIN_REQUIRED, SESSION_EXPIRED")
	@ApiResponse(responseCode = "403", description = "FORBIDDEN_RESOURCE: 다른 회원의 대화. TERMS_REQUIRED: 약관 동의 전 회원")
	@ApiResponse(responseCode = "404", description = "NOT_FOUND: 없거나 삭제된 대화")
	@ApiResponse(responseCode = "410", description = "GUEST_EXPIRED: 비회원 세션 만료")
	@GetMapping("/{conversationId}")
	public ConversationDetailResponse detail(@Parameter(hidden = true) CurrentUser user,
			@PathVariable String conversationId) {
		return switch (user) {
			case CurrentMember member ->
				this.conversationService.get(member.requireActive().memberId(), conversationId);
			case CurrentGuest guest -> this.guestConversationService.get(guest.guestId(), conversationId);
		};
	}

	@Operation(summary = "대화 삭제", description = "대화를 삭제한다. 그 대화의 카드를 고정한 핀도 함께 지운다.")
	@ApiResponse(responseCode = "204", description = "삭제 완료")
	@ApiResponse(responseCode = "401", description = "LOGIN_REQUIRED, SESSION_EXPIRED")
	@ApiResponse(responseCode = "403", description = "FORBIDDEN_RESOURCE: 다른 회원의 대화. TERMS_REQUIRED: 약관 동의 전 회원")
	@ApiResponse(responseCode = "404", description = "NOT_FOUND: 없거나 이미 삭제된 대화")
	@DeleteMapping("/{conversationId}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	public void delete(@Parameter(hidden = true) CurrentMember member, @PathVariable String conversationId) {
		this.conversationService.delete(member.requireActive().memberId(), conversationId);
	}

	@Operation(summary = "대화 기록",
			description = "메시지를 카드와 함께 조회한다. 최신 메시지부터 size개를 가져와 오래된 순으로 돌려준다. "
					+ "hasMore가 true면 첫 메시지의 seq를 before로 보내 이전 기록을 이어서 읽는다.")
	@ApiResponse(responseCode = "200", description = "대화 기록")
	@ApiResponse(responseCode = "401", description = "LOGIN_REQUIRED, SESSION_EXPIRED")
	@ApiResponse(responseCode = "403", description = "FORBIDDEN_RESOURCE: 다른 회원의 대화. TERMS_REQUIRED: 약관 동의 전 회원")
	@ApiResponse(responseCode = "404", description = "NOT_FOUND: 없거나 삭제된 대화")
	@ApiResponse(responseCode = "422", description = "VALIDATION_FAILED: before·size 범위 오류")
	@ApiResponse(responseCode = "410", description = "GUEST_EXPIRED: 비회원 세션 만료")
	@GetMapping("/{conversationId}/messages")
	public MessagesResponse messages(@Parameter(hidden = true) CurrentUser user,
			@PathVariable String conversationId,
			@Parameter(description = "이 순번보다 앞선 메시지만 조회") @RequestParam(required = false) @Nullable Integer before,
			@Parameter(description = "조회할 개수(1~100)") @RequestParam(
					defaultValue = "" + ConversationService.DEFAULT_PAGE_SIZE) int size) {
		if (size < 1 || size > ConversationService.MAX_PAGE_SIZE || (before != null && before < 1)) {
			throw new BusinessException(CommonErrorCode.VALIDATION_FAILED);
		}
		return switch (user) {
			case CurrentMember member ->
				this.conversationService.getMessages(member.requireActive().memberId(), conversationId, before, size);
			case CurrentGuest guest ->
				this.guestConversationService.getMessages(guest.guestId(), conversationId, before, size);
		};
	}

}
