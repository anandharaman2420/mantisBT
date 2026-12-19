import { AfterViewInit, Component, ElementRef, Input, OnChanges, OnDestroy, ViewChild, inject } from '@angular/core';
import * as echarts from 'echarts';
import type { ChartOption } from '../pages/project-features.logic';

/** Thin ECharts wrapper (the single chart library for Phase 11 dashboards/widgets). */
@Component({
  selector: 'app-echart',
  standalone: true,
  template: `<div #host class="echart-host" [style.height.px]="height"></div>`,
  styles: [`
    :host { display: block; width: 100%; min-width: 0; overflow: hidden; }
    .echart-host { width: 100%; min-height: 120px; overflow: hidden; }
  `]
})
export class EChartComponent implements AfterViewInit, OnChanges, OnDestroy {
  @ViewChild('host', { static: true }) host!: ElementRef<HTMLDivElement>;
  @Input() option: ChartOption | null = null;
  @Input() height = 240;
  private chart: echarts.ECharts | null = null;
  private resizeHandler = () => this.chart?.resize();
  private observer: ResizeObserver | null = null;

  ngAfterViewInit(): void {
    this.chart = echarts.init(this.host.nativeElement);
    this.render();
    window.addEventListener('resize', this.resizeHandler);
    if (typeof ResizeObserver !== 'undefined') {
      this.observer = new ResizeObserver(() => this.chart?.resize());
      this.observer.observe(this.host.nativeElement);
    }
  }

  ngOnChanges(): void {
    this.render();
  }

  ngOnDestroy(): void {
    window.removeEventListener('resize', this.resizeHandler);
    this.observer?.disconnect();
    this.chart?.dispose();
    this.chart = null;
  }

  private render(): void {
    if (!this.chart || !this.option) return;
    this.chart.setOption(this.option, true);
  }
}
