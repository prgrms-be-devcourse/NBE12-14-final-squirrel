# 4부. 예매·결제 영역 (예매 · 예매 좌석 · 결제 · 환불)

> 이 부에서 다루는 테이블은 **4개**입니다. 사용자가 좌석을 고르고 돈을 내는 흐름이 전부 여기서 일어납니다.
> `booking`, `booking_seat`, `payment`, `refund`
>
> 읽고 나면 알게 되는 것
> - 좌석을 고르고 결제가 끝날 때까지 어떤 테이블이 어떤 순서로 바뀌는지
> - 왜 예매 좌석에 구역·열·번호·가격을 **복사**해 두는지
> - 결제가 실패하거나 취소(전체·일부)할 때 무엇이 일어나는지

**컬럼 표 읽는 법**: 금색 열쇠 = **PK**, 분홍색 열쇠 = **FK**. 타입은 자바 기준(`jsonb`는 PostgreSQL의 JSON 컬럼), NULL은 "비워 둬도 되는지"입니다. 테이블 그림은 이미지(`p4-*.png`)로도 있습니다.

---

## 4-1. 큰 그림: 네 테이블의 역할

| 테이블 | 한 줄 설명 | 비유 |
|---|---|---|
| `booking` | 한 번의 예매 (누가, 어느 회차를, 총 얼마에) | 주문서 |
| `booking_seat` | 그 예매에 포함된 좌석 한 자리 한 자리 | 주문서의 상품 줄 |
| `payment` | 토스에 결제를 요청하고 승인받은 기록 | 카드 영수증 |
| `refund` | 돈을 돌려준 기록 | 환불 영수증 |

```
좌석 선택 ─→ [한 트랜잭션] 사용자별 매수 검사 → schedule_seat 임시 점유 (3부)
                          → booking(PENDING) + booking_seat
          ─→ 결제 준비 ─→ payment(READY)
          ─→ 토스 결제창
          ─→ 승인 성공 ─→ payment(DONE), booking(PAID), schedule_seat(SOLD)
```

**Q. 왜 `booking`과 `payment`가 따로인가요?**

결제는 **여러 번 시도**할 수 있기 때문입니다. 카드 한도 초과로 실패한 뒤 다른 카드로 다시 결제하면 예매는 하나인데 결제 기록은 둘입니다. 그래서 `booking : payment = 1 : N`입니다.

**Q. 왜 `refund`를 따로 두나요?**

환불은 **성공할 수도 실패할 수도 있고, 여러 번 일어날 수 있기** 때문입니다. 공연이 취소되면 수백 건을 한꺼번에 환불하는데 그중 일부가 실패할 수 있고, 관리자가 실패 건만 다시 처리해야 합니다. 환불 상태를 예매에 섞으면 "취소는 됐는데 환불은 안 된" 상태를 표현하기 어렵습니다.

---

## 4-2. 예매: `booking`

**예매** · `booking`

| 키 | 한글명 | 컬럼 | 타입 | NULL | 설명 |
|---|---|---|---|---|---|
| PK | 예매 번호 | `id` | Long | NOT NULL | 내부용 번호 |
|  | 예매 번호(노출용) | `booking_no` | String | NOT NULL | 날짜+랜덤. 예: 20261109KCZB03R. 중복 불가 |
| FK | 예매자 | `user_id` | Long | NOT NULL | (user_member) |
| FK | 회차 번호 | `schedule_id` | Long | NOT NULL | 어느 회차의 예매인지 (performance_schedule) |
| FK | 공연 번호 | `performance_id` | Long | NOT NULL | 그 회차가 속한 공연 (performance). 예매 때 복사해 둠. 공연 단위 매수 검사·조회용 |
| FK | 사업체 번호 | `business_id` | Long | NOT NULL | 그 공연의 사업체 (seller_business). 예매 때 공연에서 복사해 둠. 판매자의 사업체 전체 예매 목록을 공연 조인 없이 최신순으로 읽으려는 것. 공연의 사업체는 바뀌지 않아 어긋나지 않음 (V22) |
|  | 상태 | `status` | enum | NOT NULL | PENDING 결제 대기 / PAID 결제 완료 / PARTIAL_CANCELED 일부 취소 / CANCELED 전체 취소 / EXPIRED 시간 초과 |
|  | 수령 방법 | `receive_type` | enum | NOT NULL | ONSITE 현장 / DELIVERY 배송 (예매자가 선택). 좌석을 점유할 때는 기본값(공연이 BOTH면 ONSITE)을 넣고, 결제 준비 때 확정 |
|  | 주문자 이름 | `orderer_name` | String | NOT NULL | 예매 시점 값을 복사(스냅샷) |
|  | 주문자 연락처 | `orderer_phone` | String | NOT NULL | 스냅샷 |
|  | 주문자 이메일 | `orderer_email` | String | NOT NULL | 스냅샷 |
|  | 받는 사람 | `recipient_name` | String | NULL | 배송일 때만 |
|  | 받는 사람 연락처 | `recipient_phone` | String | NULL | 배송일 때만 |
|  | 배송 주소 | `recipient_address` | String | NULL | 배송일 때만 |
|  | 택배사 | `carrier` | String | NULL | 판매자가 발송 처리할 때 입력 |
|  | 송장번호 | `tracking_no` | String | NULL | 판매자가 발송 처리할 때 입력 |
|  | 발송 일시 | `shipped_at` | LocalDateTime | NULL | 처음 송장을 넣은 시각. 송장을 고쳐도 바뀌지 않음. 택배사·송장번호·발송 일시는 셋 다 비거나 셋 다 있고, 있으면 배송 예매만 (CHECK `ck_booking_shipment`, 2026-11-27 설계) |
|  | 티켓 금액 | `ticket_amount` | Integer | NOT NULL | 좌석 가격 합계 |
|  | 예매 수수료 | `booking_fee_amount` | Integer | NOT NULL | 좌석 수 x 공연의 예매 수수료 |
|  | 총 결제 금액 | `total_amount` | Integer | NOT NULL | 티켓 금액 + 예매 수수료 (최초 금액, 취소해도 바뀌지 않음) |
|  | 취소 규정 스냅샷 | `cancel_policy_snapshot` | jsonb | NOT NULL | 예매 시점의 취소 규정 구간을 통째로 복사 |
|  | 결제 제한 시각 | `expires_at` | LocalDateTime | NOT NULL | 좌석 점유 시작 + 7분 |
|  | 전체 취소 일시 | `canceled_at` | LocalDateTime | NULL | 전부 취소됐을 때만 |
|  | 생성일 | `created_at` | LocalDateTime | NOT NULL |  |
|  | 수정일 | `updated_at` | LocalDateTime | NOT NULL |  |

