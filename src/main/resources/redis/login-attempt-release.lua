-- 예약한 시도를 되돌린다. 비밀번호는 맞았는데 다른 사유로 막힌 경우처럼 무차별 대입이 아닌 시도에 쓴다.
-- 그냥 DECR 하면 그사이 키가 만료됐을 때 만료 없는 -1 키가 생겨서, 키가 있을 때만 줄이고 0 이하면 지운다.
-- KEYS[1] 실패 횟수 키
if redis.call('EXISTS', KEYS[1]) == 1 and redis.call('DECR', KEYS[1]) <= 0 then
	redis.call('DEL', KEYS[1])
end
return 1
