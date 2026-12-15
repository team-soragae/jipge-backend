package com.soragae.jipge.global.exception;

import org.springframework.http.HttpStatus;

/**
 * 오류 응답의 HTTP 상태, 코드, 사용자용 메시지를 정의하는 계약.
 *
 * <p>도메인 고유의 오류는 각 도메인 패키지에 enum을 만들어 이 인터페이스를 구현한다
 * (예: {@code domain/auth/exception/AuthErrorCode}). 그러면 {@code global}을 수정하지 않고 오류 코드를 추가할 수 있다.
 *
 * <ul>
 *   <li>{@link #code()}: UPPER_SNAKE_CASE, 서비스 전체에서 중복 금지. 프론트엔드가 이 값으로 분기하므로 배포 후 바꾸지 않는다.</li>
 *   <li>{@link #message()}: 사용자에게 그대로 보여 줄 문장. 내부 구현·개인정보를 넣지 않는다.</li>
 * </ul>
 */
public interface ErrorCode {

	HttpStatus status();

	String code();

	String message();

}
