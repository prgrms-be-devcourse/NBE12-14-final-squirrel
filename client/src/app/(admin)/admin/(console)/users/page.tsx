"use client";

import { useState } from "react";
import { ApiError, api, useApi } from "@/lib/api";
import { dateTimeText, timeText, won } from "@/lib/format";
import { USER_BADGE, USER_LABEL } from "@/lib/console";
import type { AdminUser, Page, UserStatus, UserSuspendImpact, UserSuspended, UserUnsuspended } from "@/lib/types";
import { ConsoleTitle, Field, Modal, Table } from "@/components/console";
import { Empty, ErrorBox, Loading, Pagination } from "@/components/ui";

const STATUSES: (UserStatus | "ALL")[] = ["ALL", "ACTIVE", "SUSPENDED"];

type ModalState = { kind: "suspend"; user: AdminUser } | { kind: "unsuspend"; user: AdminUser } | null;

type Message = { text: string; error: boolean; details?: string[] };

export default function AdminUsersPage() {
  const [status, setStatus] = useState<UserStatus | "ALL">("ALL");
  const [emailInput, setEmailInput] = useState("");
  const [email, setEmail] = useState("");
  const [page, setPage] = useState(0);
  const { data, error, loading, reload } = useApi<Page<AdminUser>>("/api/v1/admin/users", {
    status: status === "ALL" ? "" : status,
    email,
    page,
  });

  const [modal, setModal] = useState<ModalState>(null);
  const [message, setMessage] = useState<Message | null>(null);
  const [busy, setBusy] = useState(false);

  async function run<T>(action: () => Promise<T>, result: (value: T) => Message) {
    setBusy(true);
    setMessage(null);
    try {
      setMessage(result(await action()));
      reload();
    } catch (e) {
      setMessage({ text: e instanceof ApiError ? e.message : "처리하지 못했습니다", error: true });
    } finally {
      setModal(null);
      setBusy(false);
    }
  }

  function open(next: ModalState) {
    setMessage(null);
    setModal(next);
  }

  return (
    <>
      <ConsoleTitle title="회원 관리" sub="예매자 계정의 이용을 제한하거나 다시 허용합니다" />

      {message && (
        <div
          role="status"
          className={`mb-6 rounded-xl px-4 py-3 text-sm ${message.error ? "bg-accent-soft text-accent-strong" : "bg-[var(--ok-soft)] text-ok"}`}
        >
          <p>{message.text}</p>
          {message.details && (
            <ul className="mt-2 list-disc pl-5">
              {message.details.map((line) => (
                <li key={line}>{line}</li>
              ))}
            </ul>
          )}
        </div>
      )}

      <form
        className="mb-5 flex flex-wrap items-center gap-2"
        onSubmit={(e) => {
          e.preventDefault();
          setPage(0);
          setEmail(emailInput.trim());
        }}
      >
        {STATUSES.map((value) => (
          <button
            key={value}
            type="button"
            className="chip"
            aria-pressed={status === value}
            onClick={() => {
              setStatus(value);
              setPage(0);
            }}
          >
            {USER_LABEL[value]}
          </button>
        ))}
        <input
          className="input ml-auto w-64 rounded-full"
          placeholder="이메일 (정확히 입력)"
          value={emailInput}
          onChange={(e) => setEmailInput(e.target.value)}
          aria-label="이메일"
        />
      </form>

      {loading && <Loading />}
      {error && <ErrorBox error={error} onRetry={reload} />}
      {data && data.content.length === 0 && <Empty>해당하는 회원이 없습니다</Empty>}
      {data && data.content.length > 0 && (
        <>
          <Table head={["이메일", "이름", "닉네임", "상태", "가입일", "정지일", "정지 사유", ""]}>
            {data.content.map((u) => (
              <tr key={u.userId} className="hover:bg-raised/60">
                <td className="px-5 py-4 font-medium">{u.email}</td>
                <td className="px-5 py-4">{u.name}</td>
                <td className="px-5 py-4">{u.nickname}</td>
                <td className="px-5 py-4">
                  <span className={USER_BADGE[u.status]}>{USER_LABEL[u.status]}</span>
                </td>
                <td className="px-5 py-4 text-muted">{dateTimeText(u.createdAt)}</td>
                <td className="px-5 py-4 text-muted">{u.suspendedAt ? dateTimeText(u.suspendedAt) : "-"}</td>
                <td className="max-w-48 truncate px-5 py-4 text-secondary" title={u.suspendReason ?? undefined}>
                  {u.suspendReason ?? "-"}
                </td>
                <td className="px-5 py-4 text-right">
                  <button
                    type="button"
                    className="btn"
                    disabled={busy}
                    onClick={() => open({ kind: u.status === "ACTIVE" ? "suspend" : "unsuspend", user: u })}
                  >
                    {u.status === "ACTIVE" ? "정지" : "해제"}
                  </button>
                </td>
              </tr>
            ))}
          </Table>
          <Pagination page={data.page} totalPages={data.totalPages} onChange={setPage} />
        </>
      )}

      {modal?.kind === "suspend" && (
        <SuspendModal
          user={modal.user}
          busy={busy}
          onClose={() => setModal(null)}
          onSubmit={(body) =>
            run(
              () => api<UserSuspended>(`/api/v1/admin/users/${modal.user.userId}/suspend`, { method: "POST", body }),
              (r) => {
                if (r.status === "SUSPENDED") {
                  return { text: `정지 완료, 환불 ${r.refunds.length}건`, error: false };
                }
                const failed = r.refunds.filter((refund) => refund.refundStatus !== "DONE");
                return {
                  text: `환불 실패 ${failed.length}건, 정지되지 않았습니다. 환불 처리 화면에서 다시 보내거나 다시 정지해 주세요`,
                  error: true,
                  details: failed.map((refund) => `예매 번호 ${refund.bookingId}`),
                };
              },
            )
          }
        />
      )}
      {modal?.kind === "unsuspend" && (
        <UnsuspendModal
          user={modal.user}
          busy={busy}
          onClose={() => setModal(null)}
          onSubmit={(body) =>
            run(
              () => api<UserUnsuspended>(`/api/v1/admin/users/${modal.user.userId}/unsuspend`, { method: "POST", body }),
              () => ({ text: `${modal.user.email}의 정지를 해제했습니다`, error: false }),
            )
          }
        />
      )}
    </>
  );
}

