-- 첫 로그인 때 받는 필수 동의 3종의 첫 버전(REQ-061, D-18).
-- 개정할 때는 이 행을 고치지 않고 새 버전 행을 추가하는 마이그레이션을 만든다.
-- 민감정보 동의(SENSITIVE, 선택)는 소득·자산 저장 기능과 함께 추가한다(테이블 정의서 4절).
-- [확인] content_url은 프론트엔드의 약관 본문 화면 경로로 넣었다. 본문 위치가 정해지면 새 버전 행으로 바꾼다.
INSERT INTO terms (type, version, required, content_url, effective_at)
VALUES ('SERVICE', '1.0', TRUE, '/terms/service', TIMESTAMPTZ '2026-12-01 00:00:00+09'),
       ('PRIVACY', '1.0', TRUE, '/terms/privacy', TIMESTAMPTZ '2026-12-01 00:00:00+09'),
       ('AGE_14', '1.0', TRUE, NULL, TIMESTAMPTZ '2026-12-01 00:00:00+09');
