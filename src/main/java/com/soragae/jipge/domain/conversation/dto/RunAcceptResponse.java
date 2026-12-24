package com.soragae.jipge.domain.conversation.dto;

/**
 * 실행 접수 응답.
 *
 * @param runToken 실행 완료 보고 때 {@code X-Run-Token} 헤더로 돌려받아 검사하는 실행 토큰
 * @param subject 접수한 사용자. 실행 완료 보고의 {@code subject}로 그대로 보낸다.
 */
public record RunAcceptResponse(String runToken, TurnAcceptResponse.Subject subject) {

}
