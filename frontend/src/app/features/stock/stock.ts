import { Component, inject, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { ActivatedRoute } from '@angular/router';
import { Subject, debounceTime } from 'rxjs';
import { Api } from '../../core/api';
import { Auth } from '../../core/auth';
import { FORMAT_PIPES, dayEnd, dayStart } from '../../core/format';
import { Page, Product, StockBalance, StockLocation, StockMovement } from '../../core/models';
import { Notify } from '../../core/notify';
import { RefData, nameOf } from '../../core/refdata';
import { Pager } from '../../shared/pager';
import { ProductPicker } from '../../shared/product-picker';

type Tab = 'etat' | 'mouvements' | 'ajuster';

@Component({
  selector: 'fg-stock',
  imports: [FormsModule, Pager, ProductPicker, ...FORMAT_PIPES],
  template: `
    <div class="page-head"><h1>Stock</h1></div>
    <div class="tabs">
      <button type="button" [class.active]="tab() === 'etat'" (click)="tab.set('etat')">État du stock</button>
      <button type="button" [class.active]="tab() === 'mouvements'" (click)="tab.set('mouvements')">Mouvements</button>
      @if (auth.has('STOCK_ADJUST')) { <button type="button" [class.active]="tab() === 'ajuster'" (click)="tab.set('ajuster')">Stock initial / pertes</button> }
    </div>

    @switch (tab()) {
      @case ('etat') {
        <div class="filters card">
          <input type="search" placeholder="Rechercher un produit" [(ngModel)]="q" (ngModelChange)="search$.next()" aria-label="Rechercher" />
          <label>Dépôt
            <select [(ngModel)]="depot" (change)="loadBalances(0)">
              <option value="">Tous</option>
              @for (d of depots(); track d.id) { <option [value]="d.id">{{ d.name }}</option> }
            </select>
          </label>
          <label class="check"><input type="checkbox" [(ngModel)]="alertOnly" (change)="loadBalances(0)" /> Sous le minimum</label>
        </div>
        @if (balances(); as p) {
          <div class="summary-line">Valeur affichée (au coût moyen) : <strong>{{ value(p.items) | fcfa }}</strong></div>
          <div class="table-wrap card">
            <table class="table">
              <thead><tr><th>Produit</th><th class="hide-sm">Dépôt</th><th class="num">Quantité</th><th class="num hide-sm">Coût moyen</th><th class="num">Valeur</th></tr></thead>
              <tbody>
                @for (b of p.items; track b.productId + b.stockLocationId) {
                  <tr>
                    <td>{{ b.productName }} @if (b.belowMinimum) { <span class="badge s-CANCELLED">sous le minimum</span> }</td>
                    <td class="hide-sm">{{ b.stockLocationName }}</td>
                    <td class="num" [class.danger]="b.belowMinimum">{{ b.quantityOnHand | qty }} {{ b.baseUnitSymbol }}</td>
                    <td class="num hide-sm">{{ b.averageUnitCost | fcfa }}</td>
                    <td class="num">{{ b.stockValue | fcfa }}</td>
                  </tr>
                } @empty {
                  <tr><td colspan="5" class="empty">Aucun stock.</td></tr>
                }
              </tbody>
            </table>
          </div>
          <fg-pager [page]="p.page" [size]="p.size" [total]="p.total" (go)="loadBalances($event)" />
        }
      }
      @case ('mouvements') {
        <div class="filters card">
          <div class="grow">
            @if (mvProduct(); as mp) {
              <span>Produit : <strong>{{ mp.name }}</strong></span>
              <button type="button" class="btn small ghost" (click)="mvProduct.set(null); loadMovements(0)">✕</button>
            } @else {
              <fg-product-picker placeholder="Filtrer sur un produit…" (picked)="mvProduct.set($event); loadMovements(0)" />
            }
          </div>
          <label>Du <input type="date" [(ngModel)]="from" (change)="loadMovements(0)" /></label>
          <label>Au <input type="date" [(ngModel)]="to" (change)="loadMovements(0)" /></label>
        </div>
        @if (movements(); as p) {
          <div class="table-wrap card">
            <table class="table">
              <thead><tr><th>Date</th><th>Type</th><th class="hide-sm">Dépôt</th><th class="num">Quantité</th><th class="num">Stock après</th><th class="hide-sm">Note</th></tr></thead>
              <tbody>
                @for (m of p.items; track m.id) {
                  <tr>
                    <td>{{ m.occurredAt | dt }}</td>
                    <td>{{ m.type | label }}</td>
                    <td class="hide-sm">{{ depotName(m.stockLocationId) }}</td>
                    <td class="num" [class.ok]="m.quantityDelta > 0" [class.danger]="m.quantityDelta < 0">{{ m.quantityDelta > 0 ? '+' : '' }}{{ m.quantityDelta | qty }}</td>
                    <td class="num">{{ m.quantityAfter | qty }}</td>
                    <td class="hide-sm">{{ m.note }}</td>
                  </tr>
                } @empty {
                  <tr><td colspan="6" class="empty">Aucun mouvement.</td></tr>
                }
              </tbody>
            </table>
          </div>
          <fg-pager [page]="p.page" [size]="p.size" [total]="p.total" (go)="loadMovements($event)" />
        }
      }
      @case ('ajuster') {
        <div class="card form-grid">
          <div class="full">
            @if (adjProduct(); as ap) {
              <p>Produit : <strong>{{ ap.name }}</strong> <button type="button" class="btn small ghost" (click)="adjProduct.set(null)">Changer</button></p>
              <p class="muted small-text">Quantités en unité de base ({{ baseSymbol(ap) }}).</p>
            } @else {
              <fg-product-picker (picked)="adjProduct.set($event)" />
            }
          </div>
          <label>Dépôt
            <select [(ngModel)]="adjDepot">
              @for (d of depots(); track d.id) { <option [value]="d.id">{{ d.name }}</option> }
            </select>
          </label>
          <label>Quantité <input type="number" inputmode="decimal" min="0" step="any" [(ngModel)]="adjQty" /></label>
        </div>
        <div class="two-cols">
          <div class="card">
            <h3>Stock initial</h3>
            <p class="muted small-text">À la mise en service : la quantité déjà présente et son coût d'achat unitaire. Une seule fois par produit et par dépôt.</p>
            <label>Coût unitaire (FCFA) <input type="number" inputmode="decimal" min="0" step="any" [(ngModel)]="adjCost" /></label>
            <button type="button" class="btn primary" [disabled]="!adjProduct() || !adjQty" (click)="initial()">Enregistrer le stock initial</button>
          </div>
          <div class="card">
            <h3>Perte ou casse</h3>
            <p class="muted small-text">Produit périmé, cassé, volé… Le stock diminue au coût moyen.</p>
            <label>Motif <input [(ngModel)]="adjReason" maxlength="500" /></label>
            <button type="button" class="btn danger-btn" [disabled]="!adjProduct() || !adjQty || !adjReason" (click)="loss()">Enregistrer la perte</button>
          </div>
        </div>
      }
    }
  `,
})
export class StockPage {
  readonly auth = inject(Auth);
  private readonly api = inject(Api);
  private readonly notify = inject(Notify);
  readonly tab = signal<Tab>('etat');
  readonly depots = signal<StockLocation[]>([]);
  readonly balances = signal<Page<StockBalance> | null>(null);
  readonly movements = signal<Page<StockMovement> | null>(null);
  readonly mvProduct = signal<Product | null>(null);
  readonly adjProduct = signal<Product | null>(null);
  readonly search$ = new Subject<void>();
  q = '';
  depot = '';
  alertOnly = false;
  from = '';
  to = '';
  adjDepot = '';
  adjQty: number | null = null;
  adjCost: number | null = null;
  adjReason = '';

  constructor() {
    this.alertOnly = inject(ActivatedRoute).snapshot.queryParamMap.has('alerte');
    inject(RefData).stockLocations().subscribe((d) => {
      this.depots.set(d.filter((x) => x.active));
      this.adjDepot = this.depots()[0]?.id ?? '';
    });
    this.search$.pipe(debounceTime(300)).subscribe(() => this.loadBalances(0));
    this.loadBalances(0);
    this.loadMovements(0);
  }

  loadBalances(n: number): void {
    this.api
      .get<Page<StockBalance>>('/stock', { q: this.q.trim(), stockLocationId: this.depot, belowMinimum: this.alertOnly, page: n })
      .subscribe({ next: (p) => this.balances.set(p), error: (e) => this.notify.error(e) });
  }

  loadMovements(n: number): void {
    this.api
      .get<Page<StockMovement>>('/stock/movements', { productId: this.mvProduct()?.id, from: dayStart(this.from), to: dayEnd(this.to), page: n })
      .subscribe({ next: (p) => this.movements.set(p), error: (e) => this.notify.error(e) });
  }

  value(items: StockBalance[]): number {
    return items.reduce((a, b) => a + (b.stockValue ?? 0), 0);
  }

  depotName(id: string): string {
    return nameOf(this.depots(), id);
  }

  baseSymbol(p: Product): string {
    return p.packagings.find((x) => x.baseUnit)?.unitSymbol ?? '';
  }

  initial(): void {
    const p = this.adjProduct();
    if (!p) return;
    this.api
      .post('/stock/initial', { stockLocationId: this.adjDepot, productId: p.id, quantity: this.adjQty, unitCost: Number(this.adjCost) || 0 })
      .subscribe({ next: () => this.adjusted('Stock initial enregistré.'), error: (e) => this.notify.error(e) });
  }

  loss(): void {
    const p = this.adjProduct();
    if (!p) return;
    this.api
      .post('/stock/losses', { stockLocationId: this.adjDepot, productId: p.id, quantity: this.adjQty, reason: this.adjReason })
      .subscribe({ next: () => this.adjusted('Perte enregistrée.'), error: (e) => this.notify.error(e) });
  }

  private adjusted(msg: string): void {
    this.notify.ok(msg);
    this.adjProduct.set(null);
    this.adjQty = null;
    this.adjCost = null;
    this.adjReason = '';
    this.loadBalances(0);
    this.loadMovements(0);
  }
}
