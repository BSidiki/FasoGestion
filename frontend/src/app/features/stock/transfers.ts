import { Component, inject, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { RouterLink } from '@angular/router';
import { Api } from '../../core/api';
import { Auth } from '../../core/auth';
import { FORMAT_PIPES } from '../../core/format';
import { Page, TransferSummary } from '../../core/models';
import { Notify } from '../../core/notify';
import { Pager } from '../../shared/pager';

@Component({
  selector: 'fg-transfers',
  imports: [FormsModule, RouterLink, Pager, ...FORMAT_PIPES],
  template: `
    <div class="page-head">
      <h1>Transferts entre dépôts</h1>
      @if (auth.has('STOCK_TRANSFER')) { <a routerLink="/transferts/nouveau" class="btn primary">Nouveau transfert</a> }
    </div>
    @if (page(); as p) {
      <div class="table-wrap card">
        <table class="table">
          <thead><tr><th>N°</th><th>Date</th><th>De</th><th>Vers</th><th class="num">Lignes</th><th>Statut</th></tr></thead>
          <tbody>
            @for (t of p.items; track t.id) {
              <tr class="clickable" [routerLink]="['/transferts', t.id]">
                <td><a [routerLink]="['/transferts', t.id]">{{ t.number || 'Brouillon' }}</a></td>
                <td>{{ t.transferredAt | dt }}</td><td>{{ t.sourceName }}</td><td>{{ t.destinationName }}</td>
                <td class="num">{{ t.lineCount }}</td>
                <td><span class="badge" [class]="'s-' + t.status">{{ t.status | label }}</span></td>
              </tr>
            } @empty {
              <tr><td colspan="6" class="empty">Aucun transfert.</td></tr>
            }
          </tbody>
        </table>
      </div>
      <fg-pager [page]="p.page" [size]="p.size" [total]="p.total" (go)="load($event)" />
    }
  `,
})
export class TransfersPage {
  readonly auth = inject(Auth);
  private readonly api = inject(Api);
  private readonly notify = inject(Notify);
  readonly page = signal<Page<TransferSummary> | null>(null);

  constructor() {
    this.load(0);
  }

  load(n: number): void {
    this.api.get<Page<TransferSummary>>('/stock-transfers', { page: n }).subscribe({ next: (p) => this.page.set(p), error: (e) => this.notify.error(e) });
  }
}
