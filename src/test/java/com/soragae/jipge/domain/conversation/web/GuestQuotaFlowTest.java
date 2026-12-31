package com.soragae.jipge.domain.conversation.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import com.soragae.jipge.global.crypto.IpHasher;

import jakarta.servlet.http.Cookie;
import tools.jackson.databind.json.JsonMapper;

/**
 * 비회원의 세션·IP 질문 상한을 실제 Valkey로 검증한다(jipge-infra DB·Valkey 필요). 상한은 세션 2회, IP 3회로 줄이고,
 * 보고가 없는 턴은 바로 중단 처리되게 한다.
 */
@SpringBootTest(properties = { "jipge.guest.enabled=true", "jipge.guest.question-limit=2", "jipge.guest.ip-daily-limit=3",
		"jipge.conversation.running-turn-timeout=1ms" })
@AutoConfigureMockMvc
class GuestQuotaFlowTest {

	private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private JsonMapper jsonMapper;

	@Autowired
	private StringRedisTemplate redisTemplate;

	@Autowired
	private IpHasher ipHasher;

	private GuestTestClient client;

	@BeforeEach
	void setUp() {
		client = new GuestTestClient(mockMvc, jsonMapper, redisTemplate);
	}

	@AfterEach
	void cleanUp() {
		client.cleanUp(ipHasher.hash(client.ip));
	}

	@Test
	void 세션_상한을_넘으면_새_대화를_만들어도_막고_세션_만료까지_남은_시간을_준다() throws Exception {
		Cookie guest = client.startSession();
		String first = client.createConversation(guest);
		client.complete(client.acceptedTurnId(guest, first, "cm-1"), "답변").andExpect(status().isOk());
		client.accept(guest, first, "cm-1").andExpect(status().isCreated());
		client.complete(client.acceptedTurnId(guest, first, "cm-2"), "답변").andExpect(status().isOk());
		assertThat(client.questionsUsed(guest)).isEqualTo(2);

		String second = client.createConversation(guest);
		long retryAfter = retryAfter(client.accept(guest, second, "cm-3")
			.andExpect(jsonPath("$.detail").value("비회원은 질문을 2회까지 할 수 있어요. 로그인 후 계속 이용해주세요.")));

		assertThat(retryAfter).isBetween(86_300L, 86_401L);
		assertThat(client.questionsUsed(guest)).isEqualTo(2);
		assertThat(ipUsed()).isEqualTo(2);
		client.getAs(guest, "/api/v1/conversations/{id}/messages", second)
			.andExpect(jsonPath("$.messages").isEmpty());
	}

	@Test
	void 쿠키를_지워도_같은_IP면_하루_상한을_넘을_수_없고_자정까지_남은_시간을_준다() throws Exception {
		for (int i = 0; i < 3; i++) {
			Cookie guest = client.startSession();
			client.accept(guest, client.createConversation(guest), "cm-1").andExpect(status().isCreated());
		}
		Cookie fresh = client.startSession();
		String conversationId = client.createConversation(fresh);

		long untilMidnight = Duration
			.between(ZonedDateTime.now(SEOUL), LocalDate.now(SEOUL).plusDays(1).atStartOfDay(SEOUL))
			.toSeconds();
		assertThat(retryAfter(client.accept(fresh, conversationId, "cm-1"))).isBetween(untilMidnight - 5,
				untilMidnight + 1);
		assertThat(client.questionsUsed(fresh)).isZero();

		// 다른 IP는 막히지 않는다
		String otherIp = client.ip.replace("::1", "::2");
		client.accept(fresh, conversationId, "cm-1", otherIp).andExpect(status().isCreated());
		redisTemplate.delete("quota:guest-ip:" + ipHasher.hash(otherIp) + ":" + LocalDate.now(SEOUL));
	}

	@Test
	void 답변에_실패하면_세션과_IP_횟수를_한_번만_돌려준다() throws Exception {
		Cookie guest = client.startSession();
		String conversationId = client.createConversation(guest);
		client.complete(client.acceptedTurnId(guest, conversationId, "cm-1"), "답변").andExpect(status().isOk());
		String failed = client.acceptedTurnId(guest, conversationId, "cm-2");
		assertThat(ipUsed()).isEqualTo(2);

		client.fail(failed).andExpect(status().isOk());
		client.fail(failed).andExpect(status().isOk());

		assertThat(client.questionsUsed(guest)).isEqualTo(1);
		assertThat(ipUsed()).isEqualTo(1);
		client.accept(guest, conversationId, "cm-3").andExpect(status().isCreated());
	}

	@Test
	void 보고_없이_중단된_질문을_돌려주므로_상한을_다_써도_막히지_않는다() throws Exception {
		Cookie guest = client.startSession();
		String conversationId = client.createConversation(guest);
		client.acceptedTurnId(guest, conversationId, "cm-1");

		// 이전 턴이 매번 중단 처리되어 돌아오므로 사용 수는 1에 머문다
		for (int i = 2; i <= 5; i++) {
			Thread.sleep(5);
			client.accept(guest, conversationId, "cm-" + i).andExpect(status().isCreated());
			assertThat(client.questionsUsed(guest)).isEqualTo(1);
			assertThat(ipUsed()).isEqualTo(1);
		}
	}

	@Test
	void 동시에_보내도_상한을_넘지_않는다() throws Exception {
		Cookie guest = client.startSession();
		List<String> conversations = new ArrayList<>();
		for (int i = 0; i < 12; i++) {
			conversations.add(client.createConversation(guest));
		}
		List<Future<Integer>> responses = new ArrayList<>();
		try (ExecutorService executor = Executors.newFixedThreadPool(12)) {
			for (String conversationId : conversations) {
				responses.add(executor.submit(
						() -> client.accept(guest, conversationId, "cm-1").andReturn().getResponse().getStatus()));
			}
		}

		List<Integer> statuses = new ArrayList<>();
		for (Future<Integer> response : responses) {
			statuses.add(response.get());
		}
		assertThat(statuses).containsOnly(201, 429);
		assertThat(statuses.stream().filter((status) -> status == 201)).hasSize(2);
		assertThat(client.questionsUsed(guest)).isEqualTo(2);
		assertThat(ipUsed()).isEqualTo(2);
	}

	@Test
	void 같은_요청을_동시에_보내도_턴은_하나다() throws Exception {
		Cookie guest = client.startSession();
		String conversationId = client.createConversation(guest);
		List<Future<String>> turnIds = new ArrayList<>();
		try (ExecutorService executor = Executors.newFixedThreadPool(8)) {
			for (int i = 0; i < 8; i++) {
				turnIds.add(executor.submit(() -> client.acceptedTurnId(guest, conversationId, "cm-1")));
			}
		}

		List<String> found = new ArrayList<>();
		for (Future<String> turnId : turnIds) {
			found.add(turnId.get());
		}
		assertThat(found.stream().distinct()).hasSize(1);
		assertThat(client.questionsUsed(guest)).isEqualTo(1);
	}

	private static long retryAfter(ResultActions actions) throws Exception {
		return Long.parseLong(Objects.requireNonNull(actions.andExpect(status().isTooManyRequests())
			.andExpect(jsonPath("$.code").value("QUOTA_EXCEEDED"))
			.andReturn()
			.getResponse()
			.getHeader(HttpHeaders.RETRY_AFTER)));
	}

	private int ipUsed() {
		String used = redisTemplate.opsForValue()
			.get("quota:guest-ip:" + ipHasher.hash(client.ip) + ":" + LocalDate.now(SEOUL));
		return (used == null) ? 0 : Integer.parseInt(used);
	}

}
