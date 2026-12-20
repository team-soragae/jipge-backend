package com.soragae.jipge.domain.conversation.dto;

import java.util.List;

/**
 * 실행 완료 보고 응답.
 *
 * @param resultIds 저장한 결과 ID. 요청의 {@code results[]}와 같은 순서다. 화면은 이 ID로 결과를 조회한다.
 */
public record RunCompleteResponse(List<String> resultIds) {

}
