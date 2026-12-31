package com.soragae.jipge.domain.conversation.service;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.soragae.jipge.domain.conversation.dto.PinCreatedResponse;
import com.soragae.jipge.domain.conversation.dto.PinResponse;
import com.soragae.jipge.domain.conversation.entity.Pin;
import com.soragae.jipge.domain.conversation.entity.UiComponent;
import com.soragae.jipge.domain.conversation.repository.ConversationRepository;
import com.soragae.jipge.domain.conversation.repository.PinRepository;
import com.soragae.jipge.domain.conversation.repository.UiComponentRepository;
import com.soragae.jipge.global.exception.BusinessException;
import com.soragae.jipge.global.exception.CommonErrorCode;

import tools.jackson.databind.json.JsonMapper;

/**
 * 회원이 카드를 핀으로 고정·해제하고, 고정한 카드를 조회한다(REQ-009, REQ-017).
 */
@Service
public class PinService {

	private static final Logger log = LoggerFactory.getLogger(PinService.class);

	private final PinRepository pinRepository;

	private final UiComponentRepository uiComponentRepository;

	private final ConversationRepository conversationRepository;

	private final JsonMapper jsonMapper;

	private final Clock clock;

	public PinService(PinRepository pinRepository, UiComponentRepository uiComponentRepository,
			ConversationRepository conversationRepository, JsonMapper jsonMapper, Clock clock) {
		this.pinRepository = pinRepository;
		this.uiComponentRepository = uiComponentRepository;
		this.conversationRepository = conversationRepository;
		this.jsonMapper = jsonMapper;
		this.clock = clock;
	}

	/** 회원이 고정한 카드를 최근에 고정한 순으로 조회한다. 본인의 핀만 나온다(NFR-003). */
	@Transactional(readOnly = true)
	public List<PinResponse> list(long memberId) {
		List<Pin> pins = this.pinRepository.findByMemberIdOrderByPinnedAtDescIdDesc(memberId);
		Map<String, UiComponent> components = this.uiComponentRepository
			.findAllById(pins.stream().map(Pin::getComponentId).toList())
			.stream()
			.collect(Collectors.toMap(UiComponent::getId, Function.identity()));
		return pins.stream().map((pin) -> {
			// 카드가 지워지면 핀도 함께 지워지므로(ON DELETE CASCADE) 핀이 있으면 카드도 있다.
			UiComponent component = Objects.requireNonNull(components.get(pin.getComponentId()));
			return new PinResponse(Objects.requireNonNull(pin.getId()), component.getId(),
					component.getConversationId(), component.getType(), component.getSchemaVersion(),
					this.jsonMapper.readTree(component.getProps()), component.getFallbackText(), component.getStatus(),
					pin.getPinnedAt());
		}).toList();
	}

	/**
	 * 카드를 핀으로 고정한다. 본인 대화의 카드만 고정할 수 있다(정책정의서 권한표).
	 *
	 * <p>카드가 있는 대화 행을 잠가, 같은 카드를 동시에 고정하거나 그 대화가 삭제되는 요청과 순서가 섞이지 않게 한다.
	 * 이미 고정한 카드면 새로 만들지 않고 그 핀을 돌려준다({@code pins}는 회원과 카드의 조합이 고유하다).
	 *
	 * @throws BusinessException {@link CommonErrorCode#NOT_FOUND}: 없는 카드, 삭제된 대화의 카드.
	 *         {@link CommonErrorCode#FORBIDDEN_RESOURCE}: 다른 회원의 카드.
	 */
	@Transactional
	public PinCreatedResponse pin(long memberId, String componentId) {
		UiComponent component = this.uiComponentRepository.findById(componentId)
			.orElseThrow(() -> new BusinessException(CommonErrorCode.NOT_FOUND));
		ConversationService.requireOwned(
				this.conversationRepository.findByIdForUpdate(component.getConversationId()).orElse(null), memberId);
		Pin pin = this.pinRepository.findByMemberIdAndComponentId(memberId, componentId)
			.orElseGet(() -> this.pinRepository
				.save(new Pin(memberId, componentId, Instant.now(this.clock))));
		log.info("Card pinned: memberId={}, componentId={}", memberId, componentId);
		return new PinCreatedResponse(Objects.requireNonNull(pin.getId()));
	}

	/**
	 * 핀을 해제한다.
	 *
	 * @throws BusinessException {@link CommonErrorCode#NOT_FOUND}: 없는 핀.
	 *         {@link CommonErrorCode#FORBIDDEN_RESOURCE}: 다른 회원의 핀.
	 */
	@Transactional
	public void unpin(long memberId, long pinId) {
		Pin pin = this.pinRepository.findById(pinId)
			.orElseThrow(() -> new BusinessException(CommonErrorCode.NOT_FOUND));
		if (pin.getMemberId() != memberId) {
			throw new BusinessException(CommonErrorCode.FORBIDDEN_RESOURCE);
		}
		this.pinRepository.delete(pin);
		log.info("Card unpinned: memberId={}, componentId={}", memberId, pin.getComponentId());
	}

}
