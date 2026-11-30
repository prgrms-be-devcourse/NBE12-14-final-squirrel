"use client";

import { UserPlus } from "lucide-react";
import { useState } from "react";
import { ApiError, api, useApi } from "@/lib/api";
import { useAccount } from "@/lib/auth";
import { dateTimeText } from "@/lib/format";
import type { SellerInvited, SellerMember } from "@/lib/types";
import { ConsoleTitle, Field, Modal, Table } from "@/components/console";
import { Empty, ErrorBox, Loading } from "@/components/ui";

// 담당자 관리 (AUTH-23·26~28). 목록은 대표·담당자 모두 보고, 초대·비활성화·복구는 대표만 한다.
// 버튼을 숨기는 것은 안내일 뿐이고 막는 것은 서버(@PreAuthorize)다.
export default function SellerMembersPage() {
  const account = useAccount();
  const owner = account?.role === "SELLER_OWNER";
  const { data, error, loading, reload } = useApi<SellerMember[]>("/api/v1/seller/members");
  const [inviting, setInviting] = useState(false);
  const [editingPhone, setEditingPhone] = useState<SellerMember | null>(null);
  const [busyId, setBusyId] = useState<number | null>(null);
  const [message, setMessage] = useState<{ text: string; error: boolean } | null>(null);

  async function toggle(member: SellerMember) {
    const deactivate = member.status === "ACTIVE";
    const question = deactivate
      ? `${member.name}(${member.email}) 계정을 비활성화합니다. 로그인해 있던 화면도 다음 요청부터 막힙니다`
      : `${member.name}(${member.email}) 계정을 다시 사용합니다. 비밀번호는 예전 그대로입니다`;
    if (!window.confirm(question)) return;
    setBusyId(member.memberId);
    setMessage(null);
    try {
      await api(`/api/v1/seller/members/${member.memberId}/${deactivate ? "deactivate" : "reactivate"}`, { method: "POST" });
      setMessage({ text: `${member.name} 계정을 ${deactivate ? "비활성화" : "복구"}했습니다`, error: false });
      reload();
    } catch (e) {
      setMessage({ text: e instanceof ApiError ? e.message : "처리하지 못했습니다", error: true });
    } finally {
      setBusyId(null);
    }
  }

  return (
    <>
      <ConsoleTitle
        title="담당자"
        sub={owner ? "담당자를 초대하고 계정을 관리합니다" : "같은 회사의 계정입니다. 초대와 비활성화는 대표만 할 수 있습니다"}
        actions={
          owner && (
            <button type="button" className="btn btn-primary" onClick={() => setInviting(true)}>
              <UserPlus size={16} strokeWidth={1.5} />
              담당자 초대
            </button>
          )
        }
      />
      {message && (
        <p
          role="status"
          className={`mb-5 rounded-xl px-4 py-3 text-sm ${message.error ? "bg-accent-soft text-accent-strong" : "bg-[var(--ok-soft)] text-ok"}`}
        >
          {message.text}
        </p>
      )}
      {loading && <Loading />}
      {error && <ErrorBox error={error} onRetry={reload} />}
      {data && data.length === 0 && <Empty>계정이 없습니다</Empty>}
      {data && data.length > 0 && (
        <Table head={["이름", "이메일", "휴대폰", "역할", "상태", "만든 시각", ""]}>
          {data.map((m) => (
            <tr key={m.memberId} className={m.status === "INACTIVE" ? "text-muted" : ""}>
              <td className="px-5 py-3 font-medium">{m.name}</td>
              <td className="px-5 py-3">{m.email}</td>
              <td className="px-5 py-3">{m.phone}</td>
              <td className="px-5 py-3">{m.role === "OWNER" ? "대표" : "담당자"}</td>
              <td className="px-5 py-3">
                <span className={m.status === "ACTIVE" ? "badge badge-ok" : "badge"}>
                  {m.status === "ACTIVE" ? "사용 중" : "비활성"}
                </span>
              </td>
              <td className="px-5 py-3 text-muted">{dateTimeText(m.createdAt)}</td>
              <td className="px-5 py-3 text-right whitespace-nowrap">
                {/* 휴대폰은 사용 중인 계정만 바꿀 수 있다(비활성은 409). 대표 본인 번호는 내 계정에서 바꾼다 */}
                {owner && m.role !== "OWNER" && m.status === "ACTIVE" && (
                  <button type="button" className="btn mr-2" onClick={() => setEditingPhone(m)}>
                    휴대폰 변경
                  </button>
                )}
                {owner && m.role !== "OWNER" && (
                  <button type="button" className="btn" disabled={busyId === m.memberId} onClick={() => toggle(m)}>
                    {m.status === "ACTIVE" ? "비활성화" : "복구"}
                  </button>
                )}
              </td>
            </tr>
          ))}
        </Table>
      )}
      {editingPhone && (
        <PhoneModal
          member={editingPhone}
          onClose={() => setEditingPhone(null)}
          onSaved={(updated) => {
            setEditingPhone(null);
            setMessage({ text: `${updated.name}의 휴대폰 번호를 바꿨습니다`, error: false });
            reload();
          }}
        />
      )}
      {inviting && (
        <InviteModal
          onClose={() => setInviting(false)}
          onInvited={(invited) => {
            setInviting(false);
            setMessage({
              text: `${invited.email}로 초대 메일을 보냈습니다. 링크는 ${dateTimeText(invited.expiresAt)}까지 쓸 수 있습니다`,
              error: false,
            });
          }}
        />
      )}
    </>
  );
}

