package com.soragae.jipge.domain.member.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.given;

import java.time.Clock;
import java.time.Instant;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import com.soragae.jipge.domain.member.dto.LoginMember;
import com.soragae.jipge.domain.member.dto.SocialAccount;
import com.soragae.jipge.domain.member.entity.AuthProvider;
import com.soragae.jipge.domain.member.entity.MemberProfile;
import com.soragae.jipge.domain.member.entity.MemberStatus;
import com.soragae.jipge.domain.member.repository.MemberProfileRepository;
import com.soragae.jipge.global.config.JpaAuditingConfig;
import com.soragae.jipge.global.crypto.SensitiveDataConfig;

/**
 * {@link MemberRegistrationService}의 소셜 계정 조회·자동 가입을 실제 테이블에서 검증한다(jipge-infra DB 필요).
 * 각 테스트는 트랜잭션을 롤백하므로 DB에 데이터를 남기지 않는다.
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({ MemberRegistrationService.class, JpaAuditingConfig.class, SensitiveDataConfig.class })
class MemberRegistrationServiceTest {

	private static final String GOOGLE_SUB = "test-google-sub-2222";

	@MockitoBean
	private Clock clock;

	@Autowired
	private MemberRegistrationService memberRegistrationService;

	@Autowired
	private MemberProfileRepository memberProfileRepository;

	@Autowired
	private TestEntityManager entityManager;

	@BeforeEach
	void setUp() {
		given(clock.instant()).willReturn(Instant.parse("2026-12-16T03:00:00Z"));
	}

	@Test
	void 처음_로그인한_계정은_찾지_못한다() {
		assertThat(memberRegistrationService.findBySocialAccount(AuthProvider.GOOGLE, GOOGLE_SUB)).isEmpty();
	}

	@Test
	void 가입하면_PENDING_회원과_프로필과_로그인_수단을_함께_저장한다() {
		// when
		LoginMember registered = memberRegistrationService.register(googleAccount("홍길동", "hong@example.com",
				"https://lh3.googleusercontent.com/a/photo"));
		entityManager.clear();

		// then
		assertThat(registered.status()).isEqualTo(MemberStatus.PENDING);
		assertThat(registered.newlyRegistered()).isTrue();

		MemberProfile profile = memberProfileRepository.findById(registered.memberId()).orElseThrow();
		assertThat(profile.getNickname()).isEqualTo("홍길동");
		assertThat(profile.getEmail()).isEqualTo("hong@example.com");
		assertThat(profile.getProfileImageUrl()).isEqualTo("https://lh3.googleusercontent.com/a/photo");
	}

	@Test
	void 가입한_계정으로_다시_로그인하면_같은_회원을_찾는다() {
		// given
		LoginMember registered = memberRegistrationService.register(googleAccount("홍길동", null, null));
		entityManager.clear();

		// when
		LoginMember found = memberRegistrationService.findBySocialAccount(AuthProvider.GOOGLE, GOOGLE_SUB)
			.orElseThrow();

		// then
		assertThat(found.memberId()).isEqualTo(registered.memberId());
		assertThat(found.status()).isEqualTo(MemberStatus.PENDING);
		assertThat(found.newlyRegistered()).isFalse();
	}

	@Test
	void 같은_계정을_두_번_가입시키면_고유_제약_위반으로_실패한다() {
		// given
		memberRegistrationService.register(googleAccount("홍길동", null, null));

		// when / then: 호출하는 쪽은 이 예외를 받으면 새 트랜잭션으로 다시 조회한다
		assertThatThrownBy(() -> memberRegistrationService.register(googleAccount("홍길동", null, null)))
			.isInstanceOf(DataIntegrityViolationException.class);
	}

	@Test
	void 컬럼_길이를_넘는_이메일과_이미지_주소는_저장하지_않는다() {
		// given
		String longEmail = "a".repeat(MemberRegistrationService.EMAIL_MAX_LENGTH) + "@example.com";
		String longImageUrl = "https://example.com/"
				+ "a".repeat(MemberRegistrationService.PROFILE_IMAGE_URL_MAX_LENGTH);

		// when
		LoginMember registered = memberRegistrationService.register(googleAccount("홍길동", longEmail, longImageUrl));
		entityManager.clear();

		// then
		MemberProfile profile = memberProfileRepository.findById(registered.memberId()).orElseThrow();
		assertThat(profile.getEmail()).isNull();
		assertThat(profile.getProfileImageUrl()).isNull();
	}

	@ParameterizedTest
	@NullAndEmptySource
	@ValueSource(strings = { "  ", "\t" })
	void 이름이_없으면_기본_닉네임을_쓴다(String name) {
		assertThat(MemberRegistrationService.toNickname(name)).isEqualTo(MemberRegistrationService.DEFAULT_NICKNAME);
	}

	@Test
	void 이름의_앞뒤_공백을_지운다() {
		assertThat(MemberRegistrationService.toNickname("  홍길동 ")).isEqualTo("홍길동");
	}

	@Test
	void 긴_이름은_최대_길이까지_문자_단위로_자른다() {
		// given: 이모지는 Java 문자열 길이로 2이므로, 코드 포인트 기준으로 잘라야 글자가 깨지지 않는다
		String name = "😀".repeat(MemberProfile.NICKNAME_MAX_LENGTH + 5);

		// when
		String nickname = MemberRegistrationService.toNickname(name);

		// then
		assertThat(nickname.codePointCount(0, nickname.length())).isEqualTo(MemberProfile.NICKNAME_MAX_LENGTH);
		assertThat(nickname).isEqualTo("😀".repeat(MemberProfile.NICKNAME_MAX_LENGTH));
	}

	private static SocialAccount googleAccount(String name, String email, String profileImageUrl) {
		return new SocialAccount(AuthProvider.GOOGLE, GOOGLE_SUB, name, email, profileImageUrl);
	}

}
