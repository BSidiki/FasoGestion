import { Component, inject, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { RouterLink } from '@angular/router';
import { Api } from '../../core/api';
import { FORMAT_PIPES, dayEnd, dayStart, today } from '../../core/format';
import { Page, SaleSummary, StoreLocation } from '../../core/models';
import { Notify } from '../../core/notify';
import { RefData, nameOf } from '../../core/refdata';
import { Pager } from '../../shared/pager';

@Component({
  selector: 'fg-sales-list',
  imports: [FormsModule, RouterLink, Pager, ...FORMAT_PIPES],
  template: `
    <div class="page-head">
      <h1>Ventes</h1>
      <a routerLink="/vente" class="btn primary">Nouvelle vente</a>
    </div>
    <div class="filters card">
      <label>Du <input type="date" [(ngModel)]="from" (change)="load(0)" /></label>
      <label>Au <input type="date" [(ngModel)]="to" (change)="load(0)" /></label>
      <label>Statut
        <select [(ngModel)]="status" (change)="load(0)">
          <option value="">Tous</option>
          <option value="VALIDATED">Validées</option>
          <option value="PARTIALLY_RETURNED">Retour partiel</option>
          <option value="RETURNED">Retournées</option>
          <option value="CANCELLED">Annulées</option>
          <option value="DRAFT">Brouillons</option>
        </select>
      </label>
      @if (stores().length > 1) {
        <label>Boutique
          <select [(ngModel)]="storeId" (change)="load(0)">
            <option value="">Toutes</option>
            @for (s of stores(); track s.id) { <option [value]="s.id">{{ s.name }}</option> }
          </select>
        </label>
      }
    </div>
    @if (page(); as p) {
      <div class="summary-line">
        Total affiché : <strong>{{ sum(p.items, 'totalAmount') | fcfa }}</strong> · encaissé {{ sum(p.items, 'amountPaid') | fcfa }}
      </div>
      <div class="table-wrap card">
        <table class="table">
          <thead><tr><th>N°</th><th>Date</th><th>Client</th><th class="hide-sm">Boutique</th><th>Statut</th><th class="num">Total</th><th class="num">Payé</th></tr></thead>
          <tbody>
            @for (s of p.items; track s.id) {
              <tr class="clickable" [routerLink]="['/ventes', s.id]">
                <td><a [routerLink]="['/ventes', s.id]">{{ s.number || 'Brouillon' }}</a></td>
                <td>{{ s.saleDate | dt }}</td>
                <td>{{ s.customerName || 'Passage' }}</td>
                <td class="hide-sm">{{ storeName(s.storeLocationId) }}</td>
                <td><span class="badge" [class]="'s-' + s.status">{{ s.status | label }}</span></td>
                <td class="num">{{ s.totalAmount | fcfa }}</td>
                <td class="num" [class.danger]="s.amountPaid < s.totalAmount && s.status !== 'CANCELLED'">{{ s.amountPaid | fcfa }}</td>
              </tr>
            } @empty {
              <tr><td colspan="7" class="empty">Aucune vente sur cette période.</td></tr>
            }
          </tbody>
        </table>
      </div>
      <fg-pager [page]="p.page" [size]="p.size" [total]="p.total" (go)="load($event)" />
    }
  `,
})
export class SalesListPage {
  private readonly api = inject(Api);
  private readonly notify = inject(Notify);
  from = today();
  to = today();
  status = '';
  storeId = '';
  readonly stores = signal<StoreLocation[]>([]);
  readonly page = signal<Page<SaleSummary> | null>(null);

  constructor() {
    inject(RefData).storeLocations().subscribe((s) => this.stores.set(s));
    this.load(0);
  }

  load(n: number): void {
    this.api
      .get<Page<SaleSummary>>('/sales', {
        from: dayStart(this.from), to: dayEnd(this.to), status: this.status, storeLocationId: this.storeId, page: n, size: 50,
      })
      .subscribe({ next: (p) => this.page.set(p), error: (e) => this.notify.error(e) });
  }

  storeName(id: string): string {
    return nameOf(this.stores(), id);
  }

  sum(items: SaleSummary[], f: 'totalAmount' | 'amountPaid'): number {
    return items.filter((s) => s.status !== 'CANCELLED' && s.status !== 'DRAFT').reduce((a, s) => a + s[f], 0);
  }
}