**Q. 예매 상태는 어떻게 흘러가나요?**

```
PENDING ──결제 성공──→ PAID ──일부 좌석 취소──→ PARTIAL_CANCELED ──나머지도 취소──→ CANCELED
   │                    └────────전체 취소───────────────────────────────────────────→ CANCELED
   └──7분 지나도 결제 안 함──→ EXPIRED
```

| 값 | 의미 |
|---|---|
| `PENDING` | 좌석을 잡고 결제를 기다리는 중 |
| `PAID` | 결제 완료 |
| `PARTIAL_CANCELED` | 일부 좌석만 취소됨 |
| `CANCELED` | 전체 취소됨 |
| `EXPIRED` | 결제 제한 시간(7분)이 지나 무효 |

처음 설계에 있던 `REFUND_FAILED`는 뺐습니다. **환불의 성공·실패는 `refund`가 가지므로** 예매 상태에는 섞지 않습니다.

**Q. `booking_no`는 왜 `id`와 따로 있나요?**

`id`는 DB 내부 번호라 외부에 보여주면 번호를 바꿔 가며 남의 예매를 조회하려는 시도가 쉬워집니다. 사용자에게 보이는 번호는 날짜 + 랜덤(`20261109KCZB03R`)으로 만들어 따로 둡니다.

**Q. 주문자 이름·연락처는 `user_member`에 있는데 왜 또 저장하나요?**

예매 시점의 값을 **복사(스냅샷)**해 두는 것입니다. 나중에 회원이 번호를 바꾸거나 탈퇴해도 "그때 예매할 때 쓴 연락처"가 남아 있어야 하고, 판매자와 관리자가 문의 대응에 쓰기 때문입니다.

**Q. `performance_id`는 `schedule_id`로 알 수 있는데 왜 또 저장하나요?**

예매 → 회차 → 공연으로 조인해야 공연을 알 수 있습니다. 1인 최대 매수 검사(4-7)와 판매자의 공연별 예매 목록이 모두 "공연 단위"로 조회해서, 조인을 한 번 줄이려고 예매 때 복사해 둡니다. 예매가 속한 공연은 바뀌지 않으므로 어긋날 일이 없습니다.

**Q. 총 금액은 취소하면 줄어드나요?**

줄어들지 않습니다. `total_amount`는 **처음 결제한 금액**입니다. 얼마가 환불됐는지는 `refund`를 합쳐서 알 수 있습니다. 원본 금액이 변하지 않아야 기록이 헷갈리지 않습니다.

**Q. 취소 규정을 JSON 컬럼(`jsonb`)에 통째로 저장하는 게 좋은 선택인가요?**

이 경우에는 좋은 선택입니다.

- 그 값은 **읽기만 하고 검색하거나 부분 수정하지 않습니다.** 환불 계산 때 꺼내서 쓰기만 합니다.
- 판매자가 나중에 규정을 바꿔도 **이미 한 예매는 예매 당시 규정**이 적용되어야 합니다.
- 구간 테이블을 또 만들어 복사하면 테이블과 조회가 늘어납니다.

```json
[
  { "daysFrom": 7, "daysTo": null, "feeRate": 0,  "cancelable": true },
  { "daysFrom": 3, "daysTo": 6,    "feeRate": 10, "cancelable": true },
  { "daysFrom": 1, "daysTo": 2,    "feeRate": 20, "cancelable": true },
  { "daysFrom": 0, "daysTo": 0,    "feeRate": 0,  "cancelable": false }
]
```

단점은 구간 구조를 나중에 바꾸면 옛 JSON은 옛 모양이라는 점인데, 읽는 코드가 필드가 없을 때를 처리하면 됩니다.

**Q. 배송은 어떻게 저장하나요?**

`booking`의 일반 컬럼(받는 사람, 연락처, 주소, 택배사, 송장번호)에 저장합니다. **배송 테이블은 만들지 않습니다.** 판매자가 발송 처리할 때 택배사와 송장번호를 입력하고, 사용자 화면은 택배사의 배송 조회 주소에 송장번호를 붙여 연결합니다. 택배사 조회 주소 형식은 바뀔 수 있어서 설정으로 관리합니다. (확장: 배송 테이블, 배송 상태 추적)

발송 처리는 단건 입력과, 배송 대상을 내려받아 송장을 채운 파일을 한 번에 올리는 일괄 입력을 함께 둡니다. 발송 일시(`shipped_at`)로 "아직 보내지 않은 예매"를 가립니다. CHECK에 예매 상태 조건은 넣지 않습니다. 발송한 뒤에도 회차·공연 취소로 전체 취소될 수 있어서, 상태는 발송 처리의 상태 조건부 UPDATE가 맡습니다. (`api-spec` SLR-40~42, 2026-11-27 설계)

