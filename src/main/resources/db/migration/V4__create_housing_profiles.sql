-- 주거 프로필과 민감정보 동의(#14): housing_profiles 테이블, 민감정보 약관(SENSITIVE), 동의 철회 시각을 추가한다.

-- 주거 프로필: 회원당 최대 1행이며 처음 저장할 때 만든다. 모든 항목이 선택 입력이다(D-11).
CREATE TABLE housing_profiles (
    member_id           BIGINT PRIMARY KEY,
    -- 저장할 때마다 1 올린다. 결과(analysis_results.profile_version)에 계산에 쓴 버전을 남긴다.
    version             INT          NOT NULL DEFAULT 1,
    region_code         VARCHAR(10),
    region_name         VARCHAR(50),
    deposit_max         BIGINT,
    monthly_rent_max    BIGINT,
    maintenance_fee_max BIGINT,
    birth_year          SMALLINT,
    residence_code      VARCHAR(10),
    residence_name      VARCHAR(50),
    household_size      SMALLINT,
    -- 월 소득·총자산(원)은 AES-GCM으로 암호화한 값만 저장한다. 민감정보 동의가 없으면 저장하지 않는다.
    income_enc          BYTEA,
    assets_enc          BYTEA,
    owns_house          BOOLEAN,
    is_household_head   BOOLEAN,
    marital_status      VARCHAR(10),
    car_value           BIGINT,
    updated_at          TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT fk_housing_profiles_member FOREIGN KEY (member_id) REFERENCES members (id) ON DELETE CASCADE,
    CONSTRAINT ck_housing_profiles_deposit_max CHECK (deposit_max >= 0),
    CONSTRAINT ck_housing_profiles_monthly_rent_max CHECK (monthly_rent_max >= 0),
    CONSTRAINT ck_housing_profiles_maintenance_fee_max CHECK (maintenance_fee_max >= 0),
    CONSTRAINT ck_housing_profiles_birth_year CHECK (birth_year BETWEEN 1900 AND 2100),
    CONSTRAINT ck_housing_profiles_household_size CHECK (household_size >= 1),
    CONSTRAINT ck_housing_profiles_marital_status CHECK (marital_status IN ('SINGLE', 'MARRIED')),
    CONSTRAINT ck_housing_profiles_car_value CHECK (car_value >= 0)
);

-- 민감정보(소득·자산) 수집·이용 동의: 선택 약관이며 소득·자산을 처음 저장할 때 받는다(D-18).
ALTER TABLE terms DROP CONSTRAINT ck_terms_type;
ALTER TABLE terms ADD CONSTRAINT ck_terms_type CHECK (type IN ('SERVICE', 'PRIVACY', 'AGE_14', 'SENSITIVE'));

INSERT INTO terms (type, version, required, content_url, effective_at)
VALUES ('SENSITIVE', '1.0', FALSE, '/terms/sensitive', TIMESTAMPTZ '2026-12-01 00:00:00+09');

-- 선택 동의를 철회한 시각. NULL이면 동의가 유효하다. 다시 동의하면 NULL로 되돌리고 agreed_at을 갱신한다.
ALTER TABLE member_consents ADD COLUMN revoked_at TIMESTAMPTZ;
