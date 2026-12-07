import { busanDream } from "@/lib/venue-layouts/busan-dream";
import { chungmuGrand } from "@/lib/venue-layouts/chungmu-grand";
import { concertArena44 } from "@/lib/venue-layouts/concert-arena-44";
import { daeguOpera } from "@/lib/venue-layouts/daegu-opera";
import { daejeonArthall } from "@/lib/venue-layouts/daejeon-arthall";
import { ggacGrand } from "@/lib/venue-layouts/ggac-grand";
import { gwangjuGrand } from "@/lib/venue-layouts/gwangju-grand";
import { incheonGrand } from "@/lib/venue-layouts/incheon-grand";
import { kspoDome } from "@/lib/venue-layouts/kspo-dome";
import { ntokHaeoreum } from "@/lib/venue-layouts/ntok-haeoreum";
import { olympicHall } from "@/lib/venue-layouts/olympic-hall";
import { sacIbk } from "@/lib/venue-layouts/sac-ibk";
import { sacJayu } from "@/lib/venue-layouts/sac-jayu";
import { sacTowol } from "@/lib/venue-layouts/sac-towol";
import type { VenueLayout } from "@/lib/venue-layouts/types";

// layoutKey → 도면. 도면이 없는 공연장(layoutKey 가 비었거나 등록되지 않음)은 null 이고,
// 화면은 층별 구역 격자(기본 도면)로 그린다.
const LAYOUTS: Record<string, VenueLayout> = {
  [chungmuGrand.key]: chungmuGrand,
  [concertArena44.key]: concertArena44,
  [sacJayu.key]: sacJayu,
  [sacIbk.key]: sacIbk,
  [sacTowol.key]: sacTowol,
  [ntokHaeoreum.key]: ntokHaeoreum,
  [busanDream.key]: busanDream,
  [daeguOpera.key]: daeguOpera,
  [daejeonArthall.key]: daejeonArthall,
  [ggacGrand.key]: ggacGrand,
  [gwangjuGrand.key]: gwangjuGrand,
  [incheonGrand.key]: incheonGrand,
  [kspoDome.key]: kspoDome,
  [olympicHall.key]: olympicHall,
};

export function getVenueLayout(layoutKey: string | null | undefined): VenueLayout | null {
  return layoutKey ? (LAYOUTS[layoutKey] ?? null) : null;
}
