package com.soragae.jipge.domain.member.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.given;

import java.time.Clock;
import java.time.Instant;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import com.soragae.jipge.domain.member.entity.AuthProvider;
import com.soragae.jipge.domain.member.entity.Member;
import com.soragae.jipge.domain.member.entity.MemberConsent;
import com.soragae.jipge.domain.member.entity.MemberIdentity;
import com.soragae.jipge.domain.member.entity.MemberProfile;
import com.soragae.jipge.domain.member.entity.MemberRole;
import com.soragae.jipge.domain.member.entity.MemberStatus;
import com.soragae.jipge.domain.member.entity.Terms;
import com.soragae.jipge.domain.member.entity.TermsType;
import com.soragae.jipge.global.config.JpaAuditingConfig;
import com.soragae.jipge.global.crypto.SensitiveDataConfig;

/**
 * 회원 엔티티 매핑과 Repository를 Flyway가 만든 실제 테이블에서 검증한다(jipge-infra DB 필요).
 *
 * <p>{@code ddl-auto: validate}로 엔티티와 V1 마이그레이션이 일치하는지 확인하고, 고유 제약·FK·CASCADE처럼 DB가
 * 보장하는 규칙은 H2 같은 대체 DB로는 확인할 수 없어 PostgreSQL에 연결한다. 각 테스트는 트랜잭션을 롤백하므로 DB에
 * 데이터를 남기지 않는다.
 */
@DataJpaTest(properties = "spring.jpa.hibernate.ddl-auto=validate")
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({ JpaAuditingConfig.class, SensitiveDataConfig.class })
class MemberRepositoryTest {

	/** PostgreSQL은 마이크로초까지 저장하므로, 비교가 정확하도록 나노초 단위가 없는 시각을 사용한다. */
	private static final Instant NOW = Instant.parse("2026-12-16T03:00:00.123456Z");

	private static final String GOOGLE_SUB = "test-google-sub-1111";

	@MockitoBean
	private Clock clock;

	@Autowired
	private TestEntityManager entityManager;

	@Autowired
	private MemberRepository memberRepository;

	@Autowired
	private MemberProfileRepository memberProfileRepository;

	@Autowired
	private MemberIdentityRepository memberIdentityRepository;

	@Autowired
	private TermsRepository termsRepository;

	@Autowired
	private MemberConsentRepository memberConsentRepository;

	@BeforeEach
	void setUp() {
		given(clock.instant()).willReturn(NOW);
	}

	@Test
	void 자동_가입하면_회원은_일반_권한의_PENDING_상태로_저장된다() {
		// when
		Member member = memberRepository.saveAndFlush(Member.createPending());
		entityManager.clear();

		// then
		Member found = memberRepository.findById(member.getId()).orElseThrow();
		assertThat(found.getRole()).isEqualTo(MemberRole.USER);
		assertThat(found.getStatus()).isEqualTo(MemberStatus.PENDING);
		assertThat(found.isOnboardingCompleted()).isFalse();
		assertThat(found.getCreatedAt()).isEqualTo(NOW);
		assertThat(found.getUpdatedAt()).isEqualTo(NOW);
	}

	@Test
	void 회원_상태와_온보딩_완료_여부를_바꾸면_DB에_반영된다() {
		// given
		Member member = memberRepository.saveAndFlush(Member.createPending());

		// when
		member.activate();
		member.completeOnboarding();
		memberRepository.flush();
		entityManager.clear();

		// then
		Member found = memberRepository.findById(member.getId()).orElseThrow();
		assertThat(found.getStatus()).isEqualTo(MemberStatus.ACTIVE);
		assertThat(found.isActive()).isTrue();
		assertThat(found.isOnboardingCompleted()).isTrue();
	}

	@Test
	void 프로필은_회원_ID를_주_키로_저장되고_회원_ID로_바로_조회된다() {
		// given
		Member member = memberRepository.save(Member.createPending());

		// when
		memberProfileRepository.saveAndFlush(new MemberProfile(member, "집게", "jipge@example.com", null));
		entityManager.clear();

		// then
		MemberProfile found = memberProfileRepository.findById(member.getId()).orElseThrow();
		assertThat(found.getMemberId()).isEqualTo(member.getId());
		assertThat(found.getNickname()).isEqualTo("집게");
		assertThat(found.getEmail()).isEqualTo("jipge@example.com");
		assertThat(found.getProfileImageUrl()).isNull();
	}

	@Test
	void 제공자_계정으로_연결된_회원을_찾는다() {
		// given
		Member member = memberRepository.save(Member.createPending());
		memberIdentityRepository.saveAndFlush(new MemberIdentity(member, AuthProvider.GOOGLE, GOOGLE_SUB));
		entityManager.clear();

		// when
		MemberIdentity found = memberIdentityRepository
			.findByProviderAndProviderUid(AuthProvider.GOOGLE, GOOGLE_SUB)
			.orElseThrow();

		// then
		assertThat(found.getMember().getId()).isEqualTo(member.getId());
		assertThat(found.getLinkedAt()).isEqualTo(NOW);
	}

