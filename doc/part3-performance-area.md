# 3부. 공연 영역 (공연 · 회차 · 등급 · 판매 좌석 · 취소 규정)

> 이 부에서 다루는 테이블은 **10개**입니다. 프로젝트에서 가장 중요한 테이블(`schedule_seat`)이 여기 있습니다.
> `performance`, `performance_image`, `performance_schedule`, `schedule_postponement`, `seat_grade`, `zone_grade`, `schedule_seat`, `cancel_policy`, `cancel_policy_rule`, `common_guide`
>
> 읽고 나면 알게 되는 것
> - 공연 하나가 어떻게 회차, 등급, 판매 좌석으로 펼쳐지는지
> - 판매 상태를 왜 회차에 두는지, 연기가 생기면 어떤 테이블이 바뀌는지
> - 공연 상세 화면이 어떤 테이블을 조합해서 만들어지는지

**컬럼 표 읽는 법**: 열쇠 아이콘은 키입니다. 금색 = **PK**, 분홍색 = **FK**. 타입은 자바 기준이고, NULL은 "비워 둬도 되는지"입니다. 테이블 그림은 이미지(`p3-*.png`)로도 있습니다.

---

## 이 부의 ERD

```mermaid
erDiagram
    PERFORMANCE {
        Long id PK
        Long business_id FK
        Long venue_id FK
        Long created_by FK
        Long cancel_policy_id FK
        String title
        enum genre "CONCERT MUSICAL PLAY CLASSIC ETC"
        Integer age_limit
        Integer running_time
        TEXT cast_info
        String poster_url
        TEXT notice
        TEXT guide
        enum status "DRAFT PUBLISHED CANCELED"
        LocalDateTime sale_open_at
        LocalDateTime sale_close_at
        Integer max_per_person
        enum receive_type "ONSITE DELIVERY BOTH"
        Integer booking_fee
        LocalDateTime created_at
        LocalDateTime updated_at
    }
    PERFORMANCE_IMAGE {
        Long id PK
        Long performance_id FK
        String url
        Integer sort_order
    }
    PERFORMANCE_SCHEDULE {
        Long id PK
        Long performance_id FK
        LocalDateTime start_at
        enum status "ON_SALE PAUSED POSTPONED CANCELED"
        String pause_reason
        String cancel_reason
        LocalDateTime refunds_completed_at "취소 회차의 환불을 마친 시각"
        LocalDateTime seats_generated_at "판매 좌석 생성 시각, NULL이면 아직 안 만듦"
        LocalDateTime seats_purged_at "끝난 회차의 판매 좌석을 지운 시각"
        Integer final_sold_seats "지우기 직전 좌석 수 (final_* 5개)"
        LocalDateTime created_at
        LocalDateTime updated_at
    }
    SCHEDULE_POSTPONEMENT {
        Long id PK
        Long schedule_id FK
        LocalDateTime old_start_at
        LocalDateTime new_start_at
        String reason
        LocalDateTime free_cancel_until
        Long changed_by FK
        LocalDateTime created_at
    }
    SEAT_GRADE {
        Long id PK
        Long performance_id FK
        enum name "VIP R S A B C OP VIEW_LIMITED ALL STANDING VIP_STANDING RESERVED"
        Integer price
    }
    ZONE_GRADE {
        Long id PK
        Long performance_id FK
        Long zone_id FK
        Long grade_id FK "ASSIGNED일 때만 값이 있음"
        enum assignment_status "UNSET ASSIGNED INTENTIONALLY_UNSOLD"
    }
    SCHEDULE_SEAT {
        Long id PK
        Long schedule_id FK
        Long venue_seat_id FK
        Long zone_id FK
        Long grade_id FK
        Integer price
        enum status "AVAILABLE HELD SOLD BLOCKED RESERVED"
        Long held_by FK
        LocalDateTime held_until
        Integer version
        LocalDateTime updated_at
    }
    CANCEL_POLICY {
        Long id PK
        Long business_id FK
        String name
        LocalDateTime created_at
    }
    CANCEL_POLICY_RULE {
        Long id PK
        Long policy_id FK
        Integer days_from
        Integer days_to
        Integer fee_rate
        Boolean cancelable
    }
    COMMON_GUIDE {
        Long id PK
        enum type "BOOKING_GUIDE REFUND_GUIDE"
        TEXT content
        Long updated_by FK
        LocalDateTime updated_at
    }

    PERFORMANCE ||--o{ PERFORMANCE_IMAGE : "이미지"
    PERFORMANCE ||--o{ PERFORMANCE_SCHEDULE : "회차"
    PERFORMANCE ||--o{ SEAT_GRADE : "등급"
    PERFORMANCE ||--o{ ZONE_GRADE : "구역 지정"
    SEAT_GRADE o|--o{ ZONE_GRADE : "등급 (ASSIGNED일 때)"
    PERFORMANCE_SCHEDULE ||--o{ SCHEDULE_POSTPONEMENT : "연기"
    PERFORMANCE_SCHEDULE ||--o{ SCHEDULE_SEAT : "판매 좌석"
    SEAT_GRADE ||--o{ SCHEDULE_SEAT : "등급"
    CANCEL_POLICY ||--o{ CANCEL_POLICY_RULE : "구간"
    CANCEL_POLICY ||--o{ PERFORMANCE : "적용"
    SELLER_BUSINESS ||--o{ PERFORMANCE : "소유"
    VENUE ||--o{ PERFORMANCE : "개최"
    VENUE_ZONE ||--o{ ZONE_GRADE : "구역"
    VENUE_SEAT ||--o{ SCHEDULE_SEAT : "원본"
    ADMIN_MEMBER ||--o{ COMMON_GUIDE : "수정"
```

---

## 3-1. 큰 그림: 공연 하나가 판매 좌석 수천 개로 펼쳐집니다

```
판매자가 공연을 등록한다 ──────────→ performance (+ performance_image)
  └ 등급과 가격을 만든다 ───────────→ seat_grade   (R석 154,000원 ...)
  └ 구역마다 설정 상태와 등급을 정한다 → zone_grade (F2구역 = R석, 의도적 미판매 ...)
  └ 회차를 추가한다 ────────────────→ performance_schedule (11/1 19:00)
       └ 판매 오픈 전날, 공연장 좌석을 복사한다 ─→ schedule_seat (회차 × 좌석 수만큼 행 생성)
```

**Q. 왜 좌석을 회차마다 복사하나요?**

공연장 좌석(`venue_seat`)은 "이 건물에 이런 자리가 있다"는 **원본**입니다. 그런데 팔리는 것은 "11/1 공연의 F2구역 9열 6번"입니다. 같은 자리라도 회차마다 팔렸는지, 가격이 얼마인지가 다릅니다. 그래서 회차마다 원본을 복사해서 **그 회차 전용 판매 좌석**을 만듭니다. (복사하는 시점은 판매 오픈 전날입니다. 3-5 참고) 샘플 공연장(3,022석)이라면 회차 하나에 약 3천 행이 생깁니다.

**Q. 행이 너무 많지 않나요?**

회차 10개면 3만 행입니다. DB에게는 작은 양이고, 대신 "좌석 하나를 잠그고 상태를 바꾼다"가 **행 하나만 다루는 단순한 일**이 되어서 동시성 처리가 쉬워집니다.

---

## 3-2. 공연: `performance`

### performance (공연)

**공연** · `performance`

| 키 | 한글명 | 컬럼 | 타입 | NULL | 설명 |
|---|---|---|---|---|---|
| PK | 공연 번호 | `id` | Long | NOT NULL |  |
| FK | 사업체 번호 | `business_id` | Long | NOT NULL | 공연을 올린 회사 (seller_business) |
| FK | 공연장 번호 | `venue_id` | Long | NOT NULL | 공연이 열리는 공연장 (venue) |
| FK | 등록한 사람 | `created_by` | Long | NOT NULL | 등록한 판매자 계정 (seller_member) |
| FK | 취소 규정 번호 | `cancel_policy_id` | Long | NOT NULL | 적용할 취소 규정 (cancel_policy) |
|  | 공연명 | `title` | String | NOT NULL |  |
|  | 장르 | `genre` | enum | NOT NULL | 콘서트 / 뮤지컬 / 연극 / 클래식 / 기타 |
|  | 관람 연령 | `age_limit` | Integer | NOT NULL | 만 N세 이상. 전체 관람가는 0 |
|  | 러닝타임(분) | `running_time` | Integer | NOT NULL | 회차 시간 겹침 검사에 사용 |
|  | 출연진 | `cast_info` | TEXT | NULL |  |
|  | 포스터 | `poster_url` | String | NOT NULL |  |
|  | 판매자 공지 | `notice` | TEXT | NULL | 이 공연만의 공지 |
|  | 이용 안내 | `guide` | TEXT | NULL | 이 공연만의 안내 |
|  | 상태 | `status` | enum | NOT NULL | DRAFT 작성 중 / PUBLISHED 공개 / CANCELED 공연 취소 |
|  | 판매 오픈 일시 | `sale_open_at` | LocalDateTime | NULL | DRAFT에서는 미설정 가능. PUBLISHED 전 설정 필수. 모든 회차 공통 |
|  | 판매 종료 일시 | `sale_close_at` | LocalDateTime | NULL | DRAFT에서는 미설정 가능. PUBLISHED 전 설정 필수. 모든 회차 공통 |
|  | 1인 최대 매수 | `max_per_person` | Integer | NULL | DRAFT에서는 미설정 가능. PUBLISHED 전 설정 필수 |
|  | 수령 방법 | `receive_type` | enum | NULL | DRAFT에서는 미설정 가능. PUBLISHED 전 설정 필수. ONSITE 현장 / DELIVERY 배송 / BOTH 예매자 선택 |
|  | 예매 수수료 | `booking_fee` | Integer | NULL | DRAFT에서는 미설정 가능. PUBLISHED 전 설정 필수. 티켓 1장당 원. 판매자가 공연마다 설정 |
|  | 생성일 | `created_at` | LocalDateTime | NOT NULL |  |
|  | 수정일 | `updated_at` | LocalDateTime | NOT NULL |  |

