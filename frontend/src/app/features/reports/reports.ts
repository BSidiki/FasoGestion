import { Component, computed, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { FormsModule } from '@angular/forms';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { Observable } from 'rxjs';
import { Api, Params } from '../../core/api';
import { FORMAT_PIPES, today } from '../../core/format';
import { Notify } from '../../core/notify';
import { RefData } from '../../core/refdata';
import { BrandingStore } from '../../core/branding';
import {
  CashReport,
  DebtsReport,
  ExpensesReport,
  ProductsReport,
  SalesReport,
  StockAlertsReport,
} from './report-models';
import { ScopeFilter } from './scope-filter';

type Tab = 'ventes' | 'produits' | 'stock' | 'dettes' | 'caisse' | 'depenses';

const TABS: { id: Tab; label: string }[] = [
  { id: 'ventes', label: 'Ventes et marges' },
  { id: 'produits', label: 'Par produit' },
  { id: 'stock', label: 'Ruptures et stock faible' },
  { id: 'dettes', label: 'Dettes' },
  { id: 'caisse', label: 'Caisse et paiements' },
  { id: 'depenses', label: 'Dépenses' },
];

function iso(d: Date): string {
  return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`;
}

/** Rapports détaillés : un onglet par rapport, export CSV (Excel) et impression (PDF via le navigateur). */
@Component({
  selector: 'fg-reports',
  imports: [FormsModule, RouterLink, ScopeFilter, ...FORMAT_PIPES],
  template: `
    <div class="page-head no-print">
      <h1>Rapports</h1>
      <div class="actions-row">
        <button type="button" class="btn" (click)="exportCsv()" [disabled]="busy()">Exporter (Excel)</button>
        <button type="button" class="btn" (click)="print()">Imprimer / PDF</button>
      </div>
    </div>

    <div class="print-only print-head">
      @if (brand.logo(); as src) { <img class="print-head-logo" [src]="src" alt="" /> }
      <strong>{{ brand.name() ?? storeName() }}</strong> · {{ tabLabel() }}<br />
      @if (usesDates()) { Période du {{ from | dt: true }} au {{ to | dt: true }} · }
      {{ scopeText() }} · imprimé le {{ now | dt }}
    </div>

    <div class="tabs no-print">
      @for (t of tabs; track t.id) {
        <button type="button" [class.active]="tab() === t.id" (click)="select(t.id)">{{ t.label }}</button>
      }
    </div>

    <div class="filters card no-print">
      @if (usesDates()) {
        <label>Du <input type="date" [(ngModel)]="from" (change)="reload()" /></label>
        <label>Au <input type="date" [(ngModel)]="to" (change)="reload()" /></label>
        <label>Période
          <select [ngModel]="''" (ngModelChange)="preset($event)">
            <option value="">Choisir…</option>
            <option value="today">Aujourd'hui</option>
            <option value="yesterday">Hier</option>
            <option value="week">Cette semaine</option>
            <option value="month">Ce mois</option>
            <option value="lastMonth">Mois dernier</option>
            <option value="year">Cette année</option>
          </select>
        </label>
      }
      @if (tab() === 'ventes') {
        <label>Détail
          <select [(ngModel)]="groupBy" (change)="reload()">
            <option value="day">Par jour</option>
            <option value="week">Par semaine</option>
            <option value="month">Par mois</option>
          </select>
        </label>
      }
      @if (tab() === 'produits') {
        <label>Classer par
          <select [(ngModel)]="sort" (change)="reload()">
            <option value="revenue">Chiffre d'affaires</option>
            <option value="quantity">Quantité vendue</option>
            <option value="margin">Marge</option>
            <option value="lowMargin">Marge la plus faible</option>
          </select>
        </label>
      }
      @if (tab() === 'stock') {
        <label>Alerte
          <select [(ngModel)]="kind" (change)="reload()">
            <option value="ALL">Toutes</option>
            <option value="RUPTURE">Ruptures</option>
            <option value="FAIBLE">Stock faible</option>
          </select>
        </label>
      }
      @if (tab() === 'dettes') {
        <label>Dettes
          <select [(ngModel)]="debtKind" (change)="reload()">
            <option value="customers">Clients (ce qu'on vous doit)</option>
            <option value="suppliers">Fournisseurs (ce que vous devez)</option>
          </select>
        </label>
      }
      @if (tab() !== 'dettes') {
        <fg-scope-filter [withDepot]="tab() === 'ventes' || tab() === 'produits' || tab() === 'stock'"
                         [(storeLocationId)]="store" [(stockLocationId)]="depot" (changed)="reload()" />
      }
    </div>

    @if (loading()) { <p class="muted">Chargement…</p> }

    @switch (tab()) {
      @case ('ventes') {
        @if (sales(); as r) {
          <div class="kv card">
            <div><span>CA net</span><strong>{{ r.total.netRevenue | fcfa }}</strong></div>
            <div><span>Marge (CUMP)</span><strong [class.danger]="r.total.margin < 0">{{ r.total.margin | fcfa }}</strong>
              @if (r.total.marginRate !== null) { <span>{{ r.total.marginRate }} % du CA net</span> }</div>
            <div><span>Ventes</span><strong>{{ r.total.salesCount }}</strong><span>panier moyen {{ r.total.averageBasket | fcfa }}</span></div>
            <div><span>Retours</span><strong>{{ r.total.returnsAmount | fcfa }}</strong></div>
            <div><span>Remises</span><strong>{{ r.total.discountAmount | fcfa }}</strong></div>
            <div><span>Vendu à crédit</span><strong>{{ r.total.creditAmount | fcfa }}</strong></div>
          </div>
          <div class="table-wrap card">
            <table class="table">
              <thead><tr><th>{{ periodHeader() }}</th><th class="num">Ventes</th><th class="num hide-sm">CA</th><th class="num hide-sm">Retours</th>
                <th class="num">CA net</th><th class="num hide-sm">Coût</th><th class="num">Marge</th><th class="num hide-sm">Taux</th><th class="num hide-sm">Encaissé</th></tr></thead>
              <tbody>
                @for (x of r.rows; track x.period) {
                  <tr><td>{{ periodLabel(x.period) }}</td><td class="num">{{ x.salesCount }}</td><td class="num hide-sm">{{ x.revenue | fcfa }}</td>
                    <td class="num hide-sm">{{ x.returnsAmount | fcfa }}</td><td class="num">{{ x.netRevenue | fcfa }}</td>
                    <td class="num hide-sm">{{ x.netCost | fcfa }}</td><td class="num" [class.danger]="x.margin < 0">{{ x.margin | fcfa }}</td>
                    <td class="num hide-sm">{{ x.marginRate === null ? '' : x.marginRate + ' %' }}</td><td class="num hide-sm">{{ x.amountPaid | fcfa }}</td></tr>
                } @empty { <tr><td colspan="9" class="empty">Aucune vente sur la période.</td></tr> }
              </tbody>
              @if (r.rows.length) {
                <tfoot><tr><td>Total</td><td class="num">{{ r.total.salesCount }}</td><td class="num hide-sm">{{ r.total.revenue | fcfa }}</td>
                  <td class="num hide-sm">{{ r.total.returnsAmount | fcfa }}</td><td class="num">{{ r.total.netRevenue | fcfa }}</td>
                  <td class="num hide-sm">{{ r.total.netCost | fcfa }}</td><td class="num">{{ r.total.margin | fcfa }}</td>
                  <td class="num hide-sm">{{ r.total.marginRate === null ? '' : r.total.marginRate + ' %' }}</td><td class="num hide-sm">{{ r.total.amountPaid | fcfa }}</td></tr></tfoot>
              }
            </table>
          </div>
        }
      }
      @case ('produits') {
        @if (products(); as r) {
          <p class="summary-line">{{ r.totalProducts }} produit(s) vendu(s) sur la période@if (r.totalProducts > r.rows.length) {, {{ r.rows.length }} affichés (l'export contient tout)}.</p>
          <div class="table-wrap card">
            <table class="table">
              <thead><tr><th>#</th><th>Produit</th><th class="hide-sm">Catégorie</th><th class="num">Quantité</th><th class="num">CA net</th>
                <th class="num hide-sm">Coût</th><th class="num">Marge</th><th class="num hide-sm">Taux</th></tr></thead>
              <tbody>
                @for (p of r.rows; track p.productId; let i = $index) {
                  <tr><td>{{ i + 1 }}</td><td>{{ p.productName }} @if (p.reference) { <span class="muted small-text">{{ p.reference }}</span> }</td>
                    <td class="hide-sm">{{ p.categoryName }}</td><td class="num">{{ p.quantity | qty }} {{ p.unitSymbol }}</td>
                    <td class="num">{{ p.revenue | fcfa }}</td><td class="num hide-sm">{{ p.cost | fcfa }}</td>
                    <td class="num" [class.danger]="p.margin < 0">{{ p.margin | fcfa }}</td>
                    <td class="num hide-sm">{{ p.marginRate === null ? '' : p.marginRate + ' %' }}</td></tr>
                } @empty { <tr><td colspan="8" class="empty">Aucune vente sur la période.</td></tr> }
              </tbody>
            </table>
          </div>
        }
      }
      @case ('stock') {
        @if (stock(); as r) {
          <p class="alert-counts">
            <span class="badge s-CANCELLED">{{ r.ruptures }} en rupture</span>
            <span class="badge s-DRAFT">{{ r.faibles }} stock faible</span>
            <span class="muted small-text">Stock faible = quantité au niveau ou sous le stock minimum de la fiche produit.</span>
          </p>
          <div class="table-wrap card">
            <table class="table">
              <thead><tr><th>Alerte</th><th>Produit</th><th>Dépôt</th><th class="num">En stock</th><th class="num">Minimum</th><th class="num">Vendu 30 j</th></tr></thead>
              <tbody>
                @for (a of r.rows; track $index) {
                  <tr><td><span class="badge" [class.s-CANCELLED]="a.alert === 'RUPTURE'" [class.s-DRAFT]="a.alert === 'FAIBLE'">{{ a.alert === 'RUPTURE' ? 'Rupture' : 'Faible' }}</span></td>
                    <td>{{ a.productName }}</td><td>{{ a.stockLocationName ?? 'Jamais reçu' }}</td>
                    <td class="num">{{ a.quantityOnHand | qty }} {{ a.unitSymbol }}</td><td class="num">{{ a.minimumStock | qty }}</td>
                    <td class="num">{{ a.sold30d | qty }}</td></tr>
                } @empty { <tr><td colspan="6" class="empty">Aucune alerte de stock.</td></tr> }
              </tbody>
            </table>
          </div>
        }
      }
      @case ('dettes') {
        @if (debts(); as r) {
          <div class="kv card">
            <div><span>{{ r.kind === 'customers' ? 'Total dû par les clients' : 'Total dû aux fournisseurs' }}</span><strong>{{ r.total | fcfa }}</strong></div>
            <div><span>{{ r.kind === 'customers' ? 'Clients débiteurs' : 'Fournisseurs à payer' }}</span><strong>{{ r.count }}</strong></div>
          </div>
          <div class="table-wrap card">
            <table class="table">
              <thead><tr><th>{{ r.kind === 'customers' ? 'Client' : 'Fournisseur' }}</th><th class="hide-sm">Téléphone</th><th class="num">Montant dû</th>
                @if (r.kind === 'customers') { <th class="num hide-sm">Plafond</th> }
                <th>Plus ancien impayé</th><th class="hide-sm">Dernier paiement</th></tr></thead>
              <tbody>
                @for (x of r.rows; track x.id) {
                  <tr><td><a [routerLink]="[r.kind === 'customers' ? '/clients' : '/fournisseurs', x.id]">{{ x.name }}</a></td>
                    <td class="hide-sm">{{ x.phone }}</td><td class="num"><strong>{{ x.outstanding | fcfa }}</strong></td>
                    @if (r.kind === 'customers') { <td class="num hide-sm">{{ x.creditLimit | fcfa }}</td> }
                    <td>{{ x.oldestUnpaidAt | dt: true }}</td><td class="hide-sm">{{ x.lastPaymentAt | dt: true }}</td></tr>
                } @empty { <tr><td colspan="6" class="empty">Aucune dette.</td></tr> }
              </tbody>
            </table>
          </div>
          <p class="muted small-text">Les dettes sont celles de toute l'entreprise : un client ou un fournisseur n'appartient pas à une boutique.</p>
        }
      }
      @case ('caisse') {
        @if (cash(); as r) {
          <h3>État des caisses (maintenant)</h3>
          <div class="table-wrap card">
            <table class="table">
              <thead><tr><th>Caisse</th><th class="hide-sm">Boutique</th><th>État</th><th class="num">Espèces attendues</th><th class="hide-sm">Dernière clôture</th><th class="num">Écart</th></tr></thead>
              <tbody>
                @for (c of r.registers; track c.cashRegisterId) {
                  <tr [class.inactive]="!c.active"><td>{{ c.name }}</td><td class="hide-sm">{{ c.storeLocationName }}</td>
                    <td>@if (c.openSessionId) { <span class="badge s-OPEN">Ouverte</span> } @else { <span class="badge">Fermée</span> }</td>
                    <td class="num">{{ c.expectedCash | fcfa }}</td><td class="hide-sm">{{ c.lastClosedAt | dt }}</td>
                    <td class="num" [class.danger]="(c.lastDifference ?? 0) < 0">{{ c.lastDifference | fcfa }}</td></tr>
                } @empty { <tr><td colspan="6" class="empty">Aucune caisse.</td></tr> }
              </tbody>
            </table>
          </div>
          <div class="two-cols">
            <div class="card">
              <h3>Mouvements de caisse de la période</h3>
              <table class="table compact">
                <thead><tr><th>Caisse</th><th>Type</th><th class="num">Entrées</th><th class="num">Sorties</th></tr></thead>
                <tbody>
                  @for (m of r.movements; track $index) {
                    <tr><td>{{ m.registerName }}</td><td>{{ m.movementType | label }} <span class="muted small-text">({{ m.count }})</span></td>
                      <td class="num">{{ m.direction === 'IN' ? (m.amount | fcfa) : '' }}</td><td class="num">{{ m.direction === 'OUT' ? (m.amount | fcfa) : '' }}</td></tr>
                  } @empty { <tr><td colspan="4" class="empty">Aucun mouvement.</td></tr> }
                </tbody>
                <tfoot><tr><td colspan="2">Total</td><td class="num">{{ r.cashIn | fcfa }}</td><td class="num">{{ r.cashOut | fcfa }}</td></tr></tfoot>
              </table>
            </div>
            <div class="card">
              <h3>Paiements par moyen</h3>
              <table class="table compact">
                <thead><tr><th>Moyen</th><th class="num">Encaissé</th><th class="num">Décaissé</th></tr></thead>
                <tbody>
                  @for (m of methods(); track m.method) {
                    <tr><td>{{ m.method | label }}</td><td class="num">{{ m.in | fcfa }}</td><td class="num">{{ m.out | fcfa }}</td></tr>
                  } @empty { <tr><td colspan="3" class="empty">Aucun paiement.</td></tr> }
                </tbody>
              </table>
              @if (store) { <p class="muted small-text">Avec un filtre de boutique : encaissements des ventes de la boutique et dépenses de la boutique.</p> }
            </div>
          </div>
        }
      }
      @case ('depenses') {
        @if (expenses(); as r) {
          <div class="kv card"><div><span>Total des dépenses</span><strong>{{ r.total | fcfa }}</strong></div></div>
          <div class="table-wrap card">
            <table class="table">
              <thead><tr><th>Catégorie</th><th class="num">Nombre</th><th class="num">Montant</th><th class="num">Part</th></tr></thead>
              <tbody>
                @for (e of r.rows; track e.categoryId) {
                  <tr><td>{{ e.categoryName }}</td><td class="num">{{ e.count }}</td><td class="num">{{ e.amount | fcfa }}</td>
                    <td class="num">{{ r.total ? (e.amount * 100 / r.total).toFixed(0) + ' %' : '' }}</td></tr>
                } @empty { <tr><td colspan="4" class="empty">Aucune dépense sur la période.</td></tr> }
              </tbody>
            </table>
          </div>
          @if (store) { <p class="muted small-text">Avec un filtre de boutique, les dépenses générales (sans boutique) ne sont pas comptées.</p> }
        }
      }
    }
  `,
})
export class ReportsPage {
  private readonly api = inject(Api);
  private readonly route = inject(ActivatedRoute);
  private readonly router = inject(Router);
  private readonly notify = inject(Notify);
  private readonly refData = inject(RefData);
  readonly brand = inject(BrandingStore);

  readonly tabs = TABS;
  readonly tab = signal<Tab>('ventes');
  readonly loading = signal(false);
  readonly busy = signal(false);
  readonly sales = signal<SalesReport | null>(null);
  readonly products = signal<ProductsReport | null>(null);
  readonly stock = signal<StockAlertsReport | null>(null);
  readonly debts = signal<DebtsReport | null>(null);
  readonly cash = signal<CashReport | null>(null);
  readonly expenses = signal<ExpensesReport | null>(null);
  readonly now = new Date().toISOString();

  from = today().slice(0, 8) + '01';
  to = today();
  groupBy = 'day';
  sort = 'revenue';
  kind = 'ALL';
  debtKind = 'customers';
  store: string | null = null;
  depot: string | null = null;

  readonly storeName = computed(() => this.refData.license()?.storeName ?? '');
  readonly tabLabel = computed(() => TABS.find((t) => t.id === this.tab())?.label ?? '');
  readonly usesDates = computed(() => !['stock', 'dettes'].includes(this.tab()));
  readonly methods = computed(() => {
    const m = new Map<string, { method: string; in: number; out: number }>();
    for (const p of this.cash()?.payments ?? []) {
      const row = m.get(p.method) ?? { method: p.method, in: 0, out: 0 };
      if (p.direction === 'IN') row.in += p.amount; else row.out += p.amount;
      m.set(p.method, row);
    }
    return [...m.values()];
  });

  constructor() {
    if (!this.refData.license()) this.refData.loadLicense().subscribe({ error: () => undefined });
    // l'onglet suit l'adresse (#/rapports?onglet=stock) : liens du tableau de bord, bouton Retour
    this.route.queryParamMap.pipe(takeUntilDestroyed()).subscribe((q) => {
      const t = q.get('onglet') as Tab | null;
      this.tab.set(t && TABS.some((x) => x.id === t) ? t : 'ventes');
      if (q.get('du')) this.from = q.get('du')!;
      if (q.get('au')) this.to = q.get('au')!;
      this.reload();
    });
  }

  scopeText(): string {
    const current = this.current() as { scope?: string } | null;
    const s = current?.scope ?? '';
    return this.tab() === 'dettes' ? 'Toute l\'entreprise' : s;
  }

  private current(): unknown {
    switch (this.tab()) {
      case 'ventes': return this.sales();
      case 'produits': return this.products();
      case 'stock': return this.stock();
      case 'dettes': return this.debts();
      case 'caisse': return this.cash();
      default: return this.expenses();
    }
  }

  select(t: Tab): void {
    this.router.navigate([], { queryParams: { onglet: t } });
  }

  preset(p: string): void {
    const d = new Date();
    const day = new Date(d.getFullYear(), d.getMonth(), d.getDate());
    let f = day, t = day;
    if (p === 'yesterday') { f = t = new Date(day.getTime() - 86400000); }
    if (p === 'week') { f = new Date(day); f.setDate(day.getDate() - ((day.getDay() + 6) % 7)); }
    if (p === 'month') { f = new Date(d.getFullYear(), d.getMonth(), 1); }
    if (p === 'lastMonth') { f = new Date(d.getFullYear(), d.getMonth() - 1, 1); t = new Date(d.getFullYear(), d.getMonth(), 0); }
    if (p === 'year') { f = new Date(d.getFullYear(), 0, 1); }
    if (!p) return;
    this.from = iso(f);
    this.to = iso(t);
    if (this.tab() === 'ventes') {
      const days = (t.getTime() - f.getTime()) / 86400000;
      if (days > 92 && this.groupBy === 'day') this.groupBy = 'month';
    }
    this.reload();
  }

  periodHeader(): string {
    return this.groupBy === 'month' ? 'Mois' : this.groupBy === 'week' ? 'Semaine du' : 'Jour';
  }

  periodLabel(d: string): string {
    const [y, m, day] = d.split('-');
    if (this.sales()?.groupBy === 'month') {
      return new Date(+y, +m - 1, 1).toLocaleDateString('fr-FR', { month: 'long', year: 'numeric' });
    }
    return new Date(+y, +m - 1, +day).toLocaleDateString('fr-FR', { weekday: 'short', day: '2-digit', month: '2-digit' });
  }

  private params(): Params {
    const t = this.tab();
    const p: Params = {};
    if (this.usesDates()) { p['from'] = this.from; p['to'] = this.to; }
    if (t !== 'dettes') p['storeLocationId'] = this.store;
    if (t === 'ventes' || t === 'produits' || t === 'stock') p['stockLocationId'] = this.depot;
    if (t === 'ventes') p['groupBy'] = this.groupBy;
    if (t === 'produits') p['sort'] = this.sort;
    if (t === 'stock') p['kind'] = this.kind;
    if (t === 'dettes') p['kind'] = this.debtKind;
    return p;
  }

  reload(): void {
    const p = this.params();
    this.loading.set(true);
    const done = <T>(obs: Observable<T>, set: (v: T) => void) =>
      obs.subscribe({ next: (v) => { set(v); this.loading.set(false); }, error: () => this.loading.set(false) });
    switch (this.tab()) {
      case 'ventes': done(this.api.get<SalesReport>('/reports/sales', p), (v) => this.sales.set(v)); break;
      case 'produits': done(this.api.get<ProductsReport>('/reports/products', { ...p, limit: 200 }), (v) => this.products.set(v)); break;
      case 'stock': done(this.api.get<StockAlertsReport>('/reports/stock-alerts', { ...p, limit: 500 }), (v) => this.stock.set(v)); break;
      case 'dettes': done(this.api.get<DebtsReport>('/reports/debts', { ...p, limit: 500 }), (v) => this.debts.set(v)); break;
      case 'caisse': done(this.api.get<CashReport>('/reports/cash', p), (v) => this.cash.set(v)); break;
      case 'depenses': done(this.api.get<ExpensesReport>('/reports/expenses', p), (v) => this.expenses.set(v)); break;
    }
  }

  exportCsv(): void {
    const t = this.tab();
    const name = t === 'dettes' ? (this.debtKind === 'customers' ? 'dettes-clients' : 'dettes-fournisseurs') : t;
    const p = this.params();
    if (t === 'dettes') delete p['kind'];
    this.busy.set(true);
    this.api.download(`/reports/${name}/csv`, p).subscribe({
      next: (blob) => {
        this.busy.set(false);
        const url = URL.createObjectURL(blob);
        const a = document.createElement('a');
        a.href = url;
        a.download = `rapport-${name}-${this.usesDates() ? this.from + '_' + this.to : today()}.csv`;
        a.click();
        setTimeout(() => URL.revokeObjectURL(url), 10000);
        this.notify.ok('Fichier téléchargé : il s\'ouvre dans Excel ou LibreOffice.');
      },
      error: () => this.busy.set(false),
    });
  }

  print(): void {
    window.print();
  }
}