	@Test
	void 처음_로그인한_제공자_계정은_찾지_못한다() {
		// when / then
		assertThat(memberIdentityRepository.findByProviderAndProviderUid(AuthProvider.GOOGLE, GOOGLE_SUB)).isEmpty();
	}

	@Test
	void 같은_제공자_계정을_두_회원에_연결할_수_없다() {
		// given: 회원 A에 연결된 구글 계정
		Member memberA = memberRepository.save(Member.createPending());
		Member memberB = memberRepository.save(Member.createPending());
		memberIdentityRepository.saveAndFlush(new MemberIdentity(memberA, AuthProvider.GOOGLE, GOOGLE_SUB));

		// when / then: 같은 계정을 회원 B에 연결하면 (provider, provider_uid) 고유 제약에 걸린다
		assertThatThrownBy(() -> memberIdentityRepository
			.saveAndFlush(new MemberIdentity(memberB, AuthProvider.GOOGLE, GOOGLE_SUB)))
			.isInstanceOf(DataIntegrityViolationException.class);
	}

	@Test
	void 약관에_동의하면_동의_시각과_함께_저장된다() {
		// given
		Member member = memberRepository.save(Member.createPending());
		Terms terms = termsRepository.save(newTerms(TermsType.SERVICE));

		// when
		MemberConsent consent = memberConsentRepository.saveAndFlush(new MemberConsent(member, terms));
		entityManager.clear();

		// then
		MemberConsent found = memberConsentRepository.findById(consent.getId()).orElseThrow();
		assertThat(found.getMember().getId()).isEqualTo(member.getId());
		assertThat(found.getTerms().getId()).isEqualTo(terms.getId());
		assertThat(found.getAgreedAt()).isEqualTo(NOW);
	}

	@Test
	void 같은_약관_버전에_두_번_동의할_수_없다() {
		// given
		Member member = memberRepository.save(Member.createPending());
		Terms terms = termsRepository.save(newTerms(TermsType.PRIVACY));
		memberConsentRepository.saveAndFlush(new MemberConsent(member, terms));

		// when / then
		assertThatThrownBy(() -> memberConsentRepository.saveAndFlush(new MemberConsent(member, terms)))
			.isInstanceOf(DataIntegrityViolationException.class);
	}

	@Test
	void 본문이_없는_약관은_내용_주소_없이_저장된다() {
		// when
		Terms terms = termsRepository.saveAndFlush(newTerms(TermsType.AGE_14));
		entityManager.clear();

		// then
		Terms found = termsRepository.findById(terms.getId()).orElseThrow();
		assertThat(found.getType()).isEqualTo(TermsType.AGE_14);
		assertThat(found.isRequired()).isTrue();
		assertThat(found.getContentUrl()).isNull();
		assertThat(found.getEffectiveAt()).isEqualTo(NOW);
	}

	@Test
	void 회원을_삭제하면_프로필과_로그인_수단과_동의_기록이_함께_삭제된다() {
		// given: 가입과 동의를 마친 회원
		Member member = memberRepository.save(Member.createPending());
		Terms terms = termsRepository.save(newTerms(TermsType.SERVICE));
		memberProfileRepository.save(new MemberProfile(member, "집게", null, null));
		MemberIdentity identity = memberIdentityRepository
			.save(new MemberIdentity(member, AuthProvider.GOOGLE, GOOGLE_SUB));
		MemberConsent consent = memberConsentRepository.saveAndFlush(new MemberConsent(member, terms));
		Long memberId = member.getId();
		entityManager.clear();

		// when: 엔티티에는 연관 삭제 설정이 없으므로 회원 행만 삭제한다
		memberRepository.deleteById(memberId);
		memberRepository.flush();
		entityManager.clear();

		// then: 딸린 행은 DB의 ON DELETE CASCADE로 삭제되고, 약관 버전은 남는다
		assertThat(memberRepository.existsById(memberId)).isFalse();
		assertThat(memberProfileRepository.existsById(memberId)).isFalse();
		assertThat(memberIdentityRepository.existsById(identity.getId())).isFalse();
		assertThat(memberConsentRepository.existsById(consent.getId())).isFalse();
		assertThat(termsRepository.existsById(terms.getId())).isTrue();
	}

	@Test
	void 동의_기록이_남은_약관_버전은_삭제할_수_없다() {
		// given
		Member member = memberRepository.save(Member.createPending());
		Terms terms = termsRepository.save(newTerms(TermsType.SERVICE));
		memberConsentRepository.saveAndFlush(new MemberConsent(member, terms));
		Long termsId = terms.getId();
		entityManager.clear();

		// when / then: 과거 동의의 근거가 사라지지 않도록 FK가 삭제를 거부한다
		assertThatThrownBy(() -> {
			termsRepository.deleteById(termsId);
			termsRepository.flush();
		}).isInstanceOf(DataIntegrityViolationException.class);
	}

	/** 운영 데이터와 겹치지 않도록 테스트 전용 버전 이름으로 약관을 만든다. */
	private static Terms newTerms(TermsType type) {
		String contentUrl = (type == TermsType.AGE_14) ? null : "https://example.com/terms/" + type.name();
		return new Terms(type, "test-1.0", true, contentUrl, NOW);
	}

}
