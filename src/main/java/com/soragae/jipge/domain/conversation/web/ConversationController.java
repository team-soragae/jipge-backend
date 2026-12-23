package com.soragae.jipge.domain.conversation.web;

import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.soragae.jipge.domain.auth.web.CurrentMember;
import com.soragae.jipge.domain.conversation.dto.ConversationCreatedResponse;
import com.soragae.jipge.domain.conversation.dto.MessagesResponse;
import com.soragae.jipge.domain.conversation.service.ConversationService;
import com.soragae.jipge.global.exception.BusinessException;
import com.soragae.jipge.global.exception.CommonErrorCode;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;

/**
 * 대화 API(API 명세 "대화·결과·핀"). 지금은 회원만 쓸 수 있고, 비회원 대화는 #12에서 추가한다.
 */
@Tag(name = "대화")
@RestController
@RequestMapping("/api/v1/conversations")
public class ConversationController {

	private final ConversationService conversationService;

	public ConversationController(ConversationService conversationService) {
		this.conversationService = conversationService;
	}

	@Operation(summary = "새 대화", description = "새 대화를 만든다. 주거 프로필이 있으면 초기 조건으로 채운다. "
			+ "질문은 FastAPI의 턴 API로 보낸다.")
	@ApiResponse(responseCode = "201", description = "대화 생성")
	@ApiResponse(responseCode = "401", description = "LOGIN_REQUIRED, SESSION_EXPIRED")
	@ApiResponse(responseCode = "403", description = "TERMS_REQUIRED: 약관 동의 전 회원")
	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	public ConversationCreatedResponse create(@Parameter(hidden = true) CurrentMember member) {
		return this.conversationService.create(member.requireActive().memberId());
	}

	@Operation(summary = "대화 기록",
			description = "메시지를 카드와 함께 조회한다. 최신 메시지부터 size개를 가져와 오래된 순으로 돌려준다. "
					+ "hasMore가 true면 첫 메시지의 seq를 before로 보내 이전 기록을 이어서 읽는다.")
	@ApiResponse(responseCode = "200", description = "대화 기록")
	@ApiResponse(responseCode = "401", description = "LOGIN_REQUIRED, SESSION_EXPIRED")
	@ApiResponse(responseCode = "403", description = "FORBIDDEN_RESOURCE: 다른 회원의 대화. TERMS_REQUIRED: 약관 동의 전 회원")
	@ApiResponse(responseCode = "404", description = "NOT_FOUND: 없거나 삭제된 대화")
	@ApiResponse(responseCode = "422", description = "VALIDATION_FAILED: before·size 범위 오류")
	@GetMapping("/{conversationId}/messages")
	public MessagesResponse messages(@Parameter(hidden = true) CurrentMember member,
			@PathVariable String conversationId,
			@Parameter(description = "이 순번보다 앞선 메시지만 조회") @RequestParam(required = false) @Nullable Integer before,
			@Parameter(description = "조회할 개수(1~100)") @RequestParam(
					defaultValue = "" + ConversationService.DEFAULT_PAGE_SIZE) int size) {
		if (size < 1 || size > ConversationService.MAX_PAGE_SIZE || (before != null && before < 1)) {
			throw new BusinessException(CommonErrorCode.VALIDATION_FAILED);
		}
		return this.conversationService.getMessages(member.requireActive().memberId(), conversationId, before, size);
	}

}
