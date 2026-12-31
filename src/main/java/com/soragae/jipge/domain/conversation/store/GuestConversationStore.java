package com.soragae.jipge.domain.conversation.store;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import org.jspecify.annotations.Nullable;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;

import com.soragae.jipge.domain.conversation.entity.AnalysisResult;
import com.soragae.jipge.domain.conversation.entity.Turn;
import com.soragae.jipge.domain.guest.GuestErrorCode;
import com.soragae.jipge.domain.guest.GuestQuota;
import com.soragae.jipge.domain.guest.GuestSessionService;
import com.soragae.jipge.global.exception.BusinessException;

/**
 * 비회원의 대화와 결과를 Valkey에 저장한다(상태 설계서 8절).
 *
 * <pre>
 * guest:{비회원 ID}:conv:{대화 ID} (해시)
 *   data      대화와 턴·메시지·카드 전체({@link GuestConversation}, JSON)
 *   version   저장할 때마다 1씩 오르는 번호
 * guest:{비회원 ID}:res:{결과 ID} (JSON) → 결과
 * guest:turn:{턴 ID} (문자열) → {비회원 ID}:{대화 ID}. 완료·실패 보고에는 턴 ID만 있어 대화를 찾는 데 쓴다.
 * </pre>
 *
 * <p>모든 키는 비회원 세션과 같은 시각에 만료된다. 키에 비회원 ID가 들어 있어 다른 비회원의 대화와 결과는 찾을 수 없다.
 *
 * <p>대화를 바꿀 때는 읽은 뒤 {@code version}이 그대로일 때만 저장하고, 바뀌었으면 호출하는 쪽이 다시 읽어 처리한다.
 * 저장과 질문 수 변경은 스크립트 하나로 처리해 한쪽만 반영되지 않는다. 스크립트가 키 여러 개를 다루므로 Valkey를 클러스터로
 * 바꾸면 이 구조도 바꿔야 한다(지금은 한 대다).
 */
@Component
public class GuestConversationStore {

	private static final String TURN_KEY_PREFIX = GuestSessionService.KEY_PREFIX + "turn:";

	/** KEYS: 세션, 새 대화. ARGV: 대화 JSON. 세션이 없으면 저장하지 않고 0을 돌려준다. */
	private static final RedisScript<Long> CREATE_SCRIPT = RedisScript.of("""
			local expiresAt = redis.call('PEXPIRETIME', KEYS[1])
			if expiresAt < 0 then
			  return 0
			end
			redis.call('HSET', KEYS[2], 'data', ARGV[1], 'version', 1)
			redis.call('PEXPIREAT', KEYS[2], string.format('%.0f', expiresAt))
			return 1
			""", Long.class);

	/**
	 * 대화, 새 결과, 질문 수를 함께 저장한다.
	 *
	 * <pre>
	 * KEYS: 세션, 대화, 새 턴의 조회 키, 새 결과들
	 * ARGV: 읽었을 때의 version, 대화 JSON, 대화 ID, 질문 수 변경(JSON), 새 턴의 조회 값, 새 결과 JSON들
	 * </pre>
	 *
	 * <p>상한을 넘으면 아무것도 바꾸지 않는다. 중단된 턴은 돌려준 것으로 치고 상한을 확인한다. 그러지 않으면 상한을 다 쓴
	 * 비회원의 접수가 거부되면서 중단 처리도 취소되어 계속 막힌다.
	 */
	private static final RedisScript<String> SAVE_SCRIPT = RedisScript.of("""
			local expiresAt = redis.call('PEXPIRETIME', KEYS[1])
			if expiresAt < 0 then
			  return 'EXPIRED'
			end
			local expires = string.format('%.0f', expiresAt)
			if redis.call('HGET', KEYS[2], 'version') ~= ARGV[1] then
			  return 'CHANGED'
			end
			local quota = cjson.decode(ARGV[4])
			local questions = tonumber(redis.call('HGET', KEYS[1], 'questions'))
			local refunds = {}
			local sameCounter = 0
			for _, turnId in ipairs(quota.refunds) do
			  local counter = redis.call('HGET', KEYS[1], 'ip:' .. turnId)
			  if counter then
			    questions = math.max(0, questions - 1)
			    table.insert(refunds, {turnId, counter})
			    if counter == quota.ipCounter then
			      sameCounter = sameCounter + 1
			    end
			  end
			end
			if quota.turnId then
			  if questions >= quota.sessionLimit then
			    return 'SESSION_LIMIT:' .. expires
			  end
			  if tonumber(redis.call('GET', quota.ipCounter) or '0') - sameCounter >= quota.ipLimit then
			    return 'IP_LIMIT:' .. string.format('%.0f', quota.ipResetAt)
			  end
			end
			for _, refund in ipairs(refunds) do
			  redis.call('HDEL', KEYS[1], 'ip:' .. refund[1])
			  if tonumber(redis.call('GET', refund[2]) or '0') > 0 then
			    redis.call('DECR', refund[2])
			  end
			end
			if quota.turnId then
			  questions = questions + 1
			  redis.call('INCR', quota.ipCounter)
			  redis.call('PEXPIREAT', quota.ipCounter, string.format('%.0f', quota.ipResetAt))
			  redis.call('HSET', KEYS[1], 'ip:' .. quota.turnId, quota.ipCounter, 'lastConversation', ARGV[3])
			  redis.call('SET', KEYS[3], ARGV[5], 'PXAT', expires)
			end
			redis.call('HSET', KEYS[1], 'questions', questions)
			redis.call('HSET', KEYS[2], 'data', ARGV[2])
			redis.call('HINCRBY', KEYS[2], 'version', 1)
			for i = 4, #KEYS do
			  redis.call('SET', KEYS[i], ARGV[i + 2], 'PXAT', expires)
			end
			return 'SAVED'
			""", String.class);