---

## 4-3. 예매 좌석: `booking_seat`

**예매 좌석** · `booking_seat`

| 키 | 한글명 | 컬럼 | 타입 | NULL | 설명 |
|---|---|---|---|---|---|
| PK | 예매 좌석 번호 | `id` | Long | NOT NULL |  |
| FK | 예매 번호 | `booking_id` | Long | NOT NULL | (booking) |
| FK | 판매 좌석 번호 | `schedule_seat_id` | Long | NULL | 끝난 회차의 좌석을 지워도 번호는 남아서 없는 좌석을 가리킴 (schedule_seat) |
|  | 구역명 | `zone_name` | String | NOT NULL | 스냅샷. 예: F2구역 |
|  | 열 | `row_label` | String | NOT NULL | 스냅샷. 예: 9열 |
|  | 좌석 번호 | `seat_number` | String | NOT NULL | 스냅샷. 예: 6 |
|  | 등급 | `grade_name` | String | NOT NULL | 스냅샷. 예매할 때의 등급 코드(3부 3-4, 예: R). 화면 이름은 프론트가 정함 |
|  | 좌석 가격 | `price` | Integer | NOT NULL | 스냅샷 |
|  | 예매 수수료 | `booking_fee` | Integer | NOT NULL | 스냅샷. 좌석 1장당 |
|  | 활성 여부 | `active` | Boolean | NOT NULL | 취소하면 false |
|  | 취소 일시 | `canceled_at` | LocalDateTime | NULL | 이 좌석을 취소한 시각 |
|  | 취소 수수료 | `cancel_fee` | Integer | NULL | 이 좌석 취소 때 계산한 수수료 |
| FK | 환불 번호 | `refund_id` | Long | NULL | 이 좌석을 취소하며 만든 환불 (refund) |

**Q. 구역명·열·번호·가격을 왜 또 저장하나요?**

원본(`schedule_seat`)이 없어져도 **"내가 어떤 좌석을 얼마에 샀는지"가 남아 있어야** 하기 때문입니다. 3부에서 정한 대로 끝난 회차의 판매 좌석은 일정 기간 뒤 삭제합니다. 그래서 `schedule_seat_id`는 **비어 있을 수 있게(NULL 허용)** 두고, 필요한 값은 이 테이블이 직접 갖습니다.

**Q. `active`는 뭔가요?**

취소된 좌석은 `false`가 됩니다. 취소된 좌석은 다시 `AVAILABLE`이 되어 **다른 사람에게 팔릴 수 있어서**, `schedule_seat_id`에 단순 UNIQUE를 걸 수 없습니다. 대신 **"활성인 예매 좌석만" 유일하도록** 부분 UNIQUE 인덱스를 겁니다.

```sql
CREATE UNIQUE INDEX uq_booking_seat_active
  ON booking_seat (schedule_seat_id) WHERE active;
```

이 인덱스가 **같은 좌석이 두 사람에게 동시에 팔리는 사고를 DB가 마지막으로 막아 주는 장치**입니다. (락이 뚫려도 여기서 걸립니다)

**Q. 부분 취소는 어떻게 표현하나요?**

예매 한 건에 좌석 3개가 있는데 1개만 취소하면, 그 좌석 행만 `active=false`, `canceled_at`, `cancel_fee`, `refund_id`가 채워집니다. 나머지 2개는 그대로 `active=true`입니다. 환불은 취소한 좌석 묶음마다 `refund` 1행이 생깁니다.

---

## 4-4. 결제: `payment`

**결제** · `payment`

| 키 | 한글명 | 컬럼 | 타입 | NULL | 설명 |
|---|---|---|---|---|---|
| PK | 결제 번호 | `id` | Long | NOT NULL |  |
| FK | 예매 번호 | `booking_id` | Long | NOT NULL | (booking). 결제 시도가 여러 번일 수 있음 |
|  | 주문 ID | `order_id` | String | NOT NULL | 토스에 보내는 orderId. 중복 불가. 승인 요청이 두 번 처리되지 않게 하는 키로도 씀 |
|  | 결제 키 | `payment_key` | String | NULL | 승인을 시작할 때 승인 요청에 온 값을 넣고, 승인에 성공하면 토스가 준 값으로 다시 씀. 결제 보정이 이 키로 토스에 조회함(5부 5-2 ②). 중복 불가 |
|  | 결제 수단 | `method` | String | NULL | 카드, 간편결제 등 (승인 후 기록) |
|  | 결제 금액 | `amount` | Integer | NOT NULL | 서버가 계산한 금액 |
|  | 상태 | `status` | enum | NOT NULL | READY 준비 / PROCESSING 토스에 승인 요청 중 / DONE 승인 / FAILED 실패 / PARTIAL_CANCELED 일부 환불 / CANCELED 전액 환불 |
|  | 실패 사유 | `fail_reason` | String | NULL |  |
|  | 승인 일시 | `approved_at` | LocalDateTime | NULL |  |
|  | 승인 시작 일시 | `processing_started_at` | LocalDateTime | NULL | 토스에 승인을 요청하기 직전 시각(V23). 결제 보정 작업이 "승인을 시작한 지 오래된 결제"를 고르는 데 쓴다. 준비한 시각(`created_at`)으로 재면 방금 승인을 시작한 결제를 오래된 것으로 오해한다 |
|  | 생성일 | `created_at` | LocalDateTime | NOT NULL |  |

**Q. 결제는 어떤 순서로 이루어지나요? (토스페이먼츠)**

