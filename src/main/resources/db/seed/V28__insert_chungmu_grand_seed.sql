-- 공연장 시드(모든 환경, 시연용): 충무아트센터 대극장. 구역 13개, 좌석 1,275석, layout_key = chungmu-grand.
-- 이 파일은 doc/venue-seed-chungmu-grand.json 에서 doc/gen-venue-seed.mjs 로 만들었다. 손으로 고치지 말고 JSON 을 고친 뒤 다시 만든다.
--
-- 지켜야 할 것: 이 공연장은 프론트가 구역 모양을 직접 그려서 보여 준다. 아래를 어기면 도면이 깨진다.
--   - 구역 이름과 floor 는 JSON 그대로다. 프론트 도면(layout_key)이 구역을 이름으로 찾기 때문에, 이름을 바꾸면 도면과 연결이 끊긴다.
--   - 구역 순서(sort_order)는 JSON 의 zones 순서다.
--   - 좌석 번호(seat_number)는 1부터 센 순번이 아니라 "열 안의 칸 위치"다. 삼각형·사다리꼴 구역은 열마다 번호 범위가 달라서
--     그 차이가 도면의 모양이 된다. (예: 1층 A구역 1열 3~9, 20열 1~9) 번호를 1..n 으로 다시 매기거나 열 길이를 맞추면 모양이 깨진다.
--   - 열 이름(row_label)도 JSON 의 label 그대로다.
--   - 구역 안의 좌석 sort_order 는 JSON 의 열 순서, 같은 열 안에서는 번호 순서다.
--   - 열 하나가 아래 VALUES 한 줄이다. (예전 로컬 시드의 Floor석처럼 열 이름을 직접 지정해서 번호 범위를 펼친다)
-- JSON 의 memo 에 [근사] 가 붙은 구역(13개)은 사진을 보고 읽은 대략적인 모양이라 열 길이가 실제와 다를 수 있다.
-- 이 시드는 모든 환경(운영 포함)에 적용된다. 공연장 생성 API 가 아직 없어서 시드로 넣는다.
-- 개발용 공연장(가상 아레나·소극장)은 앱 시드에서 빼고 테스트 전용 시드(src/test/resources/db/test-seed)로 옮겼다. 시드 번호는 스키마 마이그레이션과 한 줄로 만든 순서대로 이어 쓴다.

INSERT INTO venue (name, address, region, total_seats, layout_key, status, created_at, updated_at) VALUES
    ('충무아트센터 대극장', '서울특별시 중구 퇴계로 387', '서울', 0, 'chungmu-grand', 'ACTIVE', NOW(), NOW());

-- 구역 (적은 순서가 화면에 보이는 순서 sort_order 가 된다)
INSERT INTO venue_zone (venue_id, name, floor, sort_order)
SELECT v.id, z.name, z.floor, z.sort_order
FROM venue v,
     (VALUES
        (1, '1층 A구역', '1층'),
        (2, '1층 B구역', '1층'),
        (3, '1층 C구역', '1층'),
        (4, '2층 A구역', '2층'),
        (5, '2층 B구역', '2층'),
        (6, '2층 C구역', '2층'),
        (7, '2층 좌측 S구역', '2층'),
        (8, '2층 우측 S구역', '2층'),
        (9, '3층 A구역', '3층'),
        (10, '3층 B구역', '3층'),
        (11, '3층 C구역', '3층'),
        (12, '3층 좌측 S구역', '3층'),
        (13, '3층 우측 S구역', '3층')
     ) AS z(sort_order, name, floor)
WHERE v.name = '충무아트센터 대극장';

-- 좌석. 한 줄이 열 하나다: (순서, 구역, 열 시작, 열 끝, 열 이름 뒤에 붙일 글자, 열 이름 직접 지정, 번호 시작, 번호 끝)
-- 열 이름을 직접 지정하므로 열 시작·끝·글자는 쓰지 않는다. (첫 줄의 NULL 은 PostgreSQL 이 열 종류를 알도록 적은 것이다)
INSERT INTO venue_seat (venue_id, zone_id, row_label, seat_number, sort_order)
SELECT v.id,
       z.id,
       COALESCE(d.row_name, rn || d.suffix),
       sn::TEXT,
       ROW_NUMBER() OVER (PARTITION BY z.id ORDER BY d.ord, rn, sn)