	/** KEYS: 세션, 결과들. ARGV: 결과 JSON들. 이미 있는 결과는 그대로 둔다(NFR-014). 세션이 없으면 0을 돌려준다. */
	private static final RedisScript<Long> SAVE_RESULTS_SCRIPT = RedisScript.of("""
			local expiresAt = redis.call('PEXPIRETIME', KEYS[1])
			if expiresAt < 0 then
			  return 0
			end
			for i = 2, #KEYS do
			  redis.call('SET', KEYS[i], ARGV[i - 1], 'NX', 'PXAT', string.format('%.0f', expiresAt))
			end
			return 1
			""", Long.class);

	private final StringRedisTemplate redisTemplate;

	private final GuestJson guestJson;

	GuestConversationStore(StringRedisTemplate redisTemplate, GuestJson guestJson) {
		this.redisTemplate = redisTemplate;
		this.guestJson = guestJson;
	}

	/**
	 * 새 대화를 저장한다.
	 *
	 * @throws BusinessException {@link GuestErrorCode#GUEST_EXPIRED}: 저장하는 사이 세션이 만료됨
	 */
	public void create(String guestId, GuestConversation created) {
		requireSaved(this.redisTemplate.execute(CREATE_SCRIPT,
				List.of(GuestSessionService.key(guestId), conversationKey(guestId, created.conversation().getId())),
				this.guestJson.write(created)));
	}

	/** 비회원의 대화를 읽는다. 없거나 다른 비회원의 대화면 빈 값이다. */
	public Optional<GuestConversationRecords> find(String guestId, String conversationId) {
		List<@Nullable Object> stored = this.redisTemplate.opsForHash()
			.multiGet(conversationKey(guestId, conversationId), List.of("version", "data"));
		if (!(stored.get(0) instanceof String version) || !(stored.get(1) instanceof String data)) {
			return Optional.empty();
		}
		return Optional.of(new GuestConversationRecords(guestId, Long.parseLong(version),
				this.guestJson.read(data, GuestConversation.class),
				(resultId) -> Boolean.TRUE.equals(this.redisTemplate.hasKey(resultKey(guestId, resultId)))));
	}

	/** 턴이 속한 비회원 대화를 읽는다. 비회원의 턴이 아니거나 만료되었으면 빈 값이다. */
	public Optional<GuestConversationRecords> findByTurnId(String turnId) {
		String owner = this.redisTemplate.opsForValue().get(TURN_KEY_PREFIX + turnId);
		if (owner == null) {
			return Optional.empty();
		}
		String[] parts = owner.split(":");
		return find(parts[0], parts[1]);
	}

