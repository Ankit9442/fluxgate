import { Component, computed, inject, signal } from '@angular/core';
import { rxResource } from '@angular/core/rxjs-interop';
import { forkJoin } from 'rxjs';

import { Api } from '../../core/api/api';
import { LoadState } from '../../shared/load-state';
import { formatLocalTime } from '../../shared/local-time';
import { NO_STATS, RANGES, Range, latency, percent, routeLabel } from './analytics-data';
import { LineChart } from './line-chart';

@Component({
  selector: 'app-analytics-page',
  imports: [LineChart, LoadState],
  templateUrl: './analytics-page.html',
})
export class AnalyticsPage {
  private readonly api = inject(Api);
  protected readonly ranges = RANGES;
  protected readonly percent = percent;

  protected readonly range = signal<Range>(RANGES[0]);
  protected readonly routeId = signal<string | null>(null);

  /** Only for names: statistics stay usable when it fails. */
  protected readonly routes = rxResource({ stream: () => this.api.routes() });
  private readonly routeList = computed(() =>
    this.routes.hasValue() ? this.routes.value() : undefined,
  );

  protected readonly data = rxResource({
    params: () => ({ range: this.range(), routeId: this.routeId() }),
    stream: ({ params }) => {
      const now = Date.now();
      // Both ends are sent: a from of exactly 30 days with the server's own "now" would be too long
      const from = new Date(now - params.range.ms).toISOString();
      const to = new Date(now).toISOString();
      return forkJoin({
        summary: this.api.summary(from, to),
        series: this.api.timeseries(from, to, params.range.interval, params.routeId),
      });
    },
  });

  private readonly summary = computed(() =>
    this.data.hasValue() ? this.data.value().summary : undefined,
  );

  protected readonly period = computed(() => {
    const summary = this.summary();
    return summary ? `${formatLocalTime(summary.from)} to ${formatLocalTime(summary.to)}` : '';
  });

  protected readonly totals = computed(() => {
    const summary = this.summary();
    const id = this.routeId();
    if (!summary || id === null) {
      return summary?.totals ?? NO_STATS;
    }
    return summary.routes.find((route) => route.routeId === id)?.stats ?? NO_STATS;
  });

  protected readonly rows = computed(() =>
    (this.summary()?.routes ?? [])
      .filter((route) => this.routeId() === null || route.routeId === this.routeId())
      .map((route) => ({ ...route, label: routeLabel(route.routeId, this.routeList()) })),
  );

  /** Current routes, plus deleted ones that still have statistics in this period. */
  protected readonly options = computed(() => {
    const ids = new Set([
      ...(this.routeList() ?? []).map((route) => route.id),
      ...(this.summary()?.routes ?? []).map((route) => route.routeId),
    ]);
    const chosen = this.routeId();
    if (chosen) {
      ids.add(chosen);
    }
    return [...ids].map((id) => ({ id, label: routeLabel(id, this.routeList()) }));
  });

  private readonly points = computed(() =>
    this.data.hasValue() ? this.data.value().series.points : [],
  );
  protected readonly labels = computed(() =>
    this.points().map((point) => formatLocalTime(point.start)),
  );
  protected readonly traffic = computed(() => [
    { label: 'Requests', data: this.points().map((p) => p.stats.requests) },
    // Includes rate limited requests, so those are not a line of their own
    { label: 'Client errors', data: this.points().map((p) => p.stats.clientErrors) },
    { label: 'Server errors', data: this.points().map((p) => p.stats.serverErrors) },
  ]);
  protected readonly latencies = computed(() =>
    (['p50Ms', 'p95Ms', 'p99Ms'] as const).map((key) => ({
      label: `${key.slice(0, 3)} (ms)`,
      data: this.points().map((p) => latency(p.stats, key)),
    })),
  );

  protected choose(range: Range): void {
    this.range.set(range);
  }

  protected refresh(): void {
    this.data.reload();
    this.routes.reload();
  }
}
