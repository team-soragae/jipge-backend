package com.soragae.jipge.domain.auth.token;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;

import org.junit.jupiter.api.Test;
import org.springframework.data.redis.RedisConnectionFailureException;

/**
 * {@link DeviceSessionService}가 세션을 회원별 목록에 먼저 넣고 만드는지, 목록 정리·사용 기록 실패는 로그인과 재발급을
 * 막지 않는지 검증한다.
 */
class DeviceSessionServiceTest {

	private static final Instant NOW = Instant.parse("2026-12-17T03:00:00Z");

	private final DeviceSessionStore store = mock(DeviceSessionStore.class);

	private final DeviceSessionService service = new DeviceSessionService(store,
			new AuthProperties(new AuthProperties.Jwt(null, true, "jipge-backend", "jipge", Duration.ofMinutes(30)),
					new AuthProperties.Refresh(Duration.ofDays(14), Duration.ofSeconds(30), Duration.ofDays(30), 5),
					new AuthProperties.Cookie(true)),
			Clock.fixed(NOW, ZoneOffset.UTC));

	@Test
	void 회원별_목록에_넣지_못하면_세션을_만들지_않고_실패한다() {
		// given
		willThrow(new RedisConnectionFailureException("down")).given(store)
			.track(anyLong(), anyString(), any(), any());

		// when, then: 목록에 없는 세션은 탈퇴 때 지울 수 없으므로 만들지 않는다
		assertThatThrownBy(() -> service.start(7L)).isInstanceOf(RedisConnectionFailureException.class);
		verify(store, never()).create(anyString(), anyLong(), anyString(), any());
	}

	@Test
	void 상한_정리에_실패해도_로그인은_계속한다() {
		// given
		given(store.enforceLimit(anyLong(), anyInt())).willThrow(new RedisConnectionFailureException("down"));

		// when
		DeviceSessionService.RefreshToken token = service.start(7L);

		// then
		verify(store).create(any(), any(Long.class), any(), any());
		assertThat(token.value()).startsWith(token.sessionId() + ".");
		assertThat(token.expiresAt()).isEqualTo(NOW.plus(Duration.ofDays(14)));
	}

	@Test
	void 재발급하면_마지막_사용_시각을_갱신하고_갱신에_실패해도_재발급은_계속한다() {
		// given
		String token = "A".repeat(22) + "." + "B".repeat(43);
		given(store.rotate(anyString(), anyString(), anyString(), any(), any(), any()))
			.willReturn(new DeviceSessionStore.Rotation(DeviceSessionStore.Outcome.ROTATED, 7L, Duration.ofDays(14)));
		willThrow(new RedisConnectionFailureException("down")).given(store)
			.track(anyLong(), anyString(), any(), any());

		// when
		var rotated = service.rotate(token);

		// then: 상한 정리 순서용 기록이 실패해도 사용자는 새 토큰을 받는다
		verify(store).track(7L, "A".repeat(22), NOW, Duration.ofDays(30));
		assertThat(rotated).isPresent();
		assertThat(rotated.get().expiresAt()).isEqualTo(NOW.plus(Duration.ofDays(14)));
	}

}
