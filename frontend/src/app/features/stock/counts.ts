import { Component, inject, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { Api } from '../../core/api';
import { Auth } from '../../core/auth';
import { FORMAT_PIPES } from '../../core/format';
import { CountSummary, Page } from '../../core/models';
import { Notify } from '../../core/notify';
import { Pager } from '../../shared/pager';

@Component({
  selector: 'fg-counts',
  imports: [RouterLink, Pager, ...FORMAT_PIPES],
  template: `
    <div class="page-head">
      <h1>Inventaires</h1>
      @if (auth.has('INVENTORY_MANAGE')) { <a routerLink="/inventaires/nouveau" class="btn primary">Nouvel inventaire</a> }
    </div>
    @if (page(); as p) {
      <div class="table-wrap card">
        <table class="table">
          <thead><tr><th>N°</th><th>Date</th><th>Dépôt</th><th class="num">Produits</th><th>Statut</th></tr></thead>
          <tbody>
            @for (c of p.items; track c.id) {
              <tr class="clickable" [routerLink]="['/inventaires', c.id]">
                <td><a [routerLink]="['/inventaires', c.id]">{{ c.number || 'Brouillon' }}</a></td>
                <td>{{ c.countedAt | dt }}</td><td>{{ c.stockLocationName }}</td><td class="num">{{ c.lineCount }}</td>
                <td><span class="badge" [class]="'s-' + c.status">{{ c.status | label }}</span></td>
              </tr>
            } @empty {
              <tr><td colspan="5" class="empty">Aucun inventaire.</td></tr>
            }
          </tbody>
        </table>
      </div>
      <fg-pager [page]="p.page" [size]="p.size" [total]="p.total" (go)="load($event)" />
    }
  `,
})
export class CountsPage {
  readonly auth = inject(Auth);
  private readonly api = inject(Api);
  private readonly notify = inject(Notify);
  readonly page = signal<Page<CountSummary> | null>(null);

  constructor() {
    this.load(0);
  }

  load(n: number): void {
    this.api.get<Page<CountSummary>>('/inventory-counts', { page: n }).subscribe({ next: (p) => this.page.set(p), error: (e) => this.notify.error(e) });
  }
}