1. 결제 준비 때 서버가 `payment`(`READY`)를 만듭니다. (`booking`과 `booking_seat`는 좌석을 점유할 때 이미 만들어져 있습니다.) 이때 **금액은 서버가 계산**하고 `order_id`를 발급합니다. 같은 예매에 준비 건(`READY`)이 이미 있으면 새로 만들지 않고 그것을 돌려줍니다. (새로고침해도 주문 ID가 늘어나지 않게 하려는 것이고, 같은 예매의 요청은 예매 단위 분산락으로 한 번에 하나씩 처리합니다) 이전 시도가 `FAILED`일 때만 `order_id`의 일련번호를 올려 새로 만듭니다.
2. 프론트가 토스 결제창을 열고, 사용자가 결제합니다.
3. 결제창이 성공하면 `paymentKey`, `orderId`, `amount`를 들고 돌아옵니다.
4. 서버가 먼저 **결제 제한 시각(`expires_at`)이 지나지 않았는지**, **금액이 내가 계산한 금액과 같은지** 확인합니다. (클라이언트가 보낸 금액을 그대로 믿으면 안 됩니다) 이미 지났으면 **토스를 호출하지 않고** 거절합니다. 토스는 승인 API를 호출하기 전에는 돈을 빼지 않으므로 돈이 나가지 않습니다.
5. 통과하면 **한 트랜잭션**으로 `payment`=`PROCESSING`으로 바꾸고 요청에 온 `paymentKey`를 저장하고(응답을 잃으면 보정이 이 키로 조회합니다), `booking.expires_at`과 `schedule_seat.held_until`을 **지금 + 2분**으로 늘립니다. 토스를 부르는 도중에 7분이 지나 스케줄러가 좌석을 풀어 버리면 돈은 나갔는데 좌석이 다른 사람에게 팔릴 수 있기 때문입니다. 연장은 **남은 시간이 2분보다 짧을 때만** 하고, **예매당 한 번만** 합니다. (승인을 시작했다 실패하고 다시 시작하기를 반복해서 좌석을 계속 잡는 것을 막으려는 것입니다. 이미 승인을 시도한 `payment`가 있는 예매는 연장하지 않습니다)
6. 트랜잭션 **밖에서** 토스에 **결제 승인**을 요청합니다. (외부 호출은 DB 트랜잭션 밖에서 합니다)
7. 승인에 성공하면 `payment`=`DONE`, `booking`=`PAID`, 좌석=`SOLD`로 바꿉니다. **이 세 가지는 한 트랜잭션**입니다.
8. 실패하면 `payment`=`FAILED`와 사유를 기록합니다. 좌석 점유는 연장된 시간까지 유지되고 지나면 풀립니다. 서버가 죽어서 `PROCESSING`으로 오래 남은 건은 스케줄러가 토스에 조회해서 확정합니다. (5부)

토스 호출은 `PaymentGateway` 인터페이스 뒤에 두고, 설정(`app.payment.gateway`)으로 실제 토스(`toss`)와 Mock(`mock`)을 고릅니다. (2026-11-17 변경: 처음에는 Mock으로 흐름만 만든 뒤 토스로 바꾸기로 했지만, 토스 테스트 키가 공통 키라 바로 실제 토스 테스트 연동으로 만들었습니다. Mock은 키 없이 로컬·테스트에서 흐름을 돌리고 거절·통신 오류 같은 실패 상황을 만드는 데 남겨 둡니다.)

- **승인 요청의 결과는 둘로 나눕니다.** 토스가 4xx로 거절하면 결제를 `FAILED`로 기록하고 사용자에게 사유를 알립니다. 통신 오류·시간 초과·5xx처럼 **승인됐는지 모르는 경우는 실패로 단정하지 않고 `PROCESSING`으로 남기고** 5분 보정 작업이 토스에 조회해서 확정합니다. 실패로 단정하면 돈은 나갔는데 우리 쪽은 실패로 기록되기 때문입니다.
- 토스 승인 요청에는 주문 ID를 멱등키(`Idempotency-Key`)로 보내, 같은 요청을 다시 보내도 두 번 승인되지 않게 합니다.
- 7단계(`DONE`·`PAID`·`SOLD`)에서는 락을 다시 잡지 않습니다. `PROCESSING` 상태가 같은 결제의 다른 승인 요청을 막고 있고, 락 대기에 실패하면 돈이 나간 뒤에 사용자가 409를 받게 되기 때문입니다.
- **일시중지한 회차는 결제할 수 없습니다.** (2026-11-27 설계) 예매의 회차가 `PAUSED`면 1단계(결제 준비)와 5단계(승인 시작)에서 거절합니다(`BOOKING012`. 화면은 알린 뒤 공연 상세로 보냅니다). 판매자가 "지금부터 중지"를 누른 뒤에는 돈이 들어오면 안 되기 때문입니다. 5단계 전에 거절하므로 토스를 부르지 않고 점유도 늘리지 않으며, 좌석은 만료까지 잡힌 채 남아 그 안에 재개하면 다시 결제할 수 있습니다. 중지 전에 `PROCESSING`이 된 결제는 그대로 완료하고 보정 작업도 확정합니다. 승인 시작과 중지가 밀리초 단위로 겹치는 경우는 막지 않습니다. (감수. 막으려면 회차 행 잠금이 필요) 판매 종료 시각이 지난 점유의 결제는 지금처럼 허용합니다.

**Q. 결제 수단은 어떻게 하나요?**

토스 결제창에 맡깁니다. 어떤 수단으로 결제했는지는 승인 후 `method`에 기록만 합니다.

---

## 4-5. 환불: `refund`

**환불** · `refund`

