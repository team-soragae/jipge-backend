package com.soragae.jipge.domain.conversation.service;

import java.time.Clock;
import java.time.Instant;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import com.soragae.jipge.domain.conversation.repository.ConversationRepository;
import com.soragae.jipge.domain.conversation.support.ConversationProperties;

/**
 * 삭제한 지 보관 기간이 지난 대화의 행을 지운다(테이블 정의서 7절 {@code deleted_at}).
 *
 * <p>대화에 딸린 턴·메시지·카드·핀·대화에서 만든 결과는 DB가 함께 지운다(ON DELETE CASCADE). 위험분석 이력은 대화와
 * 연결하지 않고 저장하므로 남는다(OCR 위험분석 설계서).
 */
@Service
public class ConversationPurgeService {

	private static final Logger log = LoggerFactory.getLogger(ConversationPurgeService.class);

	private final ConversationRepository conversationRepository;

	private final ConversationProperties properties;

	private final Clock clock;

	public ConversationPurgeService(ConversationRepository conversationRepository, ConversationProperties properties,
			Clock clock) {
		this.conversationRepository = conversationRepository;
		this.properties = properties;
		this.clock = clock;
	}

	/**
	 * 기한이 지난 대화를 지운다. 서버가 켜지고 한 주기가 지난 뒤부터 주기마다 실행한다.
	 *
	 * <p>대화마다 따로 커밋한다. 다른 대화의 카드가 이 대화의 결과를 가리키면 DB가 삭제를 거부하는데, 그 대화만 남기고
	 * 나머지는 지우기 위해서다. 남은 대화는 다음 주기에 다시 시도한다.
	 *
	 * @return 지운 대화 수
	 */
	@Scheduled(initialDelayString = "${jipge.conversation.purge-interval}",
			fixedDelayString = "${jipge.conversation.purge-interval}")
	public int purgeExpired() {
		Instant cutoff = Instant.now(this.clock).minus(this.properties.deletedRetention());
		List<String> ids = this.conversationRepository.findIdsDeletedUntil(cutoff);
		int purged = 0;
		for (String id : ids) {
			try {
				purged += this.conversationRepository.purge(id, cutoff);
			}
			catch (DataIntegrityViolationException ex) {
				log.error("Conversation purge failed: conversationId={}", id, ex);
			}
		}
		if (!ids.isEmpty()) {
			log.info("Conversations purged: purged={}, found={}", purged, ids.size());
		}
		return purged;
	}

}
