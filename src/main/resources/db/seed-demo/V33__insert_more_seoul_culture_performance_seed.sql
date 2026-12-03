-- 시연용 공연 5개 추가(로컬 개발 전용, db/seed-demo). V32 와 같은 방식·같은 출처다.
-- V32 에 쓴 공연은 빼고 장르마다 고르게 골랐다. 뮤지컬은 받은 데이터에 남은 유료 공연이 없었다.
-- 유명 영화·애니메이션 원작 공연(필름 콘서트, 디즈니 곡 공연)은 포스터에 원작 그림이 들어가 저작권 위험이 커서 뺐다.
--
-- 출처: 서울특별시 서울 열린데이터광장 「서울시 문화행사 정보」(OA-15486), 공공누리 제1유형(출처표시, 상업적 이용·변경 가능).
--       2026-12-03 에 키 없이(sample 키) 받은 값이다. sample 키는 검색마다 최근 5건만 줘서 장르별 개수가 고르지 않다.
--       공연명·장르·출연·포스터·등급별 가격은 받은 값을 쓰고, 관람 연령은 이용 대상 글에서 숫자로 옮겼다.
--       공연장은 우리 DB 에 있는 충무아트센터 대극장(V28)으로 바꿨고, 관람 시간은 원문에 없어서 100분으로 뒀다.
--       화면 하단(푸터)과 공연 유의사항에 출처를 적는다.
--
-- 회차 날짜는 원래 일정(이미 시작한 공연은 2일 뒤부터)을 적용일 기준 상대값으로 옮긴 것이다. 그래서 오늘 적용하면 원래 날짜와 같고,
-- 나중에 DB 를 새로 만들어도 지난 공연이 되지 않는다. 첫 회차가 18일 이후인 공연은 오픈 예정(판매 오픈 = 첫 회차 14일 전)으로 둔다.
--
-- 포스터는 서울문화포털 주소를 그대로 쓴다. 우리 저장소 주소가 아니라서 판매자 화면에서 이 공연을 수정해 저장하면
-- 이미지 주소 검증(@ImageUrl)에 걸린다. 시연용 시드라 그대로 둔다. 판매자는 V16 의 시연용 사업체다.

CREATE TEMP TABLE seoul_seed (
    title         VARCHAR(200),
    genre         VARCHAR(20),
    age_limit     INTEGER,
    running_time  INTEGER,
    cast_info     VARCHAR(500),
    poster_url    VARCHAR(2048),
    sale_open_at  TIMESTAMP,
    on_sale       BOOLEAN
) ON COMMIT DROP;

INSERT INTO seoul_seed VALUES
    ('리트플레이 [겨울나그네]', 'PLAY', 8, 100, NULL,
     'https://culture.seoul.go.kr/cmmn/file/getImage.do?atchFileId=7391c5da6d524ded929bfd5c20676682&thumb=Y',
     NOW() - INTERVAL '1 day', TRUE),
    ('앙상블 피츠 창단연주회', 'CLASSIC', 8, 100, 'Sop. 김민지 Ten.  한창희 Vn. 조아라 Vn. 김한얼 Fl. 김하은 Vc. 고지현 Db. 신성웅 Pf. 이호정 Pf. 서주혜',
     'https://culture.seoul.go.kr/cmmn/file/getImage.do?atchFileId=e8fbf088efe84aacb2d8bd24e248e787&thumb=Y',
     NOW() - INTERVAL '1 day', TRUE),
    ('소란: 눈이 부신 우리', 'CONCERT', 8, 100, NULL,
     'https://culture.seoul.go.kr/cmmn/file/getImage.do?atchFileId=09fc850cf00b49369308633cc92c6225&thumb=Y',
     NOW() - INTERVAL '1 day', TRUE),
    ('이자람 판소리 갈라 시리즈 [바탕]', 'ETC', 8, 100, NULL,
     'https://culture.seoul.go.kr/cmmn/file/getImage.do?atchFileId=b620018f973c4ef4bf2aa54bdf5eced3&thumb=Y',
     NOW() - INTERVAL '1 day', TRUE),
    ('앰비규어스댄스컴퍼니 [세 개의 심장]', 'ETC', 8, 100, '앰비규어스댄스컴퍼니',
     'https://culture.seoul.go.kr/cmmn/file/getImage.do?atchFileId=1db4377bc0b24023b4d72b619619b7e5&thumb=Y',
     DATE_TRUNC('day', NOW()) + INTERVAL '57 days 14 hours', FALSE);