FROM venue v
JOIN venue_zone z ON z.venue_id = v.id
JOIN (VALUES
        (1, '1층 A구역', NULL::INTEGER, NULL::INTEGER, NULL::TEXT, '1열', 3, 9),
        (2, '1층 A구역', NULL, NULL, NULL, '2열', 3, 9),
        (3, '1층 A구역', NULL, NULL, NULL, '3열', 3, 9),
        (4, '1층 A구역', NULL, NULL, NULL, '4열', 2, 9),
        (5, '1층 A구역', NULL, NULL, NULL, '5열', 1, 9),
        (6, '1층 A구역', NULL, NULL, NULL, '6열', 1, 9),
        (7, '1층 A구역', NULL, NULL, NULL, '7열', 1, 9),
        (8, '1층 A구역', NULL, NULL, NULL, '8열', 1, 9),
        (9, '1층 A구역', NULL, NULL, NULL, '9열', 1, 9),
        (10, '1층 A구역', NULL, NULL, NULL, '10열', 1, 9),
        (11, '1층 A구역', NULL, NULL, NULL, '11열', 1, 9),
        (12, '1층 A구역', NULL, NULL, NULL, '12열', 1, 9),
        (13, '1층 A구역', NULL, NULL, NULL, '13열', 1, 9),
        (14, '1층 A구역', NULL, NULL, NULL, '14열', 1, 9),
        (15, '1층 A구역', NULL, NULL, NULL, '15열', 1, 9),
        (16, '1층 A구역', NULL, NULL, NULL, '16열', 1, 9),
        (17, '1층 A구역', NULL, NULL, NULL, '17열', 1, 9),
        (18, '1층 A구역', NULL, NULL, NULL, '18열', 1, 9),
        (19, '1층 A구역', NULL, NULL, NULL, '19열', 1, 9),
        (20, '1층 A구역', NULL, NULL, NULL, '20열', 1, 9),
        (21, '1층 B구역', NULL, NULL, NULL, '1열', 1, 17),
        (22, '1층 B구역', NULL, NULL, NULL, '2열', 1, 17),
        (23, '1층 B구역', NULL, NULL, NULL, '3열', 1, 17),
        (24, '1층 B구역', NULL, NULL, NULL, '4열', 1, 17),
        (25, '1층 B구역', NULL, NULL, NULL, '5열', 1, 17),
        (26, '1층 B구역', NULL, NULL, NULL, '6열', 1, 17),
        (27, '1층 B구역', NULL, NULL, NULL, '7열', 1, 17),
        (28, '1층 B구역', NULL, NULL, NULL, '8열', 1, 17),
        (29, '1층 B구역', NULL, NULL, NULL, '9열', 1, 17),
        (30, '1층 B구역', NULL, NULL, NULL, '10열', 1, 17),
        (31, '1층 B구역', NULL, NULL, NULL, '11열', 1, 17),
        (32, '1층 B구역', NULL, NULL, NULL, '12열', 1, 17),
        (33, '1층 B구역', NULL, NULL, NULL, '13열', 1, 17),
        (34, '1층 B구역', NULL, NULL, NULL, '14열', 1, 17),
        (35, '1층 B구역', NULL, NULL, NULL, '15열', 1, 17),
        (36, '1층 B구역', NULL, NULL, NULL, '16열', 1, 17),
        (37, '1층 B구역', NULL, NULL, NULL, '17열', 1, 17),
        (38, '1층 B구역', NULL, NULL, NULL, '18열', 1, 17),
        (39, '1층 B구역', NULL, NULL, NULL, '19열', 1, 17),
        (40, '1층 B구역', NULL, NULL, NULL, '20열', 1, 17),
        (41, '1층 C구역', NULL, NULL, NULL, '1열', 1, 7),
        (42, '1층 C구역', NULL, NULL, NULL, '2열', 1, 7),
        (43, '1층 C구역', NULL, NULL, NULL, '3열', 1, 7),
        (44, '1층 C구역', NULL, NULL, NULL, '4열', 1, 8),
        (45, '1층 C구역', NULL, NULL, NULL, '5열', 1, 9),
        (46, '1층 C구역', NULL, NULL, NULL, '6열', 1, 9),
        (47, '1층 C구역', NULL, NULL, NULL, '7열', 1, 9),
        (48, '1층 C구역', NULL, NULL, NULL, '8열', 1, 9),
        (49, '1층 C구역', NULL, NULL, NULL, '9열', 1, 9),
        (50, '1층 C구역', NULL, NULL, NULL, '10열', 1, 9),
        (51, '1층 C구역', NULL, NULL, NULL, '11열', 1, 9),
        (52, '1층 C구역', NULL, NULL, NULL, '12열', 1, 9),
        (53, '1층 C구역', NULL, NULL, NULL, '13열', 1, 9),
        (54, '1층 C구역', NULL, NULL, NULL, '14열', 1, 9),
        (55, '1층 C구역', NULL, NULL, NULL, '15열', 1, 9),
        (56, '1층 C구역', NULL, NULL, NULL, '16열', 1, 9),
        (57, '1층 C구역', NULL, NULL, NULL, '17열', 1, 9),
        (58, '1층 C구역', NULL, NULL, NULL, '18열', 1, 9),
        (59, '1층 C구역', NULL, NULL, NULL, '19열', 1, 9),
        (60, '1층 C구역', NULL, NULL, NULL, '20열', 1, 9),
        (61, '2층 A구역', NULL, NULL, NULL, '1열', 1, 9),
        (62, '2층 A구역', NULL, NULL, NULL, '2열', 1, 9),
        (63, '2층 A구역', NULL, NULL, NULL, '3열', 1, 9),
        (64, '2층 A구역', NULL, NULL, NULL, '4열', 1, 9),
        (65, '2층 A구역', NULL, NULL, NULL, '5열', 1, 9),
        (66, '2층 A구역', NULL, NULL, NULL, '6열', 1, 9),
        (67, '2층 A구역', NULL, NULL, NULL, '7열', 1, 9),
        (68, '2층 B구역', NULL, NULL, NULL, '1열', 1, 17),
        (69, '2층 B구역', NULL, NULL, NULL, '2열', 1, 17),
        (70, '2층 B구역', NULL, NULL, NULL, '3열', 1, 17),
        (71, '2층 B구역', NULL, NULL, NULL, '4열', 1, 17),
        (72, '2층 B구역', NULL, NULL, NULL, '5열', 1, 17),
        (73, '2층 B구역', NULL, NULL, NULL, '6열', 1, 17),
        (74, '2층 B구역', NULL, NULL, NULL, '7열', 1, 17),
        (75, '2층 B구역', NULL, NULL, NULL, '8열', 4, 14),
        (76, '2층 B구역', NULL, NULL, NULL, '9열', 4, 14),
        (77, '2층 B구역', NULL, NULL, NULL, '10열', 4, 14),
        (78, '2층 B구역', NULL, NULL, NULL, '11열', 6, 12),
        (79, '2층 C구역', NULL, NULL, NULL, '1열', 1, 9),
        (80, '2층 C구역', NULL, NULL, NULL, '2열', 1, 9),
        (81, '2층 C구역', NULL, NULL, NULL, '3열', 1, 9),
        (82, '2층 C구역', NULL, NULL, NULL, '4열', 1, 9),
        (83, '2층 C구역', NULL, NULL, NULL, '5열', 1, 9),
        (84, '2층 C구역', NULL, NULL, NULL, '6열', 1, 9),
        (85, '2층 C구역', NULL, NULL, NULL, '7열', 1, 9),
        (86, '2층 좌측 S구역', NULL, NULL, NULL, 'S열', 1, 6),
        (87, '2층 우측 S구역', NULL, NULL, NULL, 'S열', 1, 6),
        (88, '3층 A구역', NULL, NULL, NULL, '1열', 1, 9),
        (89, '3층 A구역', NULL, NULL, NULL, '2열', 1, 9),
        (90, '3층 A구역', NULL, NULL, NULL, '3열', 1, 9),
        (91, '3층 A구역', NULL, NULL, NULL, '4열', 1, 9),
        (92, '3층 A구역', NULL, NULL, NULL, '5열', 1, 9),
        (93, '3층 A구역', NULL, NULL, NULL, '6열', 1, 9),
        (94, '3층 A구역', NULL, NULL, NULL, '7열', 1, 9),
        (95, '3층 A구역', NULL, NULL, NULL, '8열', 1, 9),
        (96, '3층 B구역', NULL, NULL, NULL, '1열', 1, 17),
        (97, '3층 B구역', NULL, NULL, NULL, '2열', 1, 17),
        (98, '3층 B구역', NULL, NULL, NULL, '3열', 1, 17),
        (99, '3층 B구역', NULL, NULL, NULL, '4열', 1, 17),
        (100, '3층 B구역', NULL, NULL, NULL, '5열', 1, 17),
        (101, '3층 B구역', NULL, NULL, NULL, '6열', 1, 17),
        (102, '3층 B구역', NULL, NULL, NULL, '7열', 1, 17),
        (103, '3층 B구역', NULL, NULL, NULL, '8열', 1, 17),
        (104, '3층 C구역', NULL, NULL, NULL, '1열', 1, 9),
        (105, '3층 C구역', NULL, NULL, NULL, '2열', 1, 9),
        (106, '3층 C구역', NULL, NULL, NULL, '3열', 1, 9),
        (107, '3층 C구역', NULL, NULL, NULL, '4열', 1, 9),
        (108, '3층 C구역', NULL, NULL, NULL, '5열', 1, 9),
        (109, '3층 C구역', NULL, NULL, NULL, '6열', 1, 9),
        (110, '3층 C구역', NULL, NULL, NULL, '7열', 1, 9),
        (111, '3층 C구역', NULL, NULL, NULL, '8열', 1, 9),
        (112, '3층 좌측 S구역', NULL, NULL, NULL, 'S열', 1, 6),
        (113, '3층 우측 S구역', NULL, NULL, NULL, 'S열', 1, 6)
     ) AS d(ord, zone_name, r1, r2, suffix, row_name, n1, n2) ON d.zone_name = z.name
CROSS JOIN LATERAL generate_series(COALESCE(d.r1, 1), COALESCE(d.r2, 1)) AS g1(rn)
CROSS JOIN LATERAL generate_series(d.n1, d.n2) AS g2(sn)
WHERE v.name = '충무아트센터 대극장';

-- 총 좌석 수는 만든 좌석을 세서 넣는다. 이 공연장 것만 갱신해서 다른 공연장의 값을 건드리지 않는다.
UPDATE venue v
SET total_seats = (SELECT COUNT(*) FROM venue_seat s WHERE s.venue_id = v.id)
WHERE v.name = '충무아트센터 대극장';
