-- 혼인 상태를 지원정책 판정과 같은 3개 값(미혼, 기혼, 이혼·사별)으로 바꾼다. 가장 긴 값이 18자라 컬럼도 넓힌다.
ALTER TABLE housing_profiles DROP CONSTRAINT ck_housing_profiles_marital_status;
ALTER TABLE housing_profiles ALTER COLUMN marital_status TYPE VARCHAR(20);

-- 기존 SINGLE은 미혼인지 이혼·사별인지 알 수 없다. 틀린 값으로 판정하지 않도록 비워 두고 필요할 때 다시 묻는다.
UPDATE housing_profiles SET marital_status = NULL, version = version + 1 WHERE marital_status = 'SINGLE';

ALTER TABLE housing_profiles ADD CONSTRAINT ck_housing_profiles_marital_status
    CHECK (marital_status IN ('NEVER_MARRIED', 'MARRIED', 'PREVIOUSLY_MARRIED'));