-- 회차. 판매 마감은 마지막 회차 1시간 전이다. (V17 과 같다)
CREATE TEMP TABLE seoul_seed_schedule (title VARCHAR(200), start_offset INTERVAL) ON COMMIT DROP;
INSERT INTO seoul_seed_schedule VALUES
    ('리트플레이 [겨울나그네]', INTERVAL '2 days 19 hours 30 minutes'),
    ('앙상블 피츠 창단연주회', INTERVAL '4 days 19 hours 0 minutes'),
    ('소란: 눈이 부신 우리', INTERVAL '9 days 17 hours 0 minutes'),
    ('이자람 판소리 갈라 시리즈 [바탕]', INTERVAL '16 days 17 hours 0 minutes'),
    ('앰비규어스댄스컴퍼니 [세 개의 심장]', INTERVAL '71 days 19 hours 30 minutes'),
    ('앰비규어스댄스컴퍼니 [세 개의 심장]', INTERVAL '72 days 19 hours 30 minutes');

-- 등급과 가격. "전석"은 ALL 하나이고, 등급이 5개 이상이면 비싼 4개만 쓴다.
CREATE TEMP TABLE seoul_seed_grade (title VARCHAR(200), name VARCHAR(20), price INTEGER) ON COMMIT DROP;
INSERT INTO seoul_seed_grade VALUES
    ('리트플레이 [겨울나그네]', 'ALL', 40000),
    ('앙상블 피츠 창단연주회', 'ALL', 20000),
    ('소란: 눈이 부신 우리', 'ALL', 50000),
    ('이자람 판소리 갈라 시리즈 [바탕]', 'R', 60000),
    ('이자람 판소리 갈라 시리즈 [바탕]', 'S', 50000),
    ('이자람 판소리 갈라 시리즈 [바탕]', 'A', 40000),
    ('앰비규어스댄스컴퍼니 [세 개의 심장]', 'R', 90000),
    ('앰비규어스댄스컴퍼니 [세 개의 심장]', 'S', 70000),
    ('앰비규어스댄스컴퍼니 [세 개의 심장]', 'A', 50000);