function SuspendModal({
  user,
  busy,
  onClose,
  onSubmit,
}: {
  user: AdminUser;
  busy: boolean;
  onClose: () => void;
  onSubmit: (body: { reason: string; refundBookings: boolean }) => void;
}) {
  const impact = useApi<UserSuspendImpact>(`/api/v1/admin/users/${user.userId}/suspend-impact`);
  const [reason, setReason] = useState("");
  const [confirmed, setConfirmed] = useState(false);
  const data = impact.data;
  const hasRefund = !!data && data.refundTargets.length > 0;
  // 결제 대기는 제한 시각이 지나면 풀린다. 가장 늦은 제한 시각 뒤에 다시 시도한다.
  const pendingUntil = data?.pendingBookings.map((b) => b.expiresAt).sort().at(-1);
  const refundingSchedule = !!data && data.scheduleCancelRefundBookings.length > 0;
  const blocked = !!pendingUntil || refundingSchedule;
  const ready = !!data && !blocked && !!reason.trim() && (!hasRefund || confirmed);

  return (
    <Modal title="회원 정지" onClose={onClose}>
      <form
        className="max-h-[70vh] space-y-5 overflow-y-auto"
        onSubmit={(e) => {
          e.preventDefault();
          if (ready) onSubmit({ reason: reason.trim(), refundBookings: hasRefund });
        }}
      >
        <p className="text-sm">
          <b>{user.email}</b> ({user.name}) 계정의 이용을 제한합니다. 정지하면 로그인이 끊기고 새 예매를 할 수 없습니다
        </p>
        {impact.loading && <Loading />}
        {impact.error && <ErrorBox error={impact.error} onRetry={impact.reload} />}
        {data && (
          <div className="space-y-4 text-sm">
            {pendingUntil && (
              <p role="alert" className="rounded-xl bg-accent-soft px-4 py-3 text-accent-strong">
                결제 대기 중인 예매가 있어 지금은 정지할 수 없습니다. {timeText(pendingUntil)} 이후 다시 시도해 주세요
              </p>
            )}
            {refundingSchedule && (
              <p role="alert" className="rounded-xl bg-accent-soft px-4 py-3 text-accent-strong">
                공연 취소로 환불이 진행 중인 예매 {data.scheduleCancelRefundBookings.length}건이 있어 정지할 수 없습니다. 환불이 끝난 뒤
                다시 시도해 주세요
              </p>
            )}
            {hasRefund ? (
              <div>
                <p className="mb-2 font-medium">전액 환불할 예매 {data.refundTargets.length}건</p>
                <ul className="max-h-48 divide-y divide-line overflow-y-auto">
                  {data.refundTargets.map((t) => (
                    <li key={t.bookingId} className="flex items-start justify-between gap-3 py-2">
                      <span>
                        <span className="block font-medium">{t.performanceTitle}</span>
                        <span className="block text-xs text-secondary">
                          {t.bookingNo} · {dateTimeText(t.scheduleStartAt)} · {t.seatCount}석
                        </span>
                      </span>
                      <span className="shrink-0">{won(t.refundAmount)}</span>
                    </li>
                  ))}
                </ul>
                <p className="mt-2 text-right font-medium">합계 {won(data.refundTotal)}</p>
              </div>
            ) : (
              <p className="text-secondary">환불할 예매가 없습니다</p>
            )}
            {data.shippedBookings.length > 0 && (
              <div>
                <p className="mb-1 font-medium">이미 발송되어 환불하지 않는 예매 {data.shippedBookings.length}건</p>
                <ul className="text-xs text-secondary">
                  {data.shippedBookings.map((b) => (
                    <li key={b.bookingId}>
                      {b.performanceTitle} · {dateTimeText(b.scheduleStartAt)}
                    </li>
                  ))}
                </ul>
              </div>
            )}
          </div>
        )}

        <Field label="정지 사유">
          <textarea className="input h-24 py-3" value={reason} maxLength={500} onChange={(e) => setReason(e.target.value)} required />
        </Field>
        {hasRefund && data && (
          <label className="flex items-start gap-2 text-sm">
            <input type="checkbox" className="mt-1" checked={confirmed} onChange={(e) => setConfirmed(e.target.checked)} />
            <span>
              위 예매 {data.refundTargets.length}건(총 {won(data.refundTotal)})을 전액 환불하고 정지합니다
            </span>
          </label>
        )}
        <div className="flex justify-end gap-2">
          <button type="button" className="btn" onClick={onClose}>
            닫기
          </button>
          <button type="submit" className="btn btn-primary" disabled={busy || !ready}>
            정지하기
          </button>
        </div>
      </form>
    </Modal>
  );
}

