import { Component, inject, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { RouterLink } from '@angular/router';
import { Api } from '../../core/api';
import { Auth } from '../../core/auth';
import { FORMAT_PIPES } from '../../core/format';
import { Page, PurchaseSummary } from '../../core/models';
import { Notify } from '../../core/notify';
import { Pager } from '../../shared/pager';

@Component({
  selector: 'fg-purchases-list',
  imports: [FormsModule, RouterLink, Pager, ...FORMAT_PIPES],
  template: `
    <div class="page-head">
      <h1>Achats</h1>
      @if (auth.has('PURCHASE_MANAGE')) { <a routerLink="/achats/nouveau" class="btn primary">Nouvel achat</a> }
    </div>
    <div class="filters card">
      <label>Statut
        <select [(ngModel)]="status" (change)="load(0)">
          <option value="">Tous</option>
          <option value="DRAFT">Brouillons</option>
          <option value="CONFIRMED">Confirmés (à recevoir)</option>
          <option value="PARTIALLY_RECEIVED">Reçus en partie</option>
          <option value="RECEIVED">Reçus</option>
          <option value="CANCELLED">Annulés</option>
        </select>
      </label>
    </div>
    @if (page(); as p) {
      <div class="table-wrap card">
        <table class="table">
          <thead><tr><th>N°</th><th>Date</th><th>Fournisseur</th><th>Statut</th><th class="num">Total</th><th class="num">Payé</th></tr></thead>
          <tbody>
            @for (x of p.items; track x.id) {
              <tr class="clickable" [routerLink]="['/achats', x.id]">
                <td><a [routerLink]="['/achats', x.id]">{{ x.number || 'Brouillon' }}</a></td>
                <td>{{ x.purchaseDate | dt: true }}</td>
                <td>{{ x.supplierName }}</td>
                <td><span class="badge" [class]="'s-' + x.status">{{ x.status | label }}</span></td>
                <td class="num">{{ x.totalAmount | fcfa }}</td>
                <td class="num">{{ x.amountPaid | fcfa }}</td>
              </tr>
            } @empty {
              <tr><td colspan="6" class="empty">Aucun achat.</td></tr>
            }
          </tbody>
        </table>
      </div>
      <fg-pager [page]="p.page" [size]="p.size" [total]="p.total" (go)="load($event)" />
    }
  `,
})
export class PurchasesListPage {
  readonly auth = inject(Auth);
  private readonly api = inject(Api);
  private readonly notify = inject(Notify);
  readonly page = signal<Page<PurchaseSummary> | null>(null);
  status = '';

  constructor() {
    this.load(0);
  }

  load(n: number): void {
    this.api.get<Page<PurchaseSummary>>('/purchases', { status: this.status, page: n }).subscribe({
      next: (p) => this.page.set(p),
      error: (e) => this.notify.error(e),
    });
  }
}