-- 구역별 등급. 비싼 등급부터 1층 B구역 → 1층 A·C구역 → 2층 A~C구역 → 3층·박스석(S구역) 순으로 채운다.
-- 등급 수가 적으면 앞의 묶음을 합친다. (2개: 1층 / 나머지, 3개: 1층 / 2층 / 나머지)
CREATE TEMP TABLE seoul_seed_zone (title VARCHAR(200), zone_name VARCHAR(100), grade_name VARCHAR(20)) ON COMMIT DROP;
INSERT INTO seoul_seed_zone VALUES
    ('리트플레이 [겨울나그네]', '1층 B구역', 'ALL'),
    ('리트플레이 [겨울나그네]', '1층 A구역', 'ALL'),
    ('리트플레이 [겨울나그네]', '1층 C구역', 'ALL'),
    ('리트플레이 [겨울나그네]', '2층 A구역', 'ALL'),
    ('리트플레이 [겨울나그네]', '2층 B구역', 'ALL'),
    ('리트플레이 [겨울나그네]', '2층 C구역', 'ALL'),
    ('리트플레이 [겨울나그네]', '2층 좌측 S구역', 'ALL'),
    ('리트플레이 [겨울나그네]', '2층 우측 S구역', 'ALL'),
    ('리트플레이 [겨울나그네]', '3층 A구역', 'ALL'),
    ('리트플레이 [겨울나그네]', '3층 B구역', 'ALL'),
    ('리트플레이 [겨울나그네]', '3층 C구역', 'ALL'),
    ('리트플레이 [겨울나그네]', '3층 좌측 S구역', 'ALL'),
    ('리트플레이 [겨울나그네]', '3층 우측 S구역', 'ALL'),
    ('앙상블 피츠 창단연주회', '1층 B구역', 'ALL'),
    ('앙상블 피츠 창단연주회', '1층 A구역', 'ALL'),
    ('앙상블 피츠 창단연주회', '1층 C구역', 'ALL'),
    ('앙상블 피츠 창단연주회', '2층 A구역', 'ALL'),
    ('앙상블 피츠 창단연주회', '2층 B구역', 'ALL'),
    ('앙상블 피츠 창단연주회', '2층 C구역', 'ALL'),
    ('앙상블 피츠 창단연주회', '2층 좌측 S구역', 'ALL'),
    ('앙상블 피츠 창단연주회', '2층 우측 S구역', 'ALL'),
    ('앙상블 피츠 창단연주회', '3층 A구역', 'ALL'),
    ('앙상블 피츠 창단연주회', '3층 B구역', 'ALL'),
    ('앙상블 피츠 창단연주회', '3층 C구역', 'ALL'),
    ('앙상블 피츠 창단연주회', '3층 좌측 S구역', 'ALL'),
    ('앙상블 피츠 창단연주회', '3층 우측 S구역', 'ALL'),
    ('소란: 눈이 부신 우리', '1층 B구역', 'ALL'),
    ('소란: 눈이 부신 우리', '1층 A구역', 'ALL'),
    ('소란: 눈이 부신 우리', '1층 C구역', 'ALL'),
    ('소란: 눈이 부신 우리', '2층 A구역', 'ALL'),
    ('소란: 눈이 부신 우리', '2층 B구역', 'ALL'),
    ('소란: 눈이 부신 우리', '2층 C구역', 'ALL'),
    ('소란: 눈이 부신 우리', '2층 좌측 S구역', 'ALL'),
    ('소란: 눈이 부신 우리', '2층 우측 S구역', 'ALL'),
    ('소란: 눈이 부신 우리', '3층 A구역', 'ALL'),
    ('소란: 눈이 부신 우리', '3층 B구역', 'ALL'),
    ('소란: 눈이 부신 우리', '3층 C구역', 'ALL'),
    ('소란: 눈이 부신 우리', '3층 좌측 S구역', 'ALL'),
    ('소란: 눈이 부신 우리', '3층 우측 S구역', 'ALL'),
    ('이자람 판소리 갈라 시리즈 [바탕]', '1층 B구역', 'R'),
    ('이자람 판소리 갈라 시리즈 [바탕]', '1층 A구역', 'R'),
    ('이자람 판소리 갈라 시리즈 [바탕]', '1층 C구역', 'R'),
    ('이자람 판소리 갈라 시리즈 [바탕]', '2층 A구역', 'S'),
    ('이자람 판소리 갈라 시리즈 [바탕]', '2층 B구역', 'S'),
    ('이자람 판소리 갈라 시리즈 [바탕]', '2층 C구역', 'S'),
    ('이자람 판소리 갈라 시리즈 [바탕]', '2층 좌측 S구역', 'A'),
    ('이자람 판소리 갈라 시리즈 [바탕]', '2층 우측 S구역', 'A'),
    ('이자람 판소리 갈라 시리즈 [바탕]', '3층 A구역', 'A'),
    ('이자람 판소리 갈라 시리즈 [바탕]', '3층 B구역', 'A'),
    ('이자람 판소리 갈라 시리즈 [바탕]', '3층 C구역', 'A'),
    ('이자람 판소리 갈라 시리즈 [바탕]', '3층 좌측 S구역', 'A'),
    ('이자람 판소리 갈라 시리즈 [바탕]', '3층 우측 S구역', 'A'),
    ('앰비규어스댄스컴퍼니 [세 개의 심장]', '1층 B구역', 'R'),
    ('앰비규어스댄스컴퍼니 [세 개의 심장]', '1층 A구역', 'R'),
    ('앰비규어스댄스컴퍼니 [세 개의 심장]', '1층 C구역', 'R'),
    ('앰비규어스댄스컴퍼니 [세 개의 심장]', '2층 A구역', 'S'),
    ('앰비규어스댄스컴퍼니 [세 개의 심장]', '2층 B구역', 'S'),
    ('앰비규어스댄스컴퍼니 [세 개의 심장]', '2층 C구역', 'S'),
    ('앰비규어스댄스컴퍼니 [세 개의 심장]', '2층 좌측 S구역', 'A'),
    ('앰비규어스댄스컴퍼니 [세 개의 심장]', '2층 우측 S구역', 'A'),
    ('앰비규어스댄스컴퍼니 [세 개의 심장]', '3층 A구역', 'A'),
    ('앰비규어스댄스컴퍼니 [세 개의 심장]', '3층 B구역', 'A'),
    ('앰비규어스댄스컴퍼니 [세 개의 심장]', '3층 C구역', 'A'),
    ('앰비규어스댄스컴퍼니 [세 개의 심장]', '3층 좌측 S구역', 'A'),
    ('앰비규어스댄스컴퍼니 [세 개의 심장]', '3층 우측 S구역', 'A');