판매 오픈·종료 시각, 1인 최대 매수, 수령 방법, 예매 수수료는 `performance`의 일반 필드입니다. 공연 등록·수정 요청에서 함께 관리하며, DRAFT에서는 비워 둘 수 있고 PUBLISHED 전환 시 모두 설정되어 있는지 확인합니다. 별도 판매 정책 저장 API는 두지 않습니다.

**Q. `status`는 왜 3개뿐인가요?**

판매 상태는 **회차**에 두기 때문입니다. 공연에는 "작성 중 / 공개 / 취소"만 있습니다.

| 값 | 의미 |
|---|---|
| `DRAFT` | 판매자가 작성 중. 예매자에게 안 보임 |
| `PUBLISHED` | 공개됨. 예매자 목록에 보임 |
| `CANCELED` | 공연 전체 취소 |

**Q. 공연이나 회차를 없애려면요?** (2026-11-27, SLR-15·16·25)

- **작성 중(`DRAFT`) 공연은 삭제합니다.** 예매자에게 보인 적이 없어 이력을 남기지 않고 딸린 행까지 지웁니다(감사 로그는 남깁니다).
- **공개(`PUBLISHED`) 공연은 취소합니다.** 공연을 `CANCELED`로 남기고, 시작 전이거나 일정 미정인 회차를 취소합니다. 이미 시작한 회차는 그대로 두고, 취소되지 않은 회차가 모두 시작한 공연은 취소할 수 없습니다.
- 회차만 취소할 수도 있습니다(같은 조건). 마지막 회차를 취소해도 공연은 공개로 남습니다.
- 작성 중 공연은 취소하지 않습니다. 그래서 취소 공연은 모두 공개한 적이 있고, 취소 규정 잠금(3-6)이 상태만 봐도 맞습니다.
- 취소와 삭제는 되돌릴 수 없습니다. 취소된 회차의 환불은 5부 5-2 ④의 스케줄러가 합니다.

**Q. 공연은 언제 공개할 수 있나요?**

작성 중(`DRAFT`)인 공연이 아래를 모두 만족할 때만 공개(`PUBLISHED`)할 수 있습니다. 공개하면 되돌릴 수 없습니다.

- 판매 오픈·종료 일시, 1인 최대 매수, 수령 방법, 예매 수수료가 모두 설정되어 있습니다.
- 판매 종료가 지나지 않았고, 판매 오픈까지 **3시간보다 더 남아** 있습니다. (임시) 판매 좌석은 오픈 24시간 전부터 스케줄러가 주기적으로 만드는데, 오픈 직전에 공개하면 판매가 열렸는데 좌석이 없는 틈이 생깁니다. 3시간이면 공개 뒤 오픈 전에 스케줄러가 최소 두 번 돌아 첫 생성이 실패해도 다시 만들 수 있습니다. 스케줄러 주기가 바뀌면 이 값도 다시 정합니다. 값은 설정 `app.performance.publish-lead-time`(기본 3시간)이고, 테스트 환경에서 기다리지 않으려고 줄일 수 있게 했습니다. 규칙은 같습니다.
- 취소되지 않은 회차가 1개 이상이고, 모든 회차가 판매 오픈보다 늦게 시작합니다. 판매 종료는 마지막 회차 시작보다 늦지 않아야 합니다. (판매 종료 뒤에 공연하는 회차는 괜찮습니다)
- 설정하지 않은(`UNSET`) 구역이 없고, 판매할(`ASSIGNED`) 구역이 1개 이상이며, 전석과 다른 등급이 함께 지정되어 있지 않습니다. (아래 3-4)

"판매 예정 / 판매 중 / 판매 종료 / 매진"은 **저장하지 않고 계산**합니다. 판매 오픈 시각 전이면 예정, 공연 시각이 지났으면 종료, 남은 좌석이 0이면 매진입니다. 저장하는 상태가 적을수록 값이 서로 안 맞는 버그가 줄어듭니다.

**Q. 판매 시작일과 1인 최대 매수는 왜 공연에 있고 회차에는 없나요?**

보통 한 공연의 모든 회차가 같은 시각에 오픈하고, 인당 매수도 같기 때문입니다. 회차마다 다르게 할 일이 생기면 그때 확장합니다.

**1인 최대 매수 규칙** (검사 방법은 4부 4-7)
- **공연의 모든 회차를 합친 누적** 기준입니다. 11/1 회차에서 2장, 11/2 회차에서 2장을 사면 합계 4장입니다.
- 취소하거나 만료된 좌석은 빼고 셉니다. (취소하면 그만큼 다시 살 수 있음. 정책은 임시)
- 좌석을 차지한 예매(결제 대기·결제 완료·일부 취소)가 하나라도 있으면 **값을 늘리는 것만** 가능하고 줄일 수는 없습니다. 줄이면 이미 한도를 넘긴 사람이 생기기 때문입니다. 전체 취소·만료된 예매만 있으면 좌석을 차지한 사람이 없어서 줄일 수 있습니다. (위의 취소·만료 제외 기준과 같습니다)

### 공연장 변경 시점

공연장은 `DRAFT`일 때만 변경할 수 있고, `PUBLISHED` 이후에는 바꿀 수 없습니다. 공연장을 바꾸면 새 공연장 기준으로 모든 회차의 시간 충돌을 다시 확인합니다. 공연 단위 등급(`seat_grade`)은 유지하지만, 기존 구역별 등급 설정은 새 공연장에 적용할 수 없으므로 새 공연장의 모든 구역을 `UNSET`으로 초기화하고 다시 설정합니다.

새 공연을 등록할 때도 공연장에 속한 모든 구역에 `UNSET` 행을 만듭니다. V8 마이그레이션은 기존 등급 연결을 `ASSIGNED`로 유지하고, 기존 DRAFT의 미등록 구역은 `UNSET`, 기존 공개·취소 공연의 미등록 구역은 과거 정책에 따라 `INTENTIONALLY_UNSOLD`로 변환합니다.

판매 좌석이 이미 생성된 회차가 있으면 기존 좌석을 **판매자 보류석(`RESERVED`)까지 모두** 삭제하고 취소되지 않은 회차의 `seats_generated_at`을 비워 새 공연장 기준으로 다시 만들게 합니다. `DRAFT` 공연은 예매·점유가 불가능해서 임시 점유(`HELD`)·판매 완료(`SOLD`) 좌석이 있을 수 없고, 보류석은 판매자 자신의 설정이면서 옛 공연장 자리의 복사본이라 새 공연장으로 옮길 수 없습니다. (거부해도 판매자가 직접 보류를 모두 푼 뒤 같은 결과가 될 뿐이어서 막지 않습니다) 이 초기화는 `DRAFT` 공연장 변경에 한하며, 끝난 회차 좌석 정리 규칙과는 별개입니다.

**Q. 예매 수수료는 어떻게 하나요?**

**공연마다 판매자가 정합니다**(`booking_fee`, 티켓 1장당 원). 반대로 **대기열과 캡챠는 서비스 고정**이라 컬럼을 두지 않고 설정 파일의 값으로 처리합니다. (확장: 관리자 화면에서 정책 변경)

**Q. `receive_type`은 뭔가요?**

티켓을 받는 방법입니다. `ONSITE`(현장 수령), `DELIVERY`(배송), `BOTH`(예매자가 선택). 판매자가 공연마다 하나를 고릅니다.

**Q. `genre`는 어떤 값이 있나요?**

`콘서트`, `뮤지컬`, `연극`, `클래식`, `기타` 다섯 가지입니다. 늘어나면 값만 추가합니다.

### performance_image (공연 이미지)

**공연 이미지** · `performance_image`

| 키 | 한글명 | 컬럼 | 타입 | NULL | 설명 |
|---|---|---|---|---|---|
| PK | 이미지 번호 | `id` | Long | NOT NULL |  |
| FK | 공연 번호 | `performance_id` | Long | NOT NULL | 어느 공연의 이미지인지 (performance) |
|  | 이미지 주소 | `url` | String | NOT NULL |  |
|  | 정렬 순서 | `sort_order` | Integer | NOT NULL | 보여줄 순서 |

포스터는 `performance.poster_url`, 상세 설명용 이미지는 이 테이블에 여러 장 둡니다. `sort_order`가 보여줄 순서입니다.

