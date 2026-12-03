"use client";

import { useState } from "react";
import { useApi } from "@/lib/api";
import { auditActionLabel, auditTargetLabel, auditValueText } from "@/lib/audit";
import { dateTimeText } from "@/lib/format";
import type { Page, SellerAuditLog } from "@/lib/types";
import { ConsoleTitle, Table } from "@/components/console";
import { Empty, ErrorBox, Loading, Pagination } from "@/components/ui";

const ACTOR_LABEL: Record<SellerAuditLog["actorType"], string> = { SELLER: "판매자", ADMIN: "관리자", SYSTEM: "시스템" };

// 내 사업체 변경 이력 (SLR-43). 관리자가 우리 회차·공연을 바꾼 기록도 함께 나온다.
export default function SellerAuditLogsPage() {
  const [page, setPage] = useState(0);
  const { data, error, loading, refreshing, reload } = useApi<Page<SellerAuditLog>>(
    "/api/v1/seller/audit-logs",
    { page, size: 20 },
    { keepPrevious: true },
  );

  return (
    <>
      <ConsoleTitle title="변경 이력" sub="우리 사업체의 변경 내역을 최신순으로 보여 줍니다" />
      {loading && <Loading />}
      {error && <ErrorBox error={error} onRetry={reload} />}
      {data && data.content.length === 0 && <Empty>변경 이력이 없습니다</Empty>}
      {data && data.content.length > 0 && (
        <div className={refreshing ? "refreshing" : ""}>
          <Table head={["시각", "행위자", "대상", "행동", "변경 전", "변경 후"]}>
            {data.content.map((log) => (
              <tr key={log.auditLogId} className="align-top">
                <td className="px-5 py-3 whitespace-nowrap text-muted">{dateTimeText(log.createdAt)}</td>
                <td className="px-5 py-3 whitespace-nowrap">
                  {ACTOR_LABEL[log.actorType]}
                  {log.actorId !== null && <span className="block text-xs text-muted">번호 {log.actorId}</span>}
                </td>
                <td className="px-5 py-3 whitespace-nowrap">
                  {auditTargetLabel(log.targetType)}
                  <span className="block text-xs text-muted">번호 {log.targetId}</span>
                </td>
                <td className="px-5 py-3 whitespace-nowrap">{auditActionLabel(log.action)}</td>
                <td className="px-5 py-3 text-xs whitespace-pre-wrap text-secondary">{auditValueText(log.before, log.targetType)}</td>
                <td className="px-5 py-3 text-xs whitespace-pre-wrap text-secondary">{auditValueText(log.after, log.targetType)}</td>
              </tr>
            ))}
          </Table>
          <Pagination page={data.page} totalPages={data.totalPages} onChange={setPage} />
        </div>
      )}
    </>
  );
}