| 키 | 한글명 | 컬럼 | 타입 | NULL | 설명 |
|---|---|---|---|---|---|
| PK | 환불 번호 | `id` | Long | NOT NULL |  |
| FK | 결제 번호 | `payment_id` | Long | NOT NULL | 환불할 결제 (payment) |
| FK | 예매 번호 | `booking_id` | Long | NOT NULL | (booking) |
|  | 환불 금액 | `amount` | Integer | NOT NULL | 이번 환불로 돌려주는 금액 |
|  | 환불 사유 종류 | `reason_type` | enum | NOT NULL | USER_CANCEL 본인 취소 / PERFORMANCE_CANCEL 공연 취소 / POSTPONE_CANCEL 연기로 인한 취소 / ADMIN 관리자 처리 |
|  | 상세 사유 | `reason_detail` | String | NULL |  |
|  | 중복 방지 키 | `idempotency_key` | String | NOT NULL | 환불 행을 만들 때 정하는 UUID. 토스 요청 헤더(`Idempotency-Key`)로 보냄. 중복 불가 |
|  | 상태 | `status` | enum | NOT NULL | REQUESTED 요청됨 / PROCESSING 토스에 요청 중 / DONE 완료 / FAILED 실패 |
|  | 재시도 횟수 | `retry_count` | Integer | NOT NULL | 자동 재시도 3회까지 |
|  | 실패 사유 | `fail_reason` | String | NULL |  |
|  | 요청 일시 | `requested_at` | LocalDateTime | NOT NULL |  |
|  | 완료 일시 | `completed_at` | LocalDateTime | NULL |  |
|  | 마지막 시도 일시 | `last_attempted_at` | LocalDateTime | NOT NULL | 마지막으로 토스에 보낸 시각. 재시도 스케줄러가 이 시각 기준으로 5분이 지난 환불만 다시 보냄 |

**Q. 환불 금액은 어떻게 계산하나요?**

취소하는 시점의 남은 일수로 `booking.cancel_policy_snapshot`의 구간을 찾아 수수료율을 적용합니다.

```
좌석별 취소 수수료 = 좌석 가격 × 수수료율(%)        (원 단위 절사)
환불 금액 = Σ(좌석 가격 − 취소 수수료) + Σ(예매 수수료)
```

- 예매 수수료(`booking_fee`)는 **취소 시 돌려줍니다.** 부분 취소면 **취소한 좌석 몫만** 돌려줍니다. 예매 수수료가 좌석 1장당 붙기 때문입니다. (임시 정책, 서비스 정책에 따라 바꿀 수 있습니다)
- **남은 일수는 달력 날짜 차이로 셉니다.** (한국 시간 기준, 연기되면 바뀐 시작 일시) 공연 11/30 19시를 11/27 23시에 취소하면 3일 전입니다. 시간으로 세면 68시간이라 2일 전이 되어, 규정표("3·4·5·6일 전")를 읽은 사용자의 예상과 수수료가 달라집니다. (2026-11-24)
- 회차가 이미 시작했으면 규정과 상관없이 사용자 취소를 막습니다. 연기 무료 취소 대상은 당일이거나 원래 일시가 지났어도 0%로 취소할 수 있고, 새 일정이 미정인 동안은 마감이 없습니다. 이때 환불 사유 종류는 `POSTPONE_CANCEL`입니다. (2026-11-27)
- **연기 무료 취소, 공연 취소, 판매자 취소**는 취소 수수료를 **0%**로 합니다. (연기 무료 취소 대상인지 판단하는 규칙은 3부 "연기가 생기면 어떤 테이블이 바뀌나요?"에 있습니다.)
- 취소 수수료 `cancelable=false` 구간(당일)에는 사용자 취소를 막습니다.

**Q. 환불이 실패하면요?**

- 예매 취소는 그대로 끝나고(좌석 취소는 이미 커밋됨) `refund.status`=`FAILED`와 실패 사유(`fail_reason`)를 남깁니다. 사용자에게는 200과 함께 환불 상태 `FAILED`를 알려 줍니다. (API 명세 BKG-06)
- 자동으로 **3회까지 재시도**(`retry_count`)합니다. 재시도 스케줄러가 1분마다 마지막 시도 후 5분이 지난 환불을 같은 멱등키로 다시 보냅니다. (5부 5-2 ③)
- 그래도 실패하면 관리자 화면에서 수동으로 다시 처리합니다. (5부)

**Q. `idempotency_key`와 `PROCESSING`은 왜 있나요?**

토스에 환불을 요청했는데 응답이 오기 전에 서버가 죽거나 시간 초과가 나면, 우리는 **환불이 됐는지 모릅니다.** 그냥 다시 요청하면 **이중 환불**이 될 수 있습니다.

- 환불 행을 만들 때 UUID를 `idempotency_key`로 정해 두고, 토스에 요청할 때 항상 **같은 키**를 헤더로 보냅니다. 같은 키로 다시 요청해도 토스가 중복 처리하지 않습니다. 단 토스 멱등키는 **처음 요청한 날부터 15일만** 유효합니다(토스 공식 문서, 2026-11-25 확인). 그래서 15일이 지난 환불은 관리자 재처리(ADM-06)를 막습니다.
- 요청을 보내기 직전에 상태를 `PROCESSING`으로 바꿉니다. 서버가 죽은 뒤 `PROCESSING`인 채 오래 남은 건은 스케줄러가 토스에 조회해서 `DONE`이나 `FAILED`로 확정합니다. (5부)

---

## 4-6. 핵심 흐름 정리

### ① 예매하기 (정상)

