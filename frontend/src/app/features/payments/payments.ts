import { Component, inject, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { Api } from '../../core/api';
import { Auth } from '../../core/auth';
import { FORMAT_PIPES, dayEnd, dayStart } from '../../core/format';
import { Page, PaymentView } from '../../core/models';
import { Notify } from '../../core/notify';
import { Pager } from '../../shared/pager';

@Component({
  selector: 'fg-payments',
  imports: [FormsModule, Pager, ...FORMAT_PIPES],
  template: `
    <div class="page-head"><h1>Paiements</h1></div>
    <div class="filters card">
      <label>Du <input type="date" [(ngModel)]="from" (change)="load(0)" /></label>
      <label>Au <input type="date" [(ngModel)]="to" (change)="load(0)" /></label>
      <label>Sens
        <select [(ngModel)]="direction" (change)="load(0)">
          <option value="">Tous</option>
          <option value="IN">Reçus</option>
          <option value="OUT">Versés</option>
        </select>
      </label>
    </div>
    @if (page(); as p) {
      <div class="table-wrap card">
        <table class="table">
          <thead><tr><th>N°</th><th>Date</th><th>Tiers</th><th>Mode</th><th class="num">Reçu</th><th class="num">Versé</th><th></th></tr></thead>
          <tbody>
            @for (x of p.items; track x.id) {
              <tr [class.inactive]="x.status === 'CANCELLED'">
                <td>{{ x.number }}</td>
                <td>{{ x.date | dt }}</td>
                <td>{{ x.customerName || x.supplierName || x.notes || '' }}</td>
                <td>{{ x.method | label }}{{ x.reference ? ' · ' + x.reference : '' }}</td>
                <td class="num ok">{{ x.direction === 'IN' ? (x.amount | fcfa) : '' }}</td>
                <td class="num danger">{{ x.direction === 'OUT' ? (x.amount | fcfa) : '' }}</td>
                <td>
                  @if (x.status === 'CANCELLED') { <span class="badge s-CANCELLED">Annulé</span> }
                  @else if (auth.has('PAYMENT_MANAGE')) { <button type="button" class="btn small ghost" (click)="cancel(x)">Annuler</button> }
                </td>
              </tr>
            } @empty {
              <tr><td colspan="7" class="empty">Aucun paiement.</td></tr>
            }
          </tbody>
        </table>
      </div>
      <fg-pager [page]="p.page" [size]="p.size" [total]="p.total" (go)="load($event)" />
    }
  `,
})
export class PaymentsPage {
  readonly auth = inject(Auth);
  private readonly api = inject(Api);
  private readonly notify = inject(Notify);
  readonly page = signal<Page<PaymentView> | null>(null);
  from = '';
  to = '';
  direction = '';

  constructor() {
    this.load(0);
  }

  load(n: number): void {
    this.api
      .get<Page<PaymentView>>('/payments', { from: dayStart(this.from), to: dayEnd(this.to), direction: this.direction, page: n })
      .subscribe({ next: (p) => this.page.set(p), error: (e) => this.notify.error(e) });
  }

  cancel(x: PaymentView): void {
    const reason = prompt(`Motif de l'annulation du paiement ${x.number} :`);
    if (!reason?.trim()) return;
    this.api.post(`/payments/${x.id}/cancel`, { reason: reason.trim() }).subscribe({
      next: () => {
        this.notify.ok('Paiement annulé.');
        this.load(this.page()?.page ?? 0);
      },
      error: (e) => this.notify.error(e),
    });
  }
}