-- 공연
INSERT INTO performance (business_id, venue_id, created_by, cancel_policy_id, title, genre, age_limit, running_time,
                         cast_info, poster_url, notice, guide, status, sale_open_at, sale_close_at,
                         max_per_person, receive_type, booking_fee, created_at, updated_at)
SELECT b.id, v.id, m.id, (SELECT id FROM cancel_policy WHERE business_id IS NULL AND name = '기본 규정'),
       s.title, s.genre, s.age_limit, s.running_time, s.cast_info, s.poster_url,
       '공연 정보와 포스터 출처: 서울특별시 서울 열린데이터광장(서울시 문화행사 정보), 공공누리 제1유형. 공연장은 시연용으로 바꾼 값입니다.',
       '공연 시작 30분 전부터 입장할 수 있습니다. 촬영·녹음은 금지됩니다.',
       'PUBLISHED', s.sale_open_at,
       (SELECT DATE_TRUNC('day', NOW()) + MAX(ss.start_offset) - INTERVAL '1 hour'
        FROM seoul_seed_schedule ss WHERE ss.title = s.title),
       4, 'BOTH', 2000, NOW(), NOW()
FROM seoul_seed s
JOIN venue v ON v.name = '충무아트센터 대극장'
JOIN seller_business b ON b.business_number = '0000000002'
JOIN seller_member m ON m.business_id = b.id AND m.role = 'OWNER';

INSERT INTO seat_grade (performance_id, name, price)
SELECT p.id, g.name, g.price
FROM seoul_seed_grade g
JOIN performance p ON p.title = g.title;

INSERT INTO zone_grade (performance_id, zone_id, grade_id, assignment_status)
SELECT p.id, z.id, g.id, 'ASSIGNED'
FROM seoul_seed_zone sz
JOIN performance p ON p.title = sz.title
JOIN venue_zone z ON z.venue_id = p.venue_id AND z.name = sz.zone_name
JOIN seat_grade g ON g.performance_id = p.id AND g.name = sz.grade_name;

-- 회차. 판매 중 공연만 판매 좌석을 만든 회차(seats_generated_at)로 둔다. 오픈 예정 공연은 운영처럼 스케줄러가 만든다.
INSERT INTO performance_schedule (performance_id, start_at, status, pause_reason, seats_generated_at,
                                  created_at, updated_at)
SELECT p.id, DATE_TRUNC('day', NOW()) + ss.start_offset, 'ON_SALE', NULL,
       CASE WHEN s.on_sale THEN NOW() END, NOW(), NOW()
FROM seoul_seed_schedule ss
JOIN seoul_seed s ON s.title = ss.title
JOIN performance p ON p.title = ss.title;

-- 판매 좌석을 만들기 전에 공연마다 구역이 모두 지정됐는지 확인한다. 빠진 구역은 판매 좌석에서 빠지기 때문이다.
DO $$
DECLARE
    zones   INTEGER;
    missing TEXT;
BEGIN
    SELECT COUNT(*) INTO zones
    FROM venue_zone z JOIN venue v ON v.id = z.venue_id WHERE v.name = '충무아트센터 대극장';
    SELECT STRING_AGG(s.title, ', ') INTO missing
    FROM seoul_seed s
    JOIN performance p ON p.title = s.title
    WHERE (SELECT COUNT(*) FROM zone_grade zg WHERE zg.performance_id = p.id AND zg.assignment_status = 'ASSIGNED') <> zones;
    IF missing IS NOT NULL THEN
        RAISE EXCEPTION '시드 공연의 구역 등급이 모자랍니다: %', missing;
    END IF;
END
$$;

-- 판매 좌석. 공연장 좌석을 회차마다 복사하고, 가격은 구역의 등급 가격이다. (V17 과 같다)
INSERT INTO schedule_seat (schedule_id, venue_seat_id, zone_id, grade_id, price, status, version, updated_at)
SELECT sc.id, vs.id, vs.zone_id, zg.grade_id, g.price, 'AVAILABLE', 0, NOW()
FROM seoul_seed s
JOIN performance p ON p.title = s.title
JOIN performance_schedule sc ON sc.performance_id = p.id AND sc.seats_generated_at IS NOT NULL
JOIN venue_seat vs ON vs.venue_id = p.venue_id
JOIN zone_grade zg ON zg.performance_id = p.id AND zg.zone_id = vs.zone_id
JOIN seat_grade g ON g.id = zg.grade_id;