function UnsuspendModal({
  user,
  busy,
  onClose,
  onSubmit,
}: {
  user: AdminUser;
  busy: boolean;
  onClose: () => void;
  onSubmit: (body: { reason: string }) => void;
}) {
  const [reason, setReason] = useState("");

  return (
    <Modal title="정지 해제" onClose={onClose}>
      <form
        className="space-y-5"
        onSubmit={(e) => {
          e.preventDefault();
          if (reason.trim()) onSubmit({ reason: reason.trim() });
        }}
      >
        <div className="space-y-1 text-sm">
          <p>
            <b>{user.email}</b> ({user.name})
          </p>
          <p className="text-secondary">정지일 {user.suspendedAt ? dateTimeText(user.suspendedAt) : "-"}</p>
          <p className="whitespace-pre-wrap text-secondary">정지 사유 {user.suspendReason ?? "-"}</p>
          <p className="pt-1 text-xs text-muted">해제해도 정지하면서 환불한 예매는 되돌아오지 않습니다</p>
        </div>
        <Field label="해제 사유">
          <textarea className="input h-24 py-3" value={reason} maxLength={500} onChange={(e) => setReason(e.target.value)} required />
        </Field>
        <div className="flex justify-end gap-2">
          <button type="button" className="btn" onClick={onClose}>
            닫기
          </button>
          <button type="submit" className="btn btn-primary" disabled={busy || !reason.trim()}>
            해제하기
          </button>
        </div>
      </form>
    </Modal>
  );
}