| 순서 | 일어나는 일 | 바뀌는 테이블 |
|---|---|---|
| 1 | 좌석 선택 → 점유 요청 (**한 트랜잭션**, 4-7 참고) | 사용자별 매수 검사 → `schedule_seat`: `AVAILABLE` → `HELD`, `held_by`, `held_until` = 지금 + 7분 → `booking`(PENDING, `expires_at`, `performance_id`), `booking_seat`(스냅샷) **추가** |
| 2 | 결제 준비 | 수령 방법·배송지 확정, `payment`(READY) **추가** |
| 3 | 결제 승인 | 시작 때 `payment` → PROCESSING, 만료 시각 2분 연장(예매당 한 번). 토스 승인 성공 후 `payment` → DONE, `booking` → PAID, `schedule_seat` → SOLD (한 트랜잭션, 4-4) |

### ② 결제하지 않고 7분이 지남

| 일어나는 일 | 바뀌는 테이블 |
|---|---|
| 스케줄러(1분마다, 주기는 설정값)가 만료된 점유를 정리 | `schedule_seat`: `HELD` → `AVAILABLE`, `held_by`·`held_until` 비움 |
| 예매 만료 처리 | `booking` → EXPIRED, `booking_seat.active` → false, `payment` → FAILED 또는 그대로 |
| 단, 승인 중(`PROCESSING`) 결제가 있는 예매는 건너뜀 | 결제 보정이 결과를 확인할 때까지 그대로 둠. 승인 시작 뒤 1시간이 지나면 건너뛰지 않음 (5부 5-2 ①) |

### ③ 일부 좌석 취소 (3장 중 1장)

| 순서 | 일어나는 일 | 바뀌는 테이블 |
|---|---|---|
| 1 | 규정 스냅샷으로 수수료 계산 | (읽기만) |
| 2 | 그 좌석 취소 처리 | `booking_seat`: `active` → false, `canceled_at`, `cancel_fee`, `refund_id` |
| 3 | 좌석을 되돌림 | `schedule_seat`: `SOLD` → `AVAILABLE` |
| 4 | 토스에 **부분 취소** 요청 | `refund` 1행 추가 → 성공 시 DONE |
| 5 | 상태 갱신 | `payment` → PARTIAL_CANCELED, `booking` → PARTIAL_CANCELED |

마지막 남은 좌석까지 취소하면 `booking`은 `CANCELED`, `payment`는 `CANCELED`가 됩니다.

### ④ 공연 취소·연기 무료 취소

판매자가 회차를 취소하면 그 회차의 `PAID`/`PARTIAL_CANCELED` 예매 전부에 대해 **수수료 0%로 환불**을 만듭니다. 취소 요청이 아니라 스케줄러가 만들고 예매·좌석은 **환불에 성공한 뒤에** 취소로 바뀝니다. 취소 요청 뒤부터 그 회차의 결제와 직접 취소는 막힙니다. (5부 5-2 ④) 연기는 3부 흐름대로 사용자가 직접 취소할 때 개별 환불(`POSTPONE_CANCEL`)이 생깁니다.

---

## 4-7. 같이 알아둘 것

**Q. 동시에 같은 좌석을 눌러도 안 꼬이는 이유는?**

동시성을 제어하는 방법은 **Redis 분산락 하나**입니다. (2026-11-17 변경: 기본 방어를 DB 행 잠금(`FOR UPDATE`)에서 Redis 분산락으로 바꿨습니다. 멘토 피드백에 따라 여러 방식을 겹치지 않고 하나로 정리했습니다)

**분산락**: 좌석별 락(`seat:{scheduleSeatId}`)과 사용자·공연별 락(`user-performance:{userId}:{performanceId}`)을 잡습니다. 서버가 여러 대여도 같은 Redis의 락을 보므로 어느 서버로 요청이 와도 한 번에 한 요청만 들어갑니다. 락을 먼저 잡고 **그 안에서** DB 트랜잭션을 열어 커밋한 **뒤에** 풉니다.

아래 두 가지는 동시성 제어 방식이 아니라 **데이터가 틀어지지 않게 하는 DB의 장치**입니다. 별도의 방어층으로 세지 않습니다.
- **상태 조건이 있는 UPDATE**: 좌석을 `HELD`로 바꾸는 쿼리 자체가 `UPDATE schedule_seat SET status = 'HELD', ... WHERE id IN (...) AND status = 'AVAILABLE'`입니다. 갱신된 행 수가 요청한 좌석 수와 다르면 실패시킵니다.
- **부분 UNIQUE 인덱스**(`uq_booking_seat_active`): 스키마 제약이라 코드가 늘지 않습니다.

Redis 락이 만료되거나 Redis에 장애가 나도 이 둘이 중복 판매를 막아 주지만, 발표나 설명에서 동시성 제어는 분산락 하나로 말합니다.

`SELECT ... FOR UPDATE`와 `version` 낙관적 락은 쓰지 않습니다. (`version` 컬럼은 남겨 둡니다)

**Q. 왜 DB 잠금이 아니라 Redis 락인가요?**

DB 행 잠금은 인기 좌석에 요청이 몰리면 **모두 DB 연결을 잡고 기다립니다.** Redis 락은 DB에 닿기 전에 짧게 기다리다가 못 잡으면 바로 실패(`COMMON004`, 409)시켜서 DB 연결을 아낍니다. 대신 Redis 락은 만료나 장애 때 뚫릴 수 있어서, 상태 조건이 있는 UPDATE와 UNIQUE 인덱스가 안전장치로 남습니다.

