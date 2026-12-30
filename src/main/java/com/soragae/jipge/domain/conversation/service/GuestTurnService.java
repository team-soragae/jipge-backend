package com.soragae.jipge.domain.conversation.service;

import java.util.List;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.regex.Pattern;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import com.soragae.jipge.domain.conversation.dto.TurnAcceptRequest;
import com.soragae.jipge.domain.conversation.dto.TurnAcceptResponse;
import com.soragae.jipge.domain.conversation.dto.TurnAcceptResponse.Subject;
import com.soragae.jipge.domain.conversation.dto.TurnCompleteRequest;
import com.soragae.jipge.domain.conversation.dto.TurnCompleteResponse;
import com.soragae.jipge.domain.conversation.dto.TurnFailRequest;
import com.soragae.jipge.domain.conversation.entity.Turn;
import com.soragae.jipge.domain.conversation.service.TurnProcessor.AcceptedTurn;
import com.soragae.jipge.domain.conversation.store.GuestConversationRecords;
import com.soragae.jipge.domain.conversation.store.GuestConversationStore;
import com.soragae.jipge.domain.guest.GuestErrorCode;
import com.soragae.jipge.domain.guest.GuestQuota;
import com.soragae.jipge.domain.guest.GuestSessionService;
import com.soragae.jipge.global.exception.BusinessException;
import com.soragae.jipge.global.exception.CommonErrorCode;

/**
 * 비회원의 턴 접수·완료·실패 보고를 처리한다. 턴 규칙은 회원과 같고({@link TurnProcessor}) 저장소와 질문 수 제한만 다르다.
 *
 * <p>Valkey에는 행 잠금이 없으므로 읽은 대화가 저장할 때까지 바뀌지 않았는지 확인하고, 바뀌었으면 처음부터 다시 처리한다.
 */
@Service
public class GuestTurnService {

	/** 같은 대화를 동시에 바꾸는 요청은 접수와 보고 정도라 한두 번이면 끝난다. */
	private static final int MAX_ATTEMPTS = 10;

	private static final Pattern IP_FORMAT = Pattern.compile("[0-9A-Fa-f:.]{2,45}");

	private static final Logger log = LoggerFactory.getLogger(GuestTurnService.class);

	private final GuestSessionService guestSessionService;

	private final GuestConversationStore store;

	private final GuestQuota guestQuota;

	private final TurnProcessor turnProcessor;

	public GuestTurnService(GuestSessionService guestSessionService, GuestConversationStore store,
			GuestQuota guestQuota, TurnProcessor turnProcessor) {
		this.guestSessionService = guestSessionService;
		this.store = store;
		this.guestQuota = guestQuota;
		this.turnProcessor = turnProcessor;
	}

	/**
	 * 비회원의 턴을 접수한다. 재전송, 동시 실행, 조건 버전 규칙은 회원과 같다({@link TurnService#accept}).
	 *
	 * <p>접수한 턴은 세션과 IP에 1회씩 세고, 실패하거나 중단되면 돌려준다.
	 *
	 * @param clientIp FastAPI가 전달한 사용자 IP. 없으면 IP 상한을 적용할 수 없으므로 접수하지 않는다.
	 * @throws BusinessException {@link GuestErrorCode#GUEST_EXPIRED}: 세션 만료. {@link CommonErrorCode#NOT_FOUND}: 없거나 이
	 *         비회원의 대화가 아님. {@link GuestErrorCode#QUOTA_EXCEEDED}: 세션 또는 IP의 질문 상한 초과.
	 *         {@link CommonErrorCode#VALIDATION_FAILED}: 사용자 IP 없음·형식 오류, {@code input} 형식 오류.
	 */
	public TurnAcceptResponse accept(String guestId, @Nullable String clientIp, String conversationId,
			TurnAcceptRequest request) {
		if (clientIp == null || !IP_FORMAT.matcher(clientIp.strip()).matches()) {
			log.error("Guest turn rejected: client IP is missing or invalid, headerPresent={}", clientIp != null);
			throw new BusinessException(CommonErrorCode.VALIDATION_FAILED);
		}
		this.guestSessionService.require(guestId);
		return retryOnConflict(() -> this.store.find(guestId, conversationId), (records) -> {
			AcceptedTurn accepted = this.turnProcessor.accept(records, Subject.guest(guestId), null, request);
			boolean saved = accepted.replayed() || this.store.save(records,
					this.guestQuota.consume(accepted.turn().getId(), clientIp, accepted.turn().getStartedAt(),
							accepted.interrupted().stream().map(Turn::getId).toList()));
			if (!saved) {
				return Optional.empty();
			}
			if (!accepted.replayed()) {
				log.info("Guest turn accepted: turnId={}, conversationId={}, inputType={}", accepted.turn().getId(),
						conversationId, accepted.turn().getInputType());
			}
			return Optional.of(accepted.response());
		});
	}

	/** 비회원의 턴 완료 보고를 저장한다. 규칙은 {@link TurnService#complete}와 같다. */
	TurnCompleteResponse complete(String turnId, TurnCompleteRequest request) {
		return retryOnConflict(() -> this.store.findByTurnId(turnId), (records) -> {
			Turn turn = requireTurn(records, turnId);
			boolean running = turn.isRunning();
			TurnCompleteResponse response = this.turnProcessor.complete(records, turn, request);
			boolean saved = !running || this.store.save(records, this.guestQuota.none());
			return saved ? Optional.of(response) : Optional.empty();
		});
	}

	/** 비회원의 턴 실패 보고를 저장하고 질문 수를 돌려준다. 규칙은 {@link TurnService#fail}과 같다. */
	void fail(String turnId, TurnFailRequest request) {
		retryOnConflict(() -> this.store.findByTurnId(turnId), (records) -> {
			boolean failed = this.turnProcessor.fail(records, requireTurn(records, turnId), request);
			boolean saved = !failed || this.store.save(records, this.guestQuota.refund(List.of(turnId)));
			return saved ? Optional.of(turnId) : Optional.empty();
		});
	}

	private static Turn requireTurn(GuestConversationRecords records, String turnId) {
		return records.findTurn(turnId).orElseThrow(() -> new BusinessException(CommonErrorCode.NOT_FOUND));
	}

	/** @param action 저장했으면 응답, 다른 요청이 먼저 저장했으면 빈 값을 돌려주는 처리 */
	private static <T> T retryOnConflict(Supplier<Optional<GuestConversationRecords>> reader,
			Function<GuestConversationRecords, Optional<T>> action) {
		for (int attempt = 0; attempt < MAX_ATTEMPTS; attempt++) {
			GuestConversationRecords records = reader.get()
				.orElseThrow(() -> new BusinessException(CommonErrorCode.NOT_FOUND));
			Optional<T> response = action.apply(records);
			if (response.isPresent()) {
				return response.get();
			}
		}
		log.warn("Guest conversation kept changing: attempts={}", MAX_ATTEMPTS);
		throw new BusinessException(CommonErrorCode.UPSTREAM_UNAVAILABLE);
	}

}