---

## 3-3. 회차와 연기: `performance_schedule`, `schedule_postponement`

### performance_schedule (공연 회차)

**공연 회차** · `performance_schedule`

| 키 | 한글명 | 컬럼 | 타입 | NULL | 설명 |
|---|---|---|---|---|---|
| PK | 회차 번호 | `id` | Long | NOT NULL |  |
| FK | 공연 번호 | `performance_id` | Long | NOT NULL | 어느 공연의 회차인지 (performance) |
|  | 공연 일시 | `start_at` | LocalDateTime | NOT NULL |  |
|  | 판매 상태 | `status` | enum | NOT NULL | ON_SALE 판매 중 / PAUSED 일시중지 / POSTPONED 연기 / CANCELED 회차 취소 |
|  | 중지 사유 | `pause_reason` | String | NULL | 일시중지일 때만 |
|  | 취소 사유 | `cancel_reason` | String(500) | NULL | 취소한 회차만. 회차 취소 환불의 상세 사유가 됨 (2026-11-27) |
|  | 환불 완료 일시 | `refunds_completed_at` | LocalDateTime | NULL | 취소 회차에 환불할 것이 남지 않은 것을 확인한 시각. 비어 있는 취소 회차만 환불 스케줄러가 봄 (5부 5-2 ④, 2026-12-01) |
|  | 좌석 생성 일시 | `seats_generated_at` | LocalDateTime | NULL | 판매 좌석(`schedule_seat`)을 만든 시각. 비어 있으면 아직 안 만든 회차 (3-5) |
|  | 좌석 정리 일시 | `seats_purged_at` | LocalDateTime | NULL | 끝난 회차의 판매 좌석을 지운 시각. 비어 있으면 아직 안 지운 회차 (3-5) |
|  | 정리 전 좌석 수 | `final_sold_seats` · `final_held_seats` · `final_available_seats` · `final_reserved_seats` · `final_blocked_seats` | Integer | NULL | 지우기 직전의 상태별 좌석 수. 판매 현황(SLR-17)이 지운 회차에 이 값을 보여 준다 (3-5) |
|  | 생성일 | `created_at` | LocalDateTime | NOT NULL |  |
|  | 수정일 | `updated_at` | LocalDateTime | NOT NULL |  |

**Q. 판매 상태를 왜 회차에 두나요?**

한 공연에 회차가 3개 있고, 회차2만 연기해야 하는 경우를 생각해 보세요.

```
공연: 가상 콘서트
 ├ 회차1  11/1 19:00
 ├ 회차2  11/2 19:00   ← 출연자 사정으로 이 회차만 연기
 └ 회차3  11/3 19:00
```

- 상태가 공연에만 있으면 "연기"를 표시할 곳이 없고, 공연 전체를 바꾸면 멀쩡한 회차1·3까지 막힙니다.
- 상태가 회차에 있으면 회차2만 `POSTPONED`로 바꾸면 됩니다.

| 값 | 의미 |
|---|---|
| `ON_SALE` | 판매 중 (오픈 전·종료·매진은 계산해서 표시) |
| `PAUSED` | 판매자가 일시중지 |
| `POSTPONED` | 연기 |
| `CANCELED` | 이 회차 취소 |

- 목록의 "판매 중" 필터는 회차 중 하나라도 `ON_SALE`이면 판매 중으로 봅니다.
- 판매자는 회차를 **모두 또는 골라서** 일시중지하고 재개합니다. (SLR-26·27, 2026-11-27 설계) 대상은 공개 공연의 아직 시작하지 않은 회차뿐입니다. "모두"여도 취소·연기·시작한 회차는 바꾸지 않습니다. (연기 상태가 지워지고, 재개하면 판매 중으로 열리기 때문) 공연에는 중지 상태를 저장하지 않습니다.

**Q. 판매를 일시중지하면 무엇이 멈추나요?** (2026-11-27 설계, 에러와 요청 모양은 `api-spec.md` SLR-26·27)

| 대상 | 동작 |
|---|---|
| 새 대기열 입장, 좌석 점유 | 거절 |
| 대기 중인 예매자 | 순번 유지, 입장만 멈춤 (`queue-design.md`) |
| 결제 준비·승인 | 거절. 잡아 둔 좌석은 만료까지 유지하고, 그 안에 재개하면 다시 결제할 수 있음 |
| 중지 전에 승인을 시작한 결제 | 완료 |
| 결제한 예매 | 그대로 유효. 직접 취소는 평소 취소 규정 |
| 공연 목록·상세 | "판매 일시 중지" 표시 |

- **예매자 화면**: 좌석 선택·결제 화면에 들어올 때, 예매·결제 버튼이 거절될 때, 결제 승인 화면, 새 대기열 입장에서 중지를 알게 되면 알림 창을 띄우고, 확인(또는 닫기)하면 공연 상세로 보냅니다. 상세에는 "판매 일시 중지"와 중지 사유가 보입니다. 결제 화면의 알림에는 좌석이 유지되는 시각을 적습니다. 대기 중인 사람은 나가면 순번을 잃으므로 대기 화면에 남깁니다. 열어 둔 화면이 서버에 주기적으로 묻지는 않습니다. 평소 예매마다 요청이 붙는 데 비해 중지는 드물기 때문입니다. 그래서 가만히 있는 사람은 버튼을 누를 때 압니다. (2026-11-27)
- **지금부터 멈춘다**가 기준입니다. 중지한 뒤에는 새 결제 승인이 시작되지 않습니다.
- 중지 사유는 필수이고(255자 이하), 중지 중인 회차의 예매자 공연 상세에도 보입니다. 중지가 아닌 회차에는 사유 영역을 두지 않습니다. 재개하면 비우고, 이력은 감사 로그에 남습니다. (2026-11-27 변경. 처음에는 판매자에게만 보였습니다)
- 모두 재개는 따로 중지한 회차까지 모두 엽니다. 일부만 열려면 골라서 재개합니다. 그래서 중지한 이유를 구분하는 컬럼은 두지 않습니다. 이미 중지한 회차의 사유는 덮어쓰지 않아 재개 화면에서 구분할 수 있습니다.

**고민 / 버린 대안**

- 점유한 사람의 결제는 허용: 판매 종료와 같은 기준이지만, 중지를 누른 뒤에도 돈이 들어옵니다.
- 공연 단위 중지가 따로 중지한 회차를 기억(컬럼 추가): 골라서 재개하면 되어 두지 않았습니다.

**Q. 같은 공연장에 시간이 겹치는 회차를 만들 수 있나요?**

안 됩니다. 회차를 만들거나 바꿀 때 같은 공연장의 기존 회차와 시간이 겹치는지 검사하고, 겹치면 거절합니다.

- **회차가 차지하는 시간**은 `start_at` ~ `start_at + running_time + 1시간`입니다. 1시간은 관객 입·퇴장과 무대 정리 시간입니다. (임시. 끝나는 시각과 다음 회차 시작이 같으면 겹치지 않음)
- **검사하는 때**: 회차 추가·수정, 공연장 변경(새 공연장 기준으로 모든 회차), 러닝타임을 늘릴 때(같은 공연장 기준으로 모든 회차)
- **세지 않는 회차**: 취소된 회차, 취소된 공연의 회차, 새 일정이 정해지지 않은 연기 회차(가장 최근 연기 이력의 `new_start_at`이 비어 있음). 다른 공연의 회차는 작성 중(`DRAFT`)이어도 셉니다.

**Q. 회차는 언제 추가할 수 있나요?**

취소되지 않은 공연이면서 공연장이 사용 중이어야 하고, 회차는 지금보다 늦게 시작해야 합니다. 판매 오픈이 설정되어 있으면 오픈보다 늦어야 합니다.

- **작성 중 공연**: 지금부터 3시간(임시)보다 뒤의 회차만 추가합니다. 공개는 판매 오픈까지 3시간보다 더 남아야 하고 회차는 오픈보다 늦어야 해서, 더 이른 회차가 있으면 공개할 수 없습니다.
- **공개 공연**: 취소되지 않은 회차가 모두 시작했거나 판매가 끝났으면 추가할 수 없습니다. 끝난 공연은 새 공연으로 등록하고, 판매만 끝났으면 판매 종료를 먼저 늘립니다.
- **일시중지 중의 추가** (2026-11-27 변경): 공개 공연의 아직 시작하지 않은 판매 중·일시중지 회차가 모두 일시중지면 회차를 추가할 수 없습니다. 먼저 재개해야 합니다. 처음에는 중지 상태로 추가했는데, 멈춘 공연에 회차가 늘어나는 것 자체를 막기로 했습니다.

### schedule_postponement (회차 연기 이력)

**회차 연기 이력** · `schedule_postponement`