**지켜야 할 구현 규칙** (`DistributedLockExecutor`, 코드와 테스트로 고정)
- **락은 트랜잭션 커밋 뒤에 풀려야 합니다.** 커밋 전에 풀리면 다음 요청이 반영되지 않은 값을 읽어 중복이 생깁니다. 그래서 이미 트랜잭션이 열려 있으면 락 실행기가 거부합니다.
- **여러 락은 항상 같은 순서(이름 정렬)로 잡습니다.** 순서가 다르면 두 요청이 서로를 기다리는 데드락이 생깁니다.
- **기다리는 시간은 짧게 둡니다.** 시간 안에 못 잡으면 `COMMON004`로 바로 실패합니다.
- 락을 잡은 서버가 죽으면 10초 뒤 락이 풀리고, 살아 있는 동안은 자동으로 연장됩니다.

**Q. 결제는 됐는데 서버가 죽어서 예매가 `PAID`로 안 바뀌면요?**

토스에서는 결제가 됐는데 우리 DB는 `PENDING`인 상태가 생길 수 있습니다. 그래서 `payment`가 `READY`인 채 오래된 건을 주기적으로 **토스에 조회해서 맞춰 주는 보정 작업**이 필요합니다. (5부에서 문제 상황으로 다룹니다)

### 1인 최대 매수 (공연 전체 누적)

`performance.max_per_person`은 **한 공연의 모든 회차를 합쳐서** 한 사람이 가질 수 있는 좌석 수입니다.

**세는 방법**

```sql
SELECT count(*) FROM booking_seat bs
JOIN booking b ON b.id = bs.booking_id
WHERE b.user_id = :userId AND b.performance_id = :performanceId AND bs.active
```

- `active`인 좌석만 셉니다. 결제 대기(PENDING)와 결제 완료는 포함되고, 취소·만료된 좌석은 `active=false`라서 빠집니다. (취소하면 다시 살 수 있음. **임시 정책**)
- 별도 카운터 컬럼을 두지 않고 **실제 데이터를 셉니다.** 카운터는 빠르지만 취소·만료·스케줄러가 돌 때마다 맞춰야 해서 값이 어긋나기 쉽습니다.
- 좌석 점유와 예매 생성을 한 트랜잭션으로 묶었기 때문에(4-6 ①) 기준이 `booking_seat` 하나로 끝납니다. "점유는 했는데 예매 행은 아직 없는" 좌석이 없습니다.

**동시에 요청하면 뚫립니다**

한도가 4장인 사람이 탭 두 개(또는 매크로)로 동시에 3장씩 요청하면 이렇게 됩니다.

```
요청 A: 현재 0장 → 3장 요청 → 통과        요청 B: 현재 0장 → 3장 요청 → 통과
결과: 6장 확보 (한도 초과)
```

같은 좌석은 부분 UNIQUE 인덱스가 최후로 막아 주지만, "사람별 합계"는 여러 행에 걸친 규칙이라 DB 제약으로 막을 수 없습니다. **사용자·공연 락이 유일한 방어선**입니다.

**점유 요청의 순서** (2026-11-17 변경: DB 잠금 → Redis 분산락)

0. **락을 잡기 전에 입력을 확인합니다.** 좌석 번호가 비었거나 중복이면 400, 요청 매수가 공연의 `max_per_person`보다 크면 바로 거절합니다. 락 이름에 공연 번호가 필요해서 회차와 공연은 락 밖에서 먼저 읽습니다. (읽기만 하고 쓰지 않습니다)
1. **락을 잡습니다.** 사용자·공연 락 1개와 요청한 좌석마다 좌석 락을 `DistributedLockExecutor`로 한꺼번에 잡습니다. 이름순으로 정렬해서 잡으므로 요청마다 순서가 달라 생기는 데드락이 없습니다. **기다리는 시간은 1초**(설정값)이고, 넘으면 `COMMON004`(409)로 바로 실패합니다.
2. **락 안에서 트랜잭션을 엽니다.**
   1. **점유할 수 있는지 확인합니다.** 공연이 공개 상태이고, 지금이 판매 오픈~종료 사이이며, 회차가 `ON_SALE`이고 아직 시작 전이어야 합니다. 좌석은 그 회차의 것이어야 하고 `BLOCKED`·`RESERVED`면 안 됩니다.
   2. 위 쿼리로 현재 활성 매수를 세고, `현재 + 요청 매수 > max_per_person`이면 거절합니다.
   3. 좌석을 `AVAILABLE`일 때만 `HELD`로 바꾸는 **조건부 갱신**을 하고, 갱신된 행 수가 요청 좌석 수와 다르면 실패합니다. 만료된 `HELD`는 **바로 가져가지 않습니다.** 스케줄러(1분)가 `AVAILABLE`로 되돌린 뒤에 잡을 수 있습니다.
   4. `booking`(PENDING)과 `booking_seat`를 만듭니다. 커밋합니다.
3. **커밋 뒤에 락을 풉니다.**

**점유할 때 채우는 값**
- **예매번호**(`booking_no`): `yyyyMMdd` + 영문 대문자·숫자 7자리. (예: `20261109KCZB03R`) 겹치면 `uq_booking_no`가 막아 `COMMON003`이 나가고, 겹칠 확률이 아주 낮아서 재시도 코드는 두지 않습니다.
- **수령 방법**(`receive_type`): 공연이 `BOTH`면 `ONSITE`, 배송만이면 `DELIVERY`, 현장만이면 `ONSITE`. 결제 준비 때 확정합니다.
- **예매 수수료**: 공연의 `booking_fee`를 좌석마다 적용하고, 값이 비어 있으면 0원입니다.
- **취소 규정 스냅샷**: 위 JSON 모양 그대로 `daysFrom`이 큰 구간부터 저장합니다.
- **만료 시각**: 점유 시각 + 7분.

