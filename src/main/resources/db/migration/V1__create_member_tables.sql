-- 회원 테이블: 구글 로그인 자동 가입(#8)부터 약관 동의(#11)까지 1차 개발 범위에 필요한 5개 테이블을 만든다.
-- 테이블은 접속 계정의 기본 스키마(jipge_back)에 만들어지므로 스키마 이름을 붙이지 않는다.
-- 주거 프로필(housing_profiles)과 로그인 기록(login_histories)은 해당 기능을 개발할 때 별도 버전으로 추가한다.

-- 계정: 서비스 이용 권한과 가입 단계만 담는다. 인증·권한 필터는 이 테이블만 읽는다.
-- 탈퇴하면 행을 삭제하며(D-13), 회원에 딸린 행은 ON DELETE CASCADE로 함께 삭제된다.
CREATE TABLE members (
    id                   BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    role                 VARCHAR(10) NOT NULL DEFAULT 'USER',
    -- PENDING은 필수 약관 동의 전, ACTIVE는 필수 약관 3종에 모두 동의해 서비스를 이용할 수 있는 상태다.
    status               VARCHAR(10) NOT NULL DEFAULT 'PENDING',
    -- 첫 로그인 온보딩 화면을 마쳤는지 나타낸다(REQ-005). 주거 프로필 입력 여부와는 관계없다.
    onboarding_completed BOOLEAN     NOT NULL DEFAULT FALSE,
    created_at           TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at           TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT ck_members_role CHECK (role IN ('USER', 'ADMIN')),
    CONSTRAINT ck_members_status CHECK (status IN ('PENDING', 'ACTIVE'))
);

-- 개인정보: 회원당 정확히 1행이며 가입 트랜잭션에서 members와 함께 만든다.
-- 개인정보를 한 테이블에 모아 접근 권한·마스킹·삭제 범위를 한곳에서 관리한다.
CREATE TABLE member_profiles (
    member_id         BIGINT PRIMARY KEY,
    -- 구글 계정 이름으로 시작하며 30자를 넘으면 잘라 저장한다. 마이페이지에서 변경할 수 있다.
    nickname          VARCHAR(30)  NOT NULL,
    -- 화면 표시용이다. 구글 계정 이메일은 바뀔 수 있으므로 회원 식별에는 쓰지 않는다.
    email             VARCHAR(320),
    profile_image_url VARCHAR(500),
    CONSTRAINT fk_member_profiles_member FOREIGN KEY (member_id) REFERENCES members (id) ON DELETE CASCADE
);

-- 소셜 로그인 수단: 로그인 콜백은 (provider, provider_uid)로 회원을 찾고, 없으면 자동 가입시킨다.
CREATE TABLE member_identities (
    id           BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    member_id    BIGINT       NOT NULL,
    -- 제공자를 추가할 때(KAKAO 등) 새 버전 마이그레이션에서 CHECK 값을 넓힌다.
    provider     VARCHAR(20)  NOT NULL,
    -- 제공자가 발급한 계정 고유 ID다. 구글은 ID 토큰의 sub이며 최대 255자의 문자열이다.
    provider_uid VARCHAR(255) NOT NULL,
    linked_at    TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT fk_member_identities_member FOREIGN KEY (member_id) REFERENCES members (id) ON DELETE CASCADE,
    CONSTRAINT ck_member_identities_provider CHECK (provider IN ('GOOGLE')),
    CONSTRAINT uk_member_identities_provider_uid UNIQUE (provider, provider_uid)
);

-- PostgreSQL은 FK 컬럼에 인덱스를 만들지 않는다. 회원 삭제 시 CASCADE와 회원별 로그인 수단 조회에 쓴다.
CREATE INDEX idx_member_identities_member_id ON member_identities (member_id);

-- 약관 버전: 개정할 때 기존 행을 수정하지 않고 새 버전 행을 추가한다(REQ-061).
-- 조회 API는 유형별로 시행 시각이 지난 최신 버전을 내려준다.
CREATE TABLE terms (
    id           BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    type         VARCHAR(20)  NOT NULL,
    version      VARCHAR(20)  NOT NULL,
    required     BOOLEAN      NOT NULL,
    -- 약관 본문 위치다. 만 14세 이상 확인(AGE_14)은 본문이 없으므로 NULL이다.
    content_url  VARCHAR(500),
    effective_at TIMESTAMPTZ  NOT NULL,
    CONSTRAINT ck_terms_type CHECK (type IN ('SERVICE', 'PRIVACY', 'AGE_14')),
    CONSTRAINT uk_terms_type_version UNIQUE (type, version)
);

-- 약관 동의 기록: 동의한 약관만 행으로 남긴다.
CREATE TABLE member_consents (
    id        BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    member_id BIGINT      NOT NULL,
    -- 동의 기록이 남은 약관 버전은 삭제할 수 없도록 CASCADE를 걸지 않는다.
    terms_id  BIGINT      NOT NULL,
    agreed_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT fk_member_consents_member FOREIGN KEY (member_id) REFERENCES members (id) ON DELETE CASCADE,
    CONSTRAINT fk_member_consents_terms FOREIGN KEY (terms_id) REFERENCES terms (id),
    -- 인덱스가 member_id로 시작하므로 member_id FK 인덱스를 겸한다.
    CONSTRAINT uk_member_consents_member_terms UNIQUE (member_id, terms_id)
);

CREATE INDEX idx_member_consents_terms_id ON member_consents (terms_id);