| 키 | 한글명 | 컬럼 | 타입 | NULL | 설명 |
|---|---|---|---|---|---|
| PK | 연기 번호 | `id` | Long | NOT NULL |  |
| FK | 회차 번호 | `schedule_id` | Long | NOT NULL | 연기된 회차 (performance_schedule) |
|  | 원래 일시 | `old_start_at` | LocalDateTime | NOT NULL |  |
|  | 새 일시 | `new_start_at` | LocalDateTime | NULL | 비어 있으면 새 일정 미정 |
|  | 사유 | `reason` | String | NOT NULL |  |
|  | 무료 취소 마감 | `free_cancel_until` | LocalDateTime | NOT NULL | 이 시각까지 수수료 없이 취소 가능 |
| FK | 처리한 사람 | `changed_by` | Long | NOT NULL | 연기를 처리한 판매자 (seller_member) |
|  | 생성일 | `created_at` | LocalDateTime | NOT NULL |  |

- `new_start_at`이 **비어 있으면 "새 일정 미정"**입니다. 새 일정이 정해지면 값을 채웁니다.
- `free_cancel_until`은 **무료 취소 마감일**입니다. 새 일정이 있으면 판매자가 입력하거나 서버가 정합니다(아래 "연기 규칙"). 새 일정이 미정이면 마감이 없어서, 컬럼(`NOT NULL`)에는 연기일 + 14일을 넣되 판단에 쓰지 않습니다.
- 이력 테이블이라 회차 하나에 연기가 여러 번 쌓일 수 있습니다.

### 연기가 생기면 어떤 테이블이 바뀌나요?

회차2(예매 120건)를 "새 일정 미정"으로 연기하는 경우입니다.

**① 판매자가 연기 처리하는 순간**

| 테이블 | 변화 |
|---|---|
| `performance_schedule` | **수정 1행**: 회차2의 `status`가 `ON_SALE` → `POSTPONED` |
| `schedule_postponement` | **추가 1행**: 원래 일시, 새 일시(`NULL`), 사유, 무료 취소 마감일, 처리한 판매자 |
| `audit_log` | **추가 1행**: 누가 무엇을 `ON_SALE` → `POSTPONED`로 바꿨는지 |

바뀌지 않는 것: 공연(`performance`), 회차1·3, 이미 팔린 좌석(`SOLD` 유지), 예매·결제. 예매 120건을 한꺼번에 UPDATE하지 않습니다. 사용자 화면은 회차 상태를 조인해서 "연기됨"으로 보여줍니다.

**② 사용자가 무료 취소를 누르면 (사용자 한 명당)**

| 테이블 | 변화 |
|---|---|
| `booking` | 상태 `CANCELED` (예매에는 취소 사유 컬럼이 없고, 사유는 환불에 남음) |
| `schedule_seat` | 해당 좌석 `SOLD` → `AVAILABLE` (회차가 연기 상태라 판매는 재개되지 않음) |
| `refund` | 환불 1행 추가, **취소 수수료 0%**, 사유 종류 `POSTPONE_CANCEL` |
| `payment` | 환불 완료 시 상태 갱신 |

> **무료 취소(수수료 0%) 대상인지 판단하는 규칙** (두 조건을 모두 만족해야 합니다)
> 1. 그 회차의 **가장 최근 연기 이력**이 새 일정 미정이거나, `free_cancel_until`이 아직 지나지 않았다.
> 2. 예매 생성 시각(`booking.created_at`)이 그 연기 이력의 `created_at`**보다 이전**이다. (연기를 알고 새로 예매한 건은 대상이 아님)
>
> 연기가 여러 번 쌓이면 **최신 이력만** 봅니다. 새 일정을 확정해 `ON_SALE`로 돌아온 뒤에도 마감 전이면 무료입니다. 이 판단은 취소 수수료 계산 코드 **한 곳**(`CancelPolicyCalculator`)에서만 하고, 케이스별 테스트로 막아 둡니다.

**③ 새 일정이 확정되면**

| 테이블 | 변화 |
|---|---|
| `schedule_postponement` | `new_start_at`과 `free_cancel_until`을 채움 |
| `performance_schedule` | `start_at`을 새 일시로 바꾸고 `status`를 `ON_SALE`로 복귀 |

취소하지 않은 예매는 그대로 새 일정으로 이어집니다.

### 연기 규칙 (2026-11-27, SLR-28·29)

요청·응답과 에러 순서는 `api-spec.md` SLR-28·29에 있습니다.

| 항목 | 규칙 |
|---|---|
| 연기할 수 있는 회차 | 공개 공연의 시작 전 판매 중·일시 중지 회차. 오픈 전·판매 종료 뒤·당일도 되고 예매가 없어도 됨 |
| 새 일정과 함께 연기 | 한 번에 확정까지. 회차 상태(판매 중·일시 중지)는 그대로이고 일시만 바뀜. **`POSTPONED` ⇔ 가장 최근 이력의 새 일정이 미정** |
| 새 일시 | 회차 수정의 공개 공연 조건과 같음. 앞당기기 가능, 지금 일시와 같으면 거절 |
| 무료 취소 마감 | 상한 새 일시, 하한 `min(max(지금 + 7일(임시), 안 지난 이전 마감), 새 일시)`, 기본 `min(max(지금 + 14일, 안 지난 이전 마감), 새 일시)`. 일정 미정인 동안은 마감 없음. 확정할 때는 이전 마감을 보지 않음 |
| 중지한 회차를 미정으로 연기 | `POSTPONED`, 중지 사유를 비움. 확정하면 판매 중 |
| 결제 | 일정 미정이거나 연기 전에 만든 결제 대기 예매는 결제 준비·승인 시작을 막음. 승인을 시작한 결제는 완료, 점유는 만료까지 유지 |
| 점유·대기열 | 일정 미정이면 거절하고 대기하던 사람은 줄에서 뺌 |
| 회원 탈퇴 | 일정 미정 회차의 결제 완료·일부 취소 예매가 있으면 막음 |
| 예매자 화면 | 목록 판매 상태 `POSTPONED`, 상세 회차에 연기 안내(미정이면 늘, 날짜 연기면 마감 전까지) |
| 알림·보상 | 메일·문자 알림과 배상은 하지 않음. 수수료 0%만 |

**고민 / 버린 대안**

- 항상 미정을 거쳐 확정: 실제 공지는 대부분 새 일정과 함께 나오는데 판매가 잠깐 멈추고 요청이 두 번입니다.
- 미정에도 14일 마감: 공연 날짜를 모른 채 돈이 묶이고, 원래 일시가 지나면 취소도 못 합니다.
- 마감 상한 없음: 무료 판정이 "시작함"보다 먼저라 공연을 본 뒤 0% 취소가 됩니다.
- 하한 없음: 판매자가 1분 뒤로 넣으면 무료 취소가 사실상 없습니다.
- 늦추기만 허용: 앞당긴 실제 공지(인터파크 2021)를 다루지 못합니다. 감수: 앞당기면 예매자가 정할 시간이 짧아 하한으로 보완합니다.

---

## 3-4. 등급과 가격: `seat_grade`, `zone_grade`

판매자는 두 단계로 가격을 정합니다. **① 등급과 가격을 만들고, ② 구역마다 등급을 지정합니다.**

### seat_grade (좌석 등급)

**좌석 등급** · `seat_grade`

| 키 | 한글명 | 컬럼 | 타입 | NULL | 설명 |
|---|---|---|---|---|---|
| PK | 등급 번호 | `id` | Long | NOT NULL |  |
| FK | 공연 번호 | `performance_id` | Long | NOT NULL | 이 공연의 등급 (performance) |
|  | 등급 | `name` | enum | NOT NULL | 등급 코드 12개 중 하나 (아래 Q). 한 공연에 같은 등급은 하나. 컬럼·API 필드 이름은 `name` 그대로 |
|  | 가격 | `price` | Integer | NOT NULL | 등급마다 가격 1개 |

### zone_grade (구역별 등급)

**구역별 등급** · `zone_grade`

| 키 | 한글명 | 컬럼 | 타입 | NULL | 설명 |
|---|---|---|---|---|---|
| PK | 번호 | `id` | Long | NOT NULL |  |
| FK | 공연 번호 | `performance_id` | Long | NOT NULL | (performance) |
| FK | 구역 번호 | `zone_id` | Long | NOT NULL | 등급을 지정할 구역 (venue_zone) |
| FK | 등급 번호 | `grade_id` | Long | NULL | `ASSIGNED`일 때 지정한 등급 (seat_grade) |
|  | 설정 상태 | `assignment_status` | enum | NOT NULL | `UNSET` / `ASSIGNED` / `INTENTIONALLY_UNSOLD` |

**Q. 등급명을 왜 정해진 목록(enum)으로 받나요?**

판매자가 이름을 자유롭게 지으면 `R석`·`R 석`·`r석`처럼 눈으로 같은 등급이 여럿 생기고, 예매자 화면의 표기도 공연마다 달라집니다. 실제 예매처(2026-11-18, NOL 티켓 장르별 인기 순위 40개 공연)에서 쓰는 등급명을 모아 12개로 정했습니다.

| 코드 | 표시 예 | 코드 | 표시 예 |
|---|---|---|---|
| `VIP` | VIP석 | `OP` | OP석 |
| `R` | R석 | `VIEW_LIMITED` | 시야제한석 |
| `S` | S석 | `ALL` | 전석 |
| `A` | A석 | `STANDING` | 스탠딩석 |
| `B` | B석 | `VIP_STANDING` | VIP 스탠딩석 |
| `C` | C석 | `RESERVED` | 지정석 |

