-- 비밀번호를 비교하기 전에 시도 한 번을 예약한다. 확인과 증가를 한 번에 해야 동시 요청이 모두 "0회"를 보고 통과하지 못한다.
-- KEYS[1] 실패 횟수 키
-- ARGV[1] 잠그는 실패 횟수, ARGV[2] 잠금 시간(초)
-- 이미 잠겼으면 -1, 아니면 올린 횟수를 돌려준다.
-- 첫 시도에서 만료를 걸어 그 시간 안의 실패만 세고, 잠기는 순간 만료를 다시 걸어 그때부터 잠금 시간을 센다.
-- 세기와 만료 설정을 한 번에 해야 둘 사이에 앱이 죽어도 만료 없는 키(영원한 잠금)가 남지 않는다.
local current = tonumber(redis.call('GET', KEYS[1]) or '0')
if current >= tonumber(ARGV[1]) then
	return -1
end
local count = redis.call('INCR', KEYS[1])
if count == 1 or count == tonumber(ARGV[1]) then
	redis.call('EXPIRE', KEYS[1], ARGV[2])
end
return count
