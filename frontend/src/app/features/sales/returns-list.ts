import { Component, inject, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { RouterLink } from '@angular/router';
import { Api } from '../../core/api';
import { FORMAT_PIPES, dayEnd, dayStart } from '../../core/format';
import { Page, ReturnSummary } from '../../core/models';
import { Notify } from '../../core/notify';
import { Pager } from '../../shared/pager';

@Component({
  selector: 'fg-returns-list',
  imports: [FormsModule, RouterLink, Pager, ...FORMAT_PIPES],
  template: `
    <div class="page-head"><h1>Retours clients</h1></div>
    <p class="muted">Pour enregistrer un retour, ouvrez la vente concernée puis « Retour client ».</p>
    <div class="filters card">
      <label>Du <input type="date" [(ngModel)]="from" (change)="load(0)" /></label>
      <label>Au <input type="date" [(ngModel)]="to" (change)="load(0)" /></label>
    </div>
    @if (page(); as p) {
      <div class="table-wrap card">
        <table class="table">
          <thead><tr><th>N°</th><th>Date</th><th>Vente</th><th>Client</th><th>Statut</th><th class="num">Avoir</th></tr></thead>
          <tbody>
            @for (r of p.items; track r.id) {
              <tr class="clickable" [routerLink]="['/retours', r.id]">
                <td><a [routerLink]="['/retours', r.id]">{{ r.number || 'Brouillon' }}</a></td>
                <td>{{ r.returnedAt | dt }}</td>
                <td>{{ r.saleNumber }}</td>
                <td>{{ r.customerName || 'Passage' }}</td>
                <td><span class="badge" [class]="'s-' + r.status">{{ r.status | label }}</span></td>
                <td class="num">{{ r.totalCredit | fcfa }}</td>
              </tr>
            } @empty {
              <tr><td colspan="6" class="empty">Aucun retour.</td></tr>
            }
          </tbody>
        </table>
      </div>
      <fg-pager [page]="p.page" [size]="p.size" [total]="p.total" (go)="load($event)" />
    }
  `,
})
export class ReturnsListPage {
  private readonly api = inject(Api);
  private readonly notify = inject(Notify);
  from = '';
  to = '';
  readonly page = signal<Page<ReturnSummary> | null>(null);

  constructor() {
    this.load(0);
  }

  load(n: number): void {
    this.api
      .get<Page<ReturnSummary>>('/sales-returns', { from: dayStart(this.from), to: dayEnd(this.to), page: n })
      .subscribe({ next: (p) => this.page.set(p), error: (e) => this.notify.error(e) });
  }
}