- 서버는 코드만 저장하고 내립니다. 화면에 보이는 이름과 좌석도의 색은 프론트가 코드마다 정합니다. 그래서 등급 색(`color`)은 두지 않습니다.
- 코드는 추가만 하고 이름을 바꾸거나 지우지 않습니다. 이미 저장된 코드를 프론트가 계속 보여 줘야 하기 때문입니다.
- 한 공연에 같은 등급은 하나만 둡니다. "R석 1층 15만 원, R석 2층 13만 원"처럼 같은 등급을 가격만 다르게 두 번 쓸 수 없고, 다른 등급으로 나눕니다.
- 전석(`ALL`)과 다른 등급이 **함께 구역에 지정되면** 막습니다. "전석 5만 원 / R석 7만 원"이 같이 보이면 "전석"이라는 말이 틀린 말이 되기 때문입니다. 만들어 두기만 한 등급은 예매자 화면에 보이지 않아서(구역에 지정된 등급만 보임) 막지 않습니다. 지정석과 R·S석처럼 어색할 뿐 틀린 말은 아닌 조합은 판매자 판단에 맡깁니다.
- 목록에 없는 이름(작품 이름을 딴 등급, "2층 지정좌석" 같은 층 이름)은 쓸 수 없습니다.

**Q. 가격 종류(일반/청소년 등)는 없나요?**

없습니다. **등급마다 가격 1개**입니다. 필요해지면 확장합니다.

**Q. 왜 등급을 공연 단위로 만드나요?**

같은 공연장이라도 공연마다 가격 체계가 다르기 때문입니다. `zone_grade`는 "이 공연에서 이 구역을 어떻게 설정했는가"를 저장합니다. 공연장의 모든 구역마다 행을 하나씩 두고, 한 공연에서 한 구역은 한 번만 저장합니다.

**Q. 등급을 지정하지 않은 구역은요?**

세 상태를 구분합니다.

| 상태 | 의미 | `grade_id` | 공개 가능 |
|---|---|---|---|
| `UNSET` | 아직 판매자가 설정하지 않음 | NULL | 불가 |
| `ASSIGNED` | 판매할 등급을 지정함 | 등급 번호 | 가능 |
| `INTENTIONALLY_UNSOLD` | 의도적으로 판매하지 않음 | NULL | 가능 |

구역 등급 API는 일부 구역씩 설정할 수 있습니다. 요청에 포함되지 않은 구역의 상태는 그대로 둡니다. 공연 공개 시 `UNSET`이 남아 있으면 막고, `INTENTIONALLY_UNSOLD` 구역은 허용합니다. 단 **`ASSIGNED` 구역이 하나도 없으면 공개할 수 없습니다.** 모든 구역을 의도적 미판매로 두면 살 수 있는 좌석이 0개인 공연이 공개되기 때문입니다. 의도적 미판매 구역의 좌석은 판매 좌석 생성 시 `BLOCKED`가 됩니다.

### 샘플 공연장 예시

2부의 샘플 공연장으로 가격을 정하면 이렇게 됩니다. (등급명과 금액은 임의의 예시입니다)

| 등급 | 가격 | 지정한 구역 | 좌석 수 |
|---|---|---|---|
| VIP석 | 165,000원 | Floor석(스탠딩) | 500 |
| R석 | 154,000원 | F1, F2, F3, C2-1, C2-2 | 568 |
| S석 | 132,000원 | A1~A4, E1~E4, C1, C3 | 1,196 |
| A석 | 99,000원 | B1, B2, D1, D2, G, H | 758 |
| **합계** | | | **3,022** |

회차 하나의 판매 좌석을 만들면 `schedule_seat`가 위 합계(3,022행)만큼 생깁니다.

---

## 3-5. 회차별 판매 좌석: `schedule_seat` ★

프로젝트의 핵심 테이블입니다. 동시성, 대기열, 매진 처리가 모두 이 테이블 위에서 일어납니다.

**회차별 판매 좌석** · `schedule_seat`

| 키 | 한글명 | 컬럼 | 타입 | NULL | 설명 |
|---|---|---|---|---|---|
| PK | 판매 좌석 번호 | `id` | Long | NOT NULL |  |
| FK | 회차 번호 | `schedule_id` | Long | NOT NULL | (performance_schedule) |
| FK | 공연장 좌석 번호 | `venue_seat_id` | Long | NOT NULL | 복사해 온 원본 좌석 (venue_seat) |
| FK | 구역 번호 | `zone_id` | Long | NOT NULL | 구역별 조회를 빠르게 하려고 복사 (venue_zone) |
| FK | 등급 번호 | `grade_id` | Long | NULL | 판매 제외 좌석은 비어 있음 (seat_grade) |
|  | 가격 | `price` | Integer | NULL | 등급 가격을 복사한 값. 판매 제외는 비어 있음 |
|  | 상태 | `status` | enum | NOT NULL | AVAILABLE / HELD 임시 점유 / SOLD / BLOCKED 판매 제외 / RESERVED 판매자 보류 |
| FK | 점유한 사용자 | `held_by` | Long | NULL | 임시 점유 중일 때만 (user_member) |
|  | 점유 만료 시각 | `held_until` | LocalDateTime | NULL | 임시 점유 중일 때만 |
|  | 버전 | `version` | Integer | NOT NULL | 쓰지 않지만 남겨 둠 (낙관적 락은 쓰지 않기로 함) |
|  | 수정일 | `updated_at` | LocalDateTime | NOT NULL |  |

### 언제 만들어지나

**회차를 추가할 때는 `performance_schedule` 한 행만 만듭니다. 판매 좌석은 판매 오픈 전날에 만듭니다.** (`seats_generated_at`이 비어 있는 회차가 대상)

| 항목 | 방침 |
|---|---|
| 만드는 시점 | 판매 오픈 일시의 **24시간 전부터**. 스케줄러가 1시간마다 `seats_generated_at IS NULL`이고 오픈 24시간 전이 지난 회차를 찾아 만든다 (주기는 임시) |
| 자동 생성 대상 | **공개(`PUBLISHED`) 공연**의 취소되지 않고 아직 시작하지 않은 회차. 일시 중지·연기 회차도 만들고(다시 팔면 바로 예매할 수 있게), 판매 종료는 보지 않는다. 작성 중·취소 공연은 만들지 않는다 |
| 처리 순서 | 판매 오픈이 빠른 회차부터, 한 번에 만드는 개수 제한 없음. 한 회차가 실패해도 나머지는 계속 만든다 |
| 만들기 직전 확인 | 회차마다 공연 락 안에서 공개 상태와 24시간 조건을 다시 확인한다. 대상을 읽은 뒤 판매 오픈이 뒤로 바뀌면 만들지 않는다 (좌석을 만들면 등급·가격·구역이 되돌릴 수 없이 잠겨서) |
| 오픈 당일에 만들지 않는 이유 | 오픈 직전은 서버가 가장 바쁜 때라, 수천 행을 만드는 작업이 겹치면 더 나쁘다. 실패해도 전날이면 고칠 시간이 있다 |
| 단위 | **회차 1개 = 트랜잭션 1개**. 장기 공연(회차 수십~수백 개)을 한꺼번에 등록해도 큰 트랜잭션이 생기지 않는다 |
| 공개 공연의 판매 오픈 24시간 전부터 회차를 추가 | 추가하는 즉시 만든다. 만들 수 없으면(`UNSET` 구역 등) 회차 추가도 취소한다. 작성 중 공연은 만들지 않는다 |
| 앞당겨 만들기 | 판매자가 보류석을 미리 지정하고 싶으면 "좌석 지금 생성"을 눌러 실행할 수 있다 (같은 생성 코드) |
| 실패했을 때 | 그 회차만 롤백하고 서버 로그를 남긴 뒤 다음 주기에 재시도한다 (판매자 알림은 없음). 같은 회차를 두 번 만들지 않게 `UNIQUE (schedule_id, venue_seat_id)`가 막고, `seats_generated_at`은 좌석 생성과 같은 트랜잭션에서 기록한다 |
| 나중에 좌석을 지운 회차 | `seats_generated_at`은 남아 있어서, 끝난 회차의 좌석을 정리해도 다시 만들지 않는다 |

**그래서 생기는 규칙**
- 가격은 **좌석을 만드는 시점**에 복사되므로, **좌석 생성 전까지는 등급·가격을 자유롭게 수정**하고 **생성 후에는 수정할 수 없습니다.**
- 판매자 보류석 지정(`RESERVED`)은 **좌석이 만들어진 뒤에만** 가능합니다. (일찍 하고 싶으면 앞당겨 만들기)
- 보류석 지정은 **판매 오픈 전까지**, 해제는 **회차 시작 전까지** 할 수 있습니다. 일정 미정으로 연기한 회차는 시작하지 않은 것으로 봅니다. 요청과 에러는 `api-spec.md` SLR-30~33에 있습니다.
- 공연 공개와 판매 좌석 생성 전에 `UNSET` 구역이 없는지 확인합니다. `INTENTIONALLY_UNSOLD` 구역은 허용하고, 해당 좌석만 `BLOCKED`로 만듭니다.
- 좌석이 아직 없는 회차의 총 좌석 수는 `venue.total_seats`로 보여 줍니다.