// 담당자 휴대폰 변경 (AUTH-33)
function PhoneModal({
  member,
  onClose,
  onSaved,
}: {
  member: SellerMember;
  onClose: () => void;
  onSaved: (updated: SellerMember) => void;
}) {
  const [phone, setPhone] = useState(member.phone);
  const [busy, setBusy] = useState(false);
  const [message, setMessage] = useState<string | null>(null);

  async function submit(event: React.FormEvent) {
    event.preventDefault();
    setBusy(true);
    setMessage(null);
    try {
      onSaved(await api<SellerMember>(`/api/v1/seller/members/${member.memberId}`, { method: "PATCH", body: { phone } }));
    } catch (e) {
      setMessage(e instanceof ApiError ? e.message : "저장하지 못했습니다");
      setBusy(false);
    }
  }

  return (
    <Modal title={`${member.name} 휴대폰 변경`} onClose={onClose}>
      <form onSubmit={submit} className="space-y-5">
        <Field label="휴대폰 (하이픈 없이)">
          <input className="input" inputMode="tel" placeholder="01012345678" value={phone} onChange={(e) => setPhone(e.target.value)} required />
        </Field>
        {message && (
          <p role="alert" className="text-sm text-accent-strong">
            {message}
          </p>
        )}
        <div className="flex justify-end gap-2">
          <button type="button" className="btn" onClick={onClose}>
            닫기
          </button>
          <button type="submit" className="btn btn-primary" disabled={busy}>
            저장
          </button>
        </div>
      </form>
    </Modal>
  );
}

function InviteModal({ onClose, onInvited }: { onClose: () => void; onInvited: (invited: SellerInvited) => void }) {
  const [email, setEmail] = useState("");
  const [busy, setBusy] = useState(false);
  const [message, setMessage] = useState<string | null>(null);

  async function submit(event: React.FormEvent) {
    event.preventDefault();
    setBusy(true);
    setMessage(null);
    try {
      onInvited(await api<SellerInvited>("/api/v1/seller/invitations", { method: "POST", body: { email: email.trim() } }));
    } catch (e) {
      setMessage(e instanceof ApiError ? e.message : "초대하지 못했습니다");
      setBusy(false);
    }
  }

  return (
    <Modal title="담당자 초대" onClose={onClose}>
      <form onSubmit={submit} className="space-y-5">
        <p className="text-sm text-secondary">
          받은 사람이 메일의 링크에서 이름·휴대폰·비밀번호를 정하면 담당자 계정이 생깁니다. 같은 이메일로 다시 초대하면 전에 보낸 링크는 쓸 수 없습니다
        </p>
        <Field label="이메일" hint="가입하면 이 이메일이 로그인 이메일이 됩니다">
          <input className="input" type="email" value={email} maxLength={255} onChange={(e) => setEmail(e.target.value)} required />
        </Field>
        {message && (
          <p role="alert" className="text-sm text-accent-strong">
            {message}
          </p>
        )}
        <div className="flex justify-end gap-2">
          <button type="button" className="btn" onClick={onClose}>
            닫기
          </button>
          <button type="submit" className="btn btn-primary" disabled={busy}>
            {busy ? "보내는 중" : "초대 메일 보내기"}
          </button>
        </div>
      </form>
    </Modal>
  );
}