서로 다른 사용자가 서로 다른 좌석을 요청하면 락이 겹치지 않아 병렬로 처리됩니다. 인기 공연에서 병목은 같은 좌석 하나의 락입니다.

**테스트**: 같은 사용자가 스레드 10개로 동시에 요청해도 한도를 넘지 않는 **동시성 테스트**를 만듭니다. 사용자·공연 락을 빼면 이 테스트가 실패한다는 것도 같이 보여 줍니다. (좌석 중복 방지 테스트와 한 쌍) 락 실행기 자체는 "락 안에서 트랜잭션을 열면 값을 잃지 않고, 락 없이 하면 갱신을 덮어쓴다"를 `DistributedLockExecutorTest`로 확인합니다.

**정리: 정책 (임시)**

| 항목 | 정한 값 |
|---|---|
| 취소·만료한 좌석 | 한도에서 빠짐 (취소하면 다시 구매 가능) |
| `max_per_person` 수정 | 예매가 생긴 뒤에는 늘리는 것만 가능 |
| 한 번 요청한 매수 | 요청 매수 자체가 남은 한도를 넘으면 전체 거절 (일부만 잡지 않음) |
| 결제 대기(PENDING) 중인 좌석 | 한도에 포함됨. 한도 안이면 추가 점유 가능 |
| 내가 이미 점유한 좌석을 다시 요청 | `BOOKING000` (409) |
| 만료된 좌석 | 스케줄러(1분)가 풀 때까지 점유 불가. 그 사이 한도 집계에도 남아 있을 수 있음 (최대 1분) |

**조회에 쓰는 인덱스(권장)**

| 용도 | 인덱스 |
|---|---|
| 내 예매 목록 | `booking (user_id, created_at DESC)` |
| 판매자 사업체 전체 예매 목록 | `booking (business_id, created_at DESC, id DESC)` |
| 관리자 전체 예매 목록 | `booking (created_at DESC, id DESC)` |
| 공연별 1인 매수 검사 | `booking (user_id, performance_id)` |
| 회차별 예매 조회 (판매자, 공연 취소 일괄 환불) | `booking (schedule_id, status)` |
| 결제 대기 만료 처리 | `booking (status, expires_at)` |
| 활성 좌석 중복 방지 | UNIQUE `booking_seat (schedule_seat_id)` WHERE active |
| 환불 실패 재처리 | `refund (status)` |

---

## 4-8. 이 영역의 기능과 테이블 연결

| 기능 | 쓰는 테이블 | 핵심 동작 |
|---|---|---|
| 좌석 점유 (예매자) | `schedule_seat`, `booking`, `booking_seat` | 매수 검사 → `HELD` (7분) → PENDING 예매 + 스냅샷 생성 (한 트랜잭션, 4-7) |
| 결제 준비 | `booking`, `payment` | 수령 방법·배송지 확정, READY |
| 결제 승인 (토스) | `payment`, `booking`, `schedule_seat` | 금액 비교 → 승인 → PAID, SOLD (한 트랜잭션) |
| 내 예매 목록·상세 | `booking`, `booking_seat`, `performance_schedule` | 스냅샷 값으로 표시 |
| 예매 취소 (전체·일부) | `booking_seat`, `booking`, `refund`, `payment`, `schedule_seat` | 규정 계산 → 좌석 취소 → 토스 부분 취소 |
| 만료 처리 (스케줄러) | `schedule_seat`, `booking` | HELD, PENDING 정리 |
| 판매자 예매 목록 | `booking`, `booking_seat` | 회차별 조회, 내 사업체 공연만 |
| 배송 처리 (판매자) | `booking` | 배송 대상 내려받기, 택배사·송장번호 입력(단건·일괄), 처음 입력 때 발송 일시 기록. 배송·결제 완료(일부 취소 포함) 예매만 조건부 UPDATE |
| 공연·회차 취소 시 일괄 환불 | `booking`, `refund`, `payment` | 수수료 0% 환불 일괄 생성 |
| 환불 실패 재처리 (관리자) | `refund` | 실패 건 재요청 (5부) |

---

## 4부 요약

- 예매는 **`booking`(주문서) + `booking_seat`(좌석 줄) + `payment`(결제) + `refund`(환불)** 네 테이블이다.
- 좌석을 잡고 **7분** 안에 결제해야 한다. 지나면 점유가 풀리고 예매는 `EXPIRED`다. 좌석 점유와 PENDING 예매 생성은 **한 트랜잭션**이다.
- **1인 최대 매수**는 공연 전체 누적이고, `booking_seat`의 활성 좌석을 세어 검사한다. 동시 요청은 사용자·공연 단위 잠금으로 막는다.
- `booking_seat`는 구역·열·번호·등급·가격을 **복사해서 저장**한다. 그래서 끝난 회차의 판매 좌석을 지워도 기록이 남는다.
- **부분 취소**가 가능하다. 취소한 좌석만 `active=false`가 되고, 환불은 취소 묶음마다 1행이다.
- 취소 규정은 예매 때 **JSON 컬럼으로 복사**해 둔다. 규정이 바뀌어도 이미 한 예매는 그대로다.
- 중복 판매는 **Redis 분산락 하나**로 제어한다. 상태 조건이 있는 UPDATE와 부분 UNIQUE 인덱스는 데이터를 지키는 안전장치다.
- 환불은 `refund`가 상태를 따로 가지며, 실패하면 자동 3회 재시도 후 관리자가 처리한다. 환불마다 **중복 방지 키**를 두어, 응답이 끊겨도 이중 환불이 되지 않게 한다.

다음은 **5부. 감사 로그와 운영 문제 상황** (`audit_log`, 환불 실패 재처리, 결제 불일치 보정 등)입니다.
