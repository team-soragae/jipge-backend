package com.soragae.jipge.domain.auth.token;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.redis.test.autoconfigure.DataRedisTest;
import org.springframework.data.redis.core.StringRedisTemplate;

import com.soragae.jipge.domain.auth.token.RefreshTokenStore.RefreshTokenUse;

/**
 * Valkey 저장소({@link ValkeyRefreshTokenStore}, {@link ValkeyTokenBlocklist})를 실제 Valkey로 검증한다(Valkey 실행 필요).
 *
 * <p>회전 스크립트(Lua)와 만료 시간은 Valkey에서만 확인할 수 있다. 테스트마다 무작위 해시·ID를 쓰고 끝나면 지운다.
 */
@DataRedisTest
class ValkeyTokenStoreTest {

	private static final Instant NOW = Instant.parse("2026-12-16T03:00:00Z");

	@Autowired
	private StringRedisTemplate redisTemplate;

	private final List<String> createdKeys = new ArrayList<>();

	@AfterEach
	void deleteKeys() {
		redisTemplate.delete(createdKeys);
	}

	@Test
	void 리프레시_토큰을_해시_키로_만료_시간과_함께_저장한다() {
		// given
		String hash = newHash();

		// when
		refreshStore().save(hash, 7L, Duration.ofDays(14));

		// then
		assertThat(redisTemplate.opsForValue().get("auth:refresh:" + hash)).isEqualTo("7");
		assertThat(redisTemplate.getExpire("auth:refresh:" + hash)).isBetween(Duration.ofDays(14).toSeconds() - 5,
				Duration.ofDays(14).toSeconds());
	}

	@Test
	void 리프레시_토큰을_쓰면_지우고_유예_시간_동안만_한_번_더_받아_준다() {
		// given
		String hash = newHash();
		refreshStore().save(hash, 7L, Duration.ofDays(14));

		// when
		RefreshTokenUse first = refreshStore().consume(hash, Duration.ofSeconds(10)).orElseThrow();
		RefreshTokenUse second = refreshStore().consume(hash, Duration.ofSeconds(10)).orElseThrow();

		// then
		assertThat(first).isEqualTo(new RefreshTokenUse(7L, false));
		assertThat(second).isEqualTo(new RefreshTokenUse(7L, true));
		assertThat(redisTemplate.hasKey("auth:refresh:" + hash)).isFalse();
		assertThat(redisTemplate.getExpire("auth:refresh-grace:" + hash)).isBetween(1L, 10L);
	}

	@Test
	void 유예_시간이_없으면_이미_쓴_토큰은_거부한다() {
		// given
		String hash = newHash();
		refreshStore().save(hash, 7L, Duration.ofDays(14));
		refreshStore().consume(hash, Duration.ZERO);

		// when, then
		assertThat(refreshStore().consume(hash, Duration.ZERO)).isEmpty();
		assertThat(refreshStore().consume(newHash(), Duration.ofSeconds(10))).isEmpty();
	}

	@Test
	void 폐기한_리프레시_토큰은_유예_시간_기록까지_지운다() {
		// given
		String hash = newHash();
		refreshStore().save(hash, 7L, Duration.ofDays(14));
		refreshStore().consume(hash, Duration.ofSeconds(10));

		// when
		refreshStore().delete(hash);

		// then
		assertThat(refreshStore().consume(hash, Duration.ofSeconds(10))).isEmpty();
	}

	@Test
	void 차단한_토큰은_남은_유효_시간_동안만_보관한다() {
		// given
		String tokenId = newTokenId();

		// when
		blocklist().block(tokenId, NOW.plus(Duration.ofMinutes(30)));

		// then
		assertThat(blocklist().isBlocked(tokenId)).isTrue();
		assertThat(redisTemplate.getExpire("auth:blocklist:" + tokenId)).isBetween(Duration.ofMinutes(30).toSeconds() - 5,
				Duration.ofMinutes(30).toSeconds());
	}

	@Test
	void 이미_만료된_토큰은_차단_목록에_저장하지_않는다() {
		// given
		String tokenId = newTokenId();

		// when
		blocklist().block(tokenId, NOW);

		// then
		assertThat(blocklist().isBlocked(tokenId)).isFalse();
	}

	private ValkeyRefreshTokenStore refreshStore() {
		return new ValkeyRefreshTokenStore(redisTemplate);
	}

	private ValkeyTokenBlocklist blocklist() {
		return new ValkeyTokenBlocklist(redisTemplate, Clock.fixed(NOW, ZoneOffset.UTC));
	}

	private String newHash() {
		String hash = "test-" + UUID.randomUUID();
		createdKeys.add("auth:refresh:" + hash);
		createdKeys.add("auth:refresh-grace:" + hash);
		return hash;
	}

	private String newTokenId() {
		String tokenId = "test-" + UUID.randomUUID();
		createdKeys.add("auth:blocklist:" + tokenId);
		return tokenId;
	}

}