### 어떻게 만들어지나

회차 하나의 좌석을 만들 때 **한 트랜잭션** 안에서 아래 한 문장(개념)으로 좌석이 복사됩니다.

```sql
INSERT INTO schedule_seat (schedule_id, venue_seat_id, zone_id, grade_id, price, status, version)
SELECT :scheduleId, vs.id, vs.zone_id,
       zg.grade_id,                                  -- 미판매 구역은 NULL
       g.price,                                      -- ASSIGNED 등급의 가격을 복사
       CASE WHEN zg.assignment_status = 'ASSIGNED' THEN 'AVAILABLE' ELSE 'BLOCKED' END,
       0
FROM venue_seat vs
JOIN zone_grade zg ON zg.zone_id = vs.zone_id AND zg.performance_id = :performanceId
LEFT JOIN seat_grade g ON g.id = zg.grade_id AND zg.assignment_status = 'ASSIGNED'
WHERE vs.venue_id = :venueId;
```

좌석 생성 전에 `UNSET`이 없어야 합니다. `ASSIGNED`는 `AVAILABLE`, `INTENTIONALLY_UNSOLD`는 `BLOCKED`로 생성합니다.

- **가격을 복사하는 이유**: 나중에 등급 가격이 바뀌어도 이미 만든 회차와 예매의 가격이 흔들리지 않게 하기 위해서입니다.
- `zone_id`를 함께 복사하는 이유: "F2구역의 잔여석 수" 같은 구역별 조회를 조인 없이 하기 위해서입니다.

### 좌석 상태

| 값 | 이름 | 의미 | 예매 가능 |
|---|---|---|---|
| `AVAILABLE` | 판매 가능 | 누구나 선택 가능 | O |
| `HELD` | 결제 중 임시 점유 | 한 사용자가 결제하는 중. `held_by`, `held_until`이 채워짐 | X |
| `SOLD` | 판매 완료 | 결제까지 끝남 | X |
| `BLOCKED` | 판매 제외 | 무대 설치·시야 방해로 없는 자리 또는 `INTENTIONALLY_UNSOLD` 구역. 등급·가격 없음 | X |
| `RESERVED` | 판매자 보류 | 초대권, 협찬, 관계자용으로 판매자가 따로 잡아 둔 자리. 나중에 풀어서 판매할 수 있음 | X |

> `HELD`(결제 중 임시 점유)와 `RESERVED`(판매자 보류)는 이름이 비슷해서 헷갈립니다. 팀에서는 **"임시 점유"**와 **"판매자 보류석"**으로 부르기를 권합니다.

```
            점유 요청                결제 완료
AVAILABLE ───────────→ HELD ───────────→ SOLD
    ↑                    │
    └── 시간 초과·취소 ──┘                (예매 취소·환불 시 SOLD → AVAILABLE)

AVAILABLE ⇄ RESERVED     (판매자가 보류했다가 푼다)
BLOCKED                  (바뀌지 않음)
```

**Q. 좌석 점유는 어떻게 동시에 눌러도 안 꼬이나요?**

Redis 분산락으로 같은 좌석과 같은 사용자의 요청을 한 번에 하나씩만 들어가게 하고, 그 안에서 `AVAILABLE`일 때만 `HELD`로 바꿉니다. `version` 컬럼은 남겨 두지만 쓰지 않습니다. 상세 흐름은 4부(예매·결제) 4-7에서 다룹니다.

**Q. 점유가 풀리지 않고 남으면요?**

`held_until`이 지난 `HELD` 좌석을 스케줄러가 주기적으로 `AVAILABLE`로 되돌립니다. **상태의 기준은 DB**이고, Redis를 쓰더라도 만료 감지를 돕는 보조 수단입니다.

**Q. 등급·가격·회차 일시는 언제까지 바꿀 수 있나요?**

> ⚠️ **판매 좌석을 만든 뒤에는 등급과 가격을 수정할 수 없습니다.** 이미 복사된 좌석의 가격과 어긋나기 때문입니다. **예매가 한 건이라도 생긴 뒤에는 회차 일시도 수정할 수 없고**, 일시 변경은 "연기" 기능을 사용합니다. 여기서 예매는 만료(`EXPIRED`)가 아닌 것(결제 대기·결제 완료·일부 취소·전체 취소)이고, 결제하지 않아 만료된 예매는 세지 않습니다.

**조회에 쓰는 인덱스(권장)**

| 용도 | 인덱스 |
|---|---|
| 구역 요약(잔여석), 구역 상세 | `(schedule_id, zone_id, status)` |
| 같은 회차에서 같은 좌석 중복 방지 | UNIQUE `(schedule_id, venue_seat_id)` |
| 만료된 점유 정리 | 부분 인덱스 `(held_until) WHERE status = 'HELD'` (점유 중인 좌석만 담겨서 작음) |

**테이블 설정(권장)**: 이 테이블은 상태가 자주 바뀌는 **UPDATE가 많은 테이블**입니다. PostgreSQL은 UPDATE할 때 옛 행을 지우지 않고 새 행을 만들어서, 그대로 두면 죽은 행과 인덱스가 쌓여 느려집니다. 그래서 행에 여유 공간을 두고, 이 테이블만 청소(autovacuum)를 더 자주 돌립니다. (수치는 부하 테스트로 조정합니다.)

```sql
ALTER TABLE schedule_seat SET (fillfactor = 80, autovacuum_vacuum_scale_factor = 0.02);
```

### 행이 너무 많아지지 않을까요? (규모와 정리)

샘플 공연장(3,022석) 기준으로 공연 100개, 회차 500개면 약 **150만 행**입니다. (좌석은 오픈 전날 만들기 때문에, 아직 오픈 전인 회차는 행이 없어서 실제로는 이보다 적습니다.) 행 하나가 작아서 인덱스를 포함해도 수백 MB 수준이고, PostgreSQL은 인덱스가 있으면 이 정도는 무리 없이 처리합니다. (실제 수치는 부하 테스트로 확인합니다.) 그래도 쌓이기만 하면 낭비라서 **끝난 회차의 좌석 행은 지웁니다.**

| 항목 | 방침 |
|---|---|
| 지우는 대상 | 끝난 회차의 `schedule_seat` (회차, 예매, 결제는 남김) |
| 지우는 시점 | 공연이 끝나고 **무료 취소·환불 처리 기간이 지난 뒤** (예: 공연 후 30일) |
| 지워도 되는 이유 | 누가 어떤 좌석을 얼마에 샀는지는 `booking_seat`에 **스냅샷**(구역명, 열, 번호, 등급명, 가격)으로 남아 있음 |
| 필요한 설계 | `booking_seat`가 `schedule_seat`를 가리키는 컬럼을 **NULL 허용**으로 둠 (4부). 지울 때 이 값을 비우지는 않는다. 논리 FK라 없는 번호를 가리켜도 오류가 나지 않고, 비우려면 행이 많은 `booking_seat`를 UPDATE해야 해서다 |
| 지우는 방법 | 스케줄러가 매일 새벽 4시(한국 시각, 임시)에 대상 회차를 오래된 순으로 찾아 **회차 하나 = 트랜잭션 하나**로 지운다. 한 회차가 실패해도 나머지는 계속하고, 실패한 회차는 다음 실행에서 다시 대상이 된다. 보관 기간은 설정값(`app.performance.seat-cleanup.retention`, 임시 30일)이라 코드를 고치지 않고 바꿀 수 있다. 줄이면 다음 실행에서 그만큼 더 지우고, 지운 좌석은 늘려도 돌아오지 않는다. 대상 조회용 인덱스는 두지 않는다(하루 한 번 회차 테이블을 읽는 정도라 이득이 작다) |
| 판매 현황 | 지우기 직전의 상태별 좌석 수를 회차(`final_*` 컬럼)에 남기고, 판매 현황(SLR-17)은 지운 회차에 그 값을 보여 준다. 세기·기록·삭제가 한 트랜잭션이고, 공연 당일부터는 예매자가 취소할 수 없어서 지울 무렵에는 판매 수가 더 바뀌지 않는다 |
| 서버 여러 대 | 락을 잡지 않는다. 끝난 회차의 좌석을 바꾸는 흐름이 없고, "아직 지우지 않은 회차만" 기록하는 조건부 UPDATE가 한 서버만 통과시킨다. 0행을 받은 서버는 지우지 않는다 |
| 취소된 회차 | 같이 지운다. 기준은 취소 시각이 아니라 원래 공연 일시다. 환불이 끝나기 전에 지우면 아직 돌려주지 않은 좌석이 `final_sold_seats`에 들어갈 수 있는데, 취소 회차의 판매 수는 의미가 없어 감수한다 |
| 환불이 남은 회차 | **기다리지 않고 지운다** (2026-12-02 변경, 처음에는 "지우지 않는 경우"였다). 환불 보내기·재시도·관리자 재처리·회차 취소 일괄 환불(5부 5-2 ④)은 `refund`·`payment`·`booking_seat`만 쓰고, 좌석을 돌려주는 UPDATE는 대상이 없으면 0행으로 끝나 실패하지 않는다. 취소 회차의 `refunds_completed_at`도 기다리지 않는다. 재시도를 다 쓴 실패 환불이 남으면 예매가 결제 완료로 남아 그 값이 찍히지 않아서, 기다리게 하면 그 회차가 영원히 남는다 |
| 지우지 않는 경우 | 일정 미정으로 연기한(`POSTPONED`) 회차. 새 일시를 정할 때까지 `start_at`이 옛 일시로 남아 있어서, 지우면 새 일시에 팔 좌석이 없고 `seats_generated_at`이 남아 다시 만들지도 않는다. 새 일시를 정하면 판매 중이 되어 새 일시 기준으로 다시 대상이 된다 |
| 확장 | 파티셔닝(회차 기준), 보관용 테이블로 이동 |

