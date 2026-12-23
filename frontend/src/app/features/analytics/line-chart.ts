import { Component, ElementRef, OnDestroy, effect, input, viewChild } from '@angular/core';
import {
  CategoryScale,
  Chart,
  Legend,
  LineController,
  LineElement,
  LinearScale,
  PointElement,
  Tooltip,
} from 'chart.js';

Chart.register(
  CategoryScale,
  Legend,
  LineController,
  LineElement,
  LinearScale,
  PointElement,
  Tooltip,
);

export interface Series {
  label: string;
  data: (number | null)[];
}

/** Colour-blind-checked order; the dashes mean colour is never the only difference. */
const STYLES = [
  { color: '#257de0', dash: [] },
  { color: '#f47230', dash: [6, 3] },
  { color: '#00b894', dash: [2, 3] },
];

/** A canvas cannot be read by a screen reader, so the same numbers follow as a table. */
@Component({
  selector: 'app-line-chart',
  template: `
    <figure class="card">
      <figcaption>{{ heading() }}</figcaption>
      <div class="chart"><canvas #canvas aria-hidden="true"></canvas></div>
      <details>
        <summary>Show as table</summary>
        <div class="table-scroll tall" tabindex="0" role="region" [attr.aria-label]="heading()">
          <table>
            <thead>
              <tr>
                <th scope="col">Time</th>
                @for (line of series(); track line.label) {
                  <th scope="col">{{ line.label }}</th>
                }
              </tr>
            </thead>
            <tbody>
              @for (label of labels(); track $index; let row = $index) {
                <tr>
                  <th scope="row">{{ label }}</th>
                  @for (line of series(); track line.label) {
                    <td>{{ line.data[row] ?? '–' }}</td>
                  }
                </tr>
              }
            </tbody>
          </table>
        </div>
      </details>
    </figure>
  `,
})
export class LineChart implements OnDestroy {
  readonly heading = input.required<string>();
  readonly labels = input.required<string[]>();
  readonly series = input.required<Series[]>();

  private readonly canvas = viewChild.required<ElementRef<HTMLCanvasElement>>('canvas');
  private chart: Chart<'line', (number | null)[], string> | null = null;

  constructor() {
    effect(() => {
      const element = this.canvas().nativeElement;
      const data = {
        labels: this.labels(),
        datasets: this.series().map((line, index) => ({
          label: line.label,
          data: line.data,
          borderColor: STYLES[index].color,
          backgroundColor: STYLES[index].color,
          borderDash: STYLES[index].dash,
          borderWidth: 2,
          // A lone minute between two gaps would otherwise be invisible
          pointRadius: line.data.map((value, i) =>
            value !== null && line.data[i - 1] == null && line.data[i + 1] == null ? 3 : 0,
          ),
        })),
      };
      this.chart?.destroy();
      this.chart = element.getContext('2d')
        ? new Chart(element, {
            type: 'line',
            data,
            options: {
              animation: false,
              maintainAspectRatio: false,
              interaction: { mode: 'index', intersect: false },
              // Line samples, so that the legend shows the dashes too
              plugins: { legend: { labels: { usePointStyle: true, pointStyle: 'line' } } },
              scales: {
                x: { grid: { display: false }, ticks: { maxTicksLimit: 8, maxRotation: 0 } },
                y: { beginAtZero: true, ticks: { precision: 0 } },
              },
            },
          })
        : null;
    });
  }

  ngOnDestroy(): void {
    this.chart?.destroy();
  }
}