	/**
	 * 바꾼 대화를 저장하고 질문 수를 반영한다.
	 *
	 * @return 저장했으면 {@code true}. 읽은 뒤 다른 요청이 먼저 저장했으면 아무것도 바꾸지 않고 {@code false}이며, 호출하는
	 *         쪽이 다시 읽어 처리한다.
	 * @throws BusinessException {@link GuestErrorCode#GUEST_EXPIRED}: 세션 만료.
	 *         {@link GuestErrorCode#QUOTA_EXCEEDED}: 세션 또는 IP의 질문 상한 초과.
	 */
	public boolean save(GuestConversationRecords records, GuestQuota.Change quota) {
		String guestId = records.guestId();
		String conversationId = records.conversation().getId();
		List<String> keys = new ArrayList<>(List.of(GuestSessionService.key(guestId),
				conversationKey(guestId, conversationId), TURN_KEY_PREFIX + quota.turnId()));
		List<String> args = new ArrayList<>(List.of(Long.toString(records.version()),
				this.guestJson.write(records.data()), conversationId, quota.toJson(), guestId + ":" + conversationId));
		for (AnalysisResult result : records.newResults()) {
			keys.add(resultKey(guestId, result.getId()));
			args.add(this.guestJson.write(result));
		}
		String outcome = this.redisTemplate.execute(SAVE_SCRIPT, keys, args.toArray());
		return switch (outcome) {
			case "SAVED" -> true;
			case "CHANGED" -> false;
			case "EXPIRED" -> throw new BusinessException(GuestErrorCode.GUEST_EXPIRED);
			case null -> throw new IllegalStateException("Guest conversation save returned nothing");
			default -> throw quota.exceeded(Long.parseLong(outcome.substring(outcome.indexOf(':') + 1)));
		};
	}

	/**
	 * 대화 없이 실행한 결과를 저장한다. 같은 ID의 결과가 이미 있으면 그대로 둔다.
	 *
	 * @throws BusinessException {@link GuestErrorCode#GUEST_EXPIRED}: 세션 만료
	 */
	public void saveResults(String guestId, List<AnalysisResult> results) {
		List<String> keys = new ArrayList<>(List.of(GuestSessionService.key(guestId)));
		results.forEach((result) -> keys.add(resultKey(guestId, result.getId())));
		requireSaved(this.redisTemplate.execute(SAVE_RESULTS_SCRIPT, keys,
				results.stream().map(this.guestJson::write).toArray()));
	}

	/** 비회원의 결과를 읽는다. 없거나 다른 비회원의 결과면 빈 값이다. */
	public Optional<AnalysisResult> findResult(String guestId, String resultId) {
		return Optional.ofNullable(this.redisTemplate.opsForValue().get(resultKey(guestId, resultId)))
			.map((json) -> this.guestJson.read(json, AnalysisResult.class));
	}

	/**
	 * 로그인할 때 회원 계정으로 옮길 대화를 고른다(D-16의 "현재 대화"). 로그인을 누를 때 보고 있던 대화이며, 알 수 없거나
	 * 질문한 적이 없는 대화면 마지막으로 질문한 대화다. 둘 다 없으면 빈 값이다.
	 *
	 * @param viewedId 보고 있던 대화 ID. 다른 비회원이나 회원의 대화 ID여도 찾지 못할 뿐 안전하다.
	 */
	public Optional<GuestConversationRecords> findConversationToMove(String guestId, @Nullable String viewedId) {
		if (viewedId != null) {
			Optional<GuestConversationRecords> viewed = find(guestId, viewedId)
				.filter((records) -> !records.data().turns().isEmpty());
			if (viewed.isPresent()) {
				return viewed;
			}
		}
		Object conversationId = this.redisTemplate.opsForHash()
			.get(GuestSessionService.key(guestId), "lastConversation");
		return (conversationId == null) ? Optional.empty() : find(guestId, conversationId.toString());
	}

	/** 회원 계정으로 옮긴 대화와 결과를 지운다. 세션과 질문 수, 옮기지 않은 대화는 만료될 때까지 남는다. */
	public void deleteMoved(GuestConversationRecords moved) {
		String guestId = moved.guestId();
		GuestConversation data = moved.data();
		List<String> keys = new ArrayList<>(List.of(conversationKey(guestId, data.conversation().getId())));
		data.resultIds().forEach((id) -> keys.add(resultKey(guestId, id)));
		data.turns().stream().map(Turn::getId).forEach((id) -> keys.add(TURN_KEY_PREFIX + id));
		this.redisTemplate.delete(keys);
	}

	private static void requireSaved(@Nullable Long saved) {
		if (saved == null || saved == 0) {
			throw new BusinessException(GuestErrorCode.GUEST_EXPIRED);
		}
	}

	private static String conversationKey(String guestId, String conversationId) {
		return GuestSessionService.key(guestId) + ":conv:" + conversationId;
	}

	private static String resultKey(String guestId, String resultId) {
		return GuestSessionService.key(guestId) + ":res:" + resultId;
	}

}