> ⚠️ 이 방침은 **"예매 좌석에 스냅샷을 저장한다"**는 전제 위에서만 성립합니다. 4부에서 `booking_seat`를 그렇게 설계합니다.

---

## 3-6. 취소 규정: `cancel_policy`, `cancel_policy_rule`

### cancel_policy (취소 규정)

**취소 규정** · `cancel_policy`

| 키 | 한글명 | 컬럼 | 타입 | NULL | 설명 |
|---|---|---|---|---|---|
| PK | 규정 번호 | `id` | Long | NOT NULL |  |
| FK | 사업체 번호 | `business_id` | Long | NULL | 비어 있으면 서비스 기본 규정 (seller_business) |
|  | 규정명 | `name` | String | NOT NULL | 예: 기본 규정 |
|  | 생성일 | `created_at` | LocalDateTime | NOT NULL |  |

### cancel_policy_rule (취소 규정 구간)

**취소 규정 구간** · `cancel_policy_rule`

| 키 | 한글명 | 컬럼 | 타입 | NULL | 설명 |
|---|---|---|---|---|---|
| PK | 구간 번호 | `id` | Long | NOT NULL |  |
| FK | 규정 번호 | `policy_id` | Long | NOT NULL | (cancel_policy) |
|  | 시작(N일 전 이상) | `days_from` | Integer | NOT NULL | 공연 며칠 전부터 |
|  | 끝(N일 전 이하) | `days_to` | Integer | NULL | 비어 있으면 제한 없음 |
|  | 수수료율(%) | `fee_rate` | Integer | NOT NULL | 0~100 |
|  | 취소 가능 | `cancelable` | Boolean | NOT NULL | false면 이 구간은 취소 불가 |

**서비스 기본 규정 (`business_id`가 비어 있는 규정)**

| 취소 시점 | 취소 수수료 | `days_from` ~ `days_to` | `cancelable` |
|---|---|---|---|
| 공연 7일 전까지 | 0% | 7 ~ (제한 없음) | O |
| 6일 ~ 3일 전 | 10% | 3 ~ 6 | O |
| 2일 ~ 1일 전 | 20% | 1 ~ 2 | O |
| 당일 | 취소 불가 | 0 ~ 0 | X |

**구간 규칙 (생성·수정 공통)**

- `days_from ~ days_to`는 **양끝 날짜를 포함**합니다. `3 ~ 6`은 공연 3·4·5·6일 전이고, 수수료를 계산할 때도 이 기준으로 구간을 찾습니다.
- 구간을 `days_from` 순으로 놓았을 때 0일 전(당일)에서 시작하고, 제한 없음(`days_to` 비어 있음) 구간이 하나이며 가장 멀리 있고, 빈 날짜·겹치는 날짜가 없어야 합니다. (`다음 days_from = 앞 days_to + 1`) 그래서 모든 취소 시점이 정확히 한 구간에 걸립니다.
- 구간은 1~10개, 일수는 0~90, 수수료율은 0~100입니다.
- 수수료율끼리의 크기와 취소 가능 여부의 조합은 판매자가 정합니다. (모든 구간을 취소 불가로 둘 수도 있습니다) 취소 불가 구간의 `fee_rate`는 계산에서 쓰지 않습니다.
- 규정 이름은 같은 사업체 안에서 겹칠 수 없습니다. (대소문자 무시, 기본 규정 이름 포함)

**Q. 판매자가 규정을 바꾸고 싶으면요?**

기본 규정은 예시로 조회할 수 있고, 판매자는 자신의 사업체 규정을 생성·조회·수정할 수 있습니다. 기본 규정은 읽기 전용이며 삭제 기능은 첫 범위에서 제외합니다. (규정이 쌓여 불편해지면 행을 지우지 않는 "보관" 방식을 검토합니다. `later/README.md` 참고) 공연은 `performance.cancel_policy_id`로 적용할 규정을 가리키며, 공연 등록·수정 요청에서 선택합니다. 서버는 기본 규정 또는 로그인한 사업체 소유 규정인지 확인합니다.

**Q. 예매 후에 규정이 바뀌면요?**

예매 시점의 규정이 중요하므로, 예매에는 규정 내용을 **스냅샷**으로 저장합니다. (4부에서 다룹니다.) 이미 공개되었거나 취소된 공연에 적용 중인 규정은 수정할 수 없습니다. 환불은 스냅샷으로 계산하지만, 판매자가 그 공연에 적용된 기준을 볼 수 있는 곳은 공연의 규정뿐이라 공개 후에는 내용이 바뀌지 않아야 합니다. 작성 중 공연만 쓰는 규정은 고칠 수 있습니다. 규정 변경이 필요하면 새 규정을 만들어 이후 공연에 적용합니다.

---

## 3-7. 공통 안내: `common_guide`

**공통 안내** · `common_guide`

| 키 | 한글명 | 컬럼 | 타입 | NULL | 설명 |
|---|---|---|---|---|---|
| PK | 안내 번호 | `id` | Long | NOT NULL |  |
|  | 유형 | `type` | enum | NOT NULL | BOOKING_GUIDE 예매 안내 / REFUND_GUIDE 환불 안내 |
|  | 내용 | `content` | TEXT | NOT NULL |  |
| FK | 수정한 관리자 | `updated_by` | Long | NOT NULL | (admin_member) |
|  | 수정일 | `updated_at` | LocalDateTime | NOT NULL |  |

모든 공연에 똑같이 보여주는 안내입니다. (예매 방법, 환불 안내 등) 판매자가 공연마다 쓰는 공지(`performance.notice`, `guide`)와는 **분리**합니다. 관리자만 수정합니다.

- 관리자 API는 목록(ADM-17)과 유형별 수정(ADM-18)입니다. 유형이 enum으로 고정이라 생성·삭제 API는 두지 않고, 수정이 "없으면 만들기"를 겸합니다. (운영 DB에는 시드가 없어서 관리자가 처음 저장할 때 행이 생깁니다. 그전에는 공연 상세의 안내가 `null`) (2026-11-29)
- 수정은 행을 잠그고(`SELECT … FOR UPDATE`) 바꿔서 동시에 고쳐도 차례로 바뀌고, 감사 로그(`COMMON_GUIDE`/`UPDATE`)의 전 값이 실제 직전 값과 같습니다.

---

## 3-8. 공연 상세 화면은 어떤 테이블로 만들어지나

| 화면 영역 | 가져오는 테이블 | 보여주는 내용 |
|---|---|---|
| 포스터, 제목, 장르, 관람 연령, 러닝타임, 출연진, 설명 | `performance`, `performance_image` | 공연 기본 정보와 이미지 |
| 장소 | `venue` | 공연장 이름과 주소 |
| 회차 목록 | `performance_schedule` | 날짜, 시간, 판매 상태 (연기·매진 등) |
| 좌석 등급과 가격 | `seat_grade`, `zone_grade` | R석 ○○원, S석 ○○원 |
| 취소·환불 안내 | `cancel_policy`, `cancel_policy_rule` | 며칠 전까지 무료, 구간별 수수료 |
| 유의사항, 공통 안내 | `performance`, `common_guide` | 판매자 공지 + 서비스 공통 안내 |
| **판매자 정보** | `seller_business` | 회사명, 대표자, 사업자번호, 문의 연락처 |

판매자 정보에서 **보여주지 않는 것**: 사업체 상태, 반려 사유, 심사자, 판매자 계정(`seller_member`)의 개인 정보. 전자상거래의 판매자 정보 표시 의무 범위는 실제 서비스라면 확인이 필요합니다.

---

## 3-9. 이 영역의 기능과 테이블 연결

