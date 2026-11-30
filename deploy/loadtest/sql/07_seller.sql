-- 시드 공연들은 사업체 번호 1 의 것이라고 가정하는데, 시드는 사업체를 만들지 않는다. (로컬에서 먼저 가입한 판매자가 번호 1 이 되는 전제)
-- 사업체 행이 없으면 공연 상세(판매자 정보)가 500 이 되므로 부하 테스트 DB 에는 사업체 1 을 넣어 둔다.
INSERT INTO seller_business (id, company_name, representative_name, business_number, contact_phone, contact_email,
                             terms_agreed_at, status, created_at, updated_at)
SELECT 1, '부하테스트기획', '김대표', '0000000001', '01000000000', 'seller@loadtest.local', NOW(), 'APPROVED', NOW(), NOW()
WHERE NOT EXISTS (SELECT 1 FROM seller_business WHERE id = 1);
