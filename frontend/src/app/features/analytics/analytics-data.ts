import { Route, Stats } from '../../core/api/models';

export const RANGES = [
  { id: '1h', label: 'Last hour', ms: 3_600_000, interval: '1m' },
  { id: '24h', label: 'Last 24 hours', ms: 86_400_000, interval: '15m' },
  { id: '7d', label: 'Last 7 days', ms: 7 * 86_400_000, interval: '1h' },
  { id: '30d', label: 'Last 30 days', ms: 30 * 86_400_000, interval: '6h' },
] as const;

export type Range = (typeof RANGES)[number];

export const NO_STATS: Stats = {
  requests: 0,
  clientErrors: 0,
  serverErrors: 0,
  rateLimited: 0,
  errorRate: 0,
  p50Ms: 0,
  p95Ms: 0,
  p99Ms: 0,
};

/** The route's path. Without the route list nothing can be called deleted. */
export function routeLabel(routeId: string, routes: Route[] | undefined): string {
  const short = routeId.slice(0, 6);
  if (!routes) {
    return `Route ${short}`;
  }
  return routes.find((route) => route.id === routeId)?.path ?? `Deleted route ${short}`;
}

/** The server sends 0 where there was nothing, which is not a latency of 0 ms. */
export function latency(stats: Stats, percentile: 'p50Ms' | 'p95Ms' | 'p99Ms'): number | null {
  return stats.requests === 0 ? null : stats[percentile];
}

export function percent(rate: number): string {
  return new Intl.NumberFormat(undefined, { style: 'percent', maximumFractionDigits: 2 }).format(
    rate,
  );
}