| 기능 | 쓰는 테이블 | 핵심 동작 |
|---|---|---|
| 공연 등록·수정 (판매자) | `performance`, `performance_image` | `DRAFT`로 저장 후 `PUBLISHED`로 공개 |
| 등급·가격 설정 | `seat_grade`, `zone_grade` | 등급 생성 → 구역에 지정 |
| 회차 추가 | `performance_schedule`, `schedule_seat` | 시간 겹침 검사 → 회차 1행 추가. 좌석은 보통 나중에 만들고, 공개 공연의 오픈 24시간 전부터는 함께 만든다 |
| 판매 좌석 생성 (시스템) | `performance_schedule`, `schedule_seat` | 오픈 24시간 전부터, 회차 1개 = 트랜잭션 1개로 좌석 복사. 판매자가 앞당겨 실행할 수도 있음 |
| 판매 중지·재개 | `performance_schedule`, `audit_log` | 공개 공연의 시작 전 회차 상태 변경 (모두 또는 골라서, SLR-26·27) |
| 회차 연기 | `performance_schedule`, `schedule_postponement`, `audit_log` | 3-3 참고 |
| 판매자 보류석 지정·해제 | `schedule_seat`, `audit_log` | `AVAILABLE` ⇄ `RESERVED` (좌석이 만들어진 뒤, 지정은 오픈 전까지, SLR-32·33) |
| 취소 규정 관리 | `cancel_policy`, `cancel_policy_rule` | 기본 규정 조회, 사업체 규정 생성·조회·수정 |
| 공통 안내 관리 (관리자) | `common_guide` | 유형별 내용 수정 |
| 공연 목록·검색 (예매자) | `performance`, `performance_schedule`, `venue` | 장르·지역·판매 상태 필터 |
| 공연 상세 (예매자) | 3-8 참고 | |
| 구역 요약·좌석 조회 (예매자) | `schedule_seat`, `zone_grade` | 구역별 잔여석 → 구역 상세 2단계 |
| 좌석 점유 (예매자) | `schedule_seat` | `AVAILABLE` → `HELD` (4부) |

---

## 3-10. 공개 조회 캐시

로그인 없이 누구나 보는 조회(목록·상세·구역 요약)는 오픈 직후 가장 많이 불리는데, 누가 불러도 같은 결과입니다. 이 응답을 Redis에 **몇 초만** 저장해 두고 DB를 덜 읽습니다. (`UserPerformanceCache`, 설정 `app.performance.cache`, 값은 모두 임시)

| 조회 | 저장 | 시간 | 이유 |
|---|---|---|---|
| 공연 목록 (PFM-01) | 장르·지역·정렬·페이지가 같으면 한 건 | 5초 | 검색어(`keyword`)가 있으면 저장하지 않음. 사용자가 정하는 값이라 키가 끝없이 늘고 반복도 적음 |
| 공연 상세 (PFM-02) | 공연 번호마다 | 5초 | |
| 구역 요약 (PFM-03) | 회차 번호마다 | 2초 | 잔여석이 들어 있어서 가장 짧게 둠 |
| **구역 좌석 상세 (PFM-04)** | **저장하지 않음** | | 좌석 상태(점유·판매)가 바로 보여야 하고, 여기서 고른 좌석이 점유 요청으로 이어짐 |
| 좌석 점유·예매·결제·내 정보 | **저장하지 않음** | | 틀린 값이 돈·좌석 문제가 됨 |

**규칙**

- **기본은 만료로만 지웁니다.** 판매자가 공연을 고치거나 판매가 시작되어도 저장분을 지우지 않고, 시간이 지나야 새 값이 보입니다. **예외는 판매 일시 중지·재개**입니다. 중지를 알게 된 예매자를 화면이 바로 공연 상세로 보내므로, 이전 값("판매 중", 사유 없음)이 보이지 않게 커밋 뒤에 그 공연의 상세 저장분만 지웁니다. (2026-11-27. 지우는 순간에 읽고 있던 요청이 이전 값을 다시 저장할 수 있고 그때는 만료까지 보입니다. 목록은 지우지 않습니다) 낡은 화면이 보이는 최대 시간이 곧 저장 시간입니다. 예매 가능 여부는 점유(4부)에서 DB의 좌석 상태로 다시 정하므로 낡은 화면이 잘못된 예매로 이어지지 않습니다.
- **Redis가 느리거나 죽어도 조회는 됩니다.** 저장분을 못 읽거나 값이 깨졌으면 DB에서 읽어 응답합니다. (캐시는 최적화일 뿐 조회가 의존하는 것이 아님)
- 없는 공연·회차의 404는 저장하지 않습니다.
- 저장분은 서버가 몇 대여도 한 벌입니다. (같은 Redis)
- 서비스의 `@Transactional` 안에서 확인하면 적중해도 DB 연결을 빌리므로, 컨트롤러 바로 아래(트랜잭션 밖)에서 확인합니다.
- 적중·실패는 지표 `read.cache{name, result=hit|miss|error}`로 봅니다.

**고민 / 버린 대안**

- 판매자가 고칠 때 저장분을 지우는 방식: 지우는 코드가 판매자 쪽 서비스(수정·공개·회차·등급·취소)마다 들어가야 해서 다른 담당 영역을 많이 건드리고, 하나만 빠뜨려도 낡은 값이 남습니다. 몇 초 만료만으로 충분하다고 보고 뺐습니다. 낡은 값이 곤란해지면(예: 취소한 공연을 바로 내려야 함) 그때 그 경로에만 지우기를 더합니다.
- 서버 메모리(Caffeine 등)에 저장: Redis 왕복이 없어 더 빠르지만 서버마다 따로 채워지고(서버 수만큼 DB를 읽음), 이미 여유가 큰 Redis를 쓰는 편이 단순합니다.
- 구역 요약의 잔여석을 정확히 보여 주려고 이것만 빼는 방식: 오픈 때 가장 많이 불리는 조회라서 효과가 큰 부분을 놓칩니다. 2초로 짧게 두고, 정확한 값은 구역 좌석 상세가 줍니다.
- **알려진 한계**: Redis 응답이 느려지면(끊기지는 않고) 조회도 그만큼 느려집니다. `spring.data.redis.timeout`이 기본값이라 명령 시간 제한이 길 수 있어서, 운영 전에 짧게(예: 수백 ms) 정할지 정해야 합니다. 이 값은 세션·락도 같이 쓰므로 따로 정합니다.

**측정 (로컬 도커, 앱 2 CPU · DB 2 CPU · 읽기 목록 40/상세 30/구역 요약 20/구역 좌석 10, 단계마다 60초)**

| 초당 요청 | 캐시 끔: 목록 p95 · 앱/DB CPU | 캐시 켬: 목록 p95 · 앱/DB CPU |
|---|---|---|
| 400 | 1ms · 42% / 41% | 1ms · 29% / 8% |
| 800 | 2ms · 83% / 82% | 1ms · 52% / 10% |
| 1,200 | 2ms · 113% / 125% | 1ms · 70% / 14% |
| 1,600 | **3.4초 · 한계(처리 1,206건/초)** | 1ms · 95% / 18% |
| 2,000 | **3.4초 · 한계(1,248건/초)** | 1ms · 108% / 22% |
| 2,500 | (재지 않음) | 246ms · 145% / 35% |
| 3,000 | (재지 않음) | 180ms · 160% / 48% |
| 3,500 | (재지 않음) | **1.3초 · 한계(처리 약 3,100건/초)** |

- 캐시를 끄면 초당 약 1,200건에서 포화하고, 켜면 초당 약 3,000건까지 버팁니다. (2.5배) 한계는 이제 앱 CPU와 부하 발생기(같은 PC에서 3 CPU)가 함께 정합니다. 요청당 DB 쿼리는 4.8개 → 0.4개, 적중률은 목록·상세 99.8% 이상, 구역 요약 96~99%입니다.
- 남는 DB 읽기의 대부분은 저장하지 않는 구역 좌석 상세(요청의 10%)입니다.
- **서버 2대(로드밸런서 경유)**: 캐시를 끄면 앱은 서버마다 약 75%로 여유가 있는데 DB가 CPU 한도(165%)에 붙어서 초당 약 1,200건에서 포화합니다. 서버를 늘려도 DB가 한계라 처리량이 그대로입니다. 켜면 초당 4,000건에서도 목록 p95 12ms이고 서버당 앱 CPU 약 122%, DB CPU 55%로 한계에 닿지 않았습니다. (4,000건 이상은 부하 발생기·로드밸런서가 같은 PC라 재지 못함) 서버가 늘면 각 서버가 같은 Redis 저장분을 써서 DB 부담이 더 늘지 않습니다.

---

## 3부 요약

- 공연 하나는 **등급·가격 → 구역별 등급 → 회차 → 회차별 판매 좌석**으로 펼쳐진다.
- **판매 상태는 회차**에 둔다. 공연은 작성 중 / 공개 / 취소만 가진다. 예정·종료·매진은 계산한다.
- 회차는 먼저 만들고, 판매 **오픈 전날**(24시간 전부터) 공연장 좌석을 **복사**해서 판매 좌석(`schedule_seat`)을 만든다. 가격도 그 시점 값을 복사하고, 좌석을 만든 뒤에는 등급·가격을 수정할 수 없다.
- 끝난 회차의 판매 좌석은 예매 스냅샷이 있으므로 **일정 기간 뒤 삭제**한다 (행이 쌓이지 않게).
- 좌석 상태는 `AVAILABLE` / `HELD` / `SOLD` / `BLOCKED` / `RESERVED` 다섯 가지다. 임시 점유와 판매자 보류는 다르다.
- 연기는 **회차 1행 수정 + 연기 이력 1행 + 로그 1행**이다. 예매는 사용자가 취소할 때만 바뀐다.
- 예매 수수료는 공연마다, 대기열·캡챠는 서비스 고정이다. 취소 규정은 기본 규정을 복사해서 수정한다.

다음은 **4부. 예매·결제** (`booking`, `booking_seat`, `payment`, `refund` 등)입니다.
