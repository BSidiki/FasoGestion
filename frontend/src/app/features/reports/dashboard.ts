import { Component, computed, inject, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { Api } from '../../core/api';
import { FORMAT_PIPES, fcfa, qty } from '../../core/format';
import { Dashboard, DayPoint } from './report-models';
import { ScopeFilter } from './scope-filter';
import { Icon } from '../../shared/icon';

/** Tableau de bord d'accueil (permission REPORT_READ). Toutes les données en une requête. */
@Component({
  selector: 'fg-dashboard',
  imports: [RouterLink, ScopeFilter, Icon, ...FORMAT_PIPES],
  template: `
    <div class="filters card dash-filters">
      <fg-scope-filter [(storeLocationId)]="store" [(stockLocationId)]="depot" (changed)="load()" />
      <span class="spacer"></span>
      <button type="button" class="btn" (click)="load()" [disabled]="loading()"><fg-icon name="refresh" [size]="18" />Actualiser</button>
      <a routerLink="/rapports" class="btn"><fg-icon name="chart" [size]="18" />Rapports détaillés</a>
    </div>

    @if (error()) { <div class="banner error">{{ error() }}</div> }

    @if (data(); as d) {
      <div class="tiles kpis">
        <a class="tile tile-hero" routerLink="/rapports" [queryParams]="{ onglet: 'ventes', du: d.today, au: d.today }">
          <span class="tile-label"><span class="tile-icon"><fg-icon name="cart" [size]="18" /></span>Aujourd'hui</span>
          <span class="tile-value">{{ d.todaySales.netRevenue | fcfa }}</span>
          <span class="tile-sub">{{ d.todaySales.salesCount }} vente{{ d.todaySales.salesCount > 1 ? 's' : '' }} · marge {{ d.todaySales.margin | fcfa }}</span>
          <span class="trend" [class.up]="trend() > 0" [class.down]="trend() < 0">
            @if (trend() !== 0) { <fg-icon [name]="trend() > 0 ? 'trend-up' : 'trend-down'" [size]="14" [stroke]="2.4" /> }{{ trendText() }}
          </span>
        </a>
        <a class="tile" routerLink="/rapports" [queryParams]="{ onglet: 'ventes' }">
          <span class="tile-label"><span class="tile-icon c-blue"><fg-icon name="calendar" [size]="18" /></span>Cette semaine</span>
          <span class="tile-value">{{ d.weekSales.netRevenue | fcfa }}</span>
          <span class="muted">{{ d.weekSales.salesCount }} ventes · marge {{ d.weekSales.margin | fcfa }}</span>
        </a>
        <a class="tile" routerLink="/rapports" [queryParams]="{ onglet: 'ventes' }">
          <span class="tile-label"><span class="tile-icon c-violet"><fg-icon name="chart" [size]="18" /></span>Ce mois</span>
          <span class="tile-value">{{ d.monthSales.netRevenue | fcfa }}</span>
          <span class="muted">marge {{ d.monthSales.margin | fcfa }}@if (d.monthSales.marginRate !== null) { ({{ d.monthSales.marginRate }} %)}</span>
          <span class="muted small-text">dont à crédit {{ d.monthSales.creditAmount | fcfa }}</span>
        </a>
        <a class="tile" routerLink="/rapports" [queryParams]="{ onglet: 'depenses' }">
          <span class="tile-label"><span class="tile-icon c-rose"><fg-icon name="banknote" [size]="18" /></span>Dépenses du mois</span>
          <span class="tile-value">{{ d.monthExpenses | fcfa }}</span>
          <span class="muted">marge du mois − dépenses : <strong [class.danger]="d.monthSales.margin - d.monthExpenses < 0">{{ d.monthSales.margin - d.monthExpenses | fcfa }}</strong></span>
        </a>
      </div>

      <div class="card">
        <div class="chart-head">
          <h3>Chiffre d'affaires net, 30 derniers jours</h3>
          <span class="muted small-text chart-readout">
            @if (hover(); as h) {
              {{ h.day | dt: true }} : <strong>{{ h.netRevenue | fcfa }}</strong> · {{ h.salesCount }} vente{{ h.salesCount > 1 ? 's' : '' }} · marge {{ h.margin | fcfa }}
            } @else {
              Touchez ou survolez une barre pour voir le détail du jour.
            }
          </span>
        </div>
        <div class="bars" role="img" [attr.aria-label]="chartLabel()">
          @for (p of d.last30Days; track p.day) {
            <button type="button" class="bar-slot" (mouseenter)="hover.set(p)" (focus)="hover.set(p)" (click)="hover.set(p)"
                    [class.active]="hover() === p" [attr.aria-label]="(p.day | dt: true) + ' : ' + (p.netRevenue | fcfa)">
              <span class="bar" [style.height.%]="barHeight(p)" [class.neg]="p.netRevenue < 0"></span>
            </button>
          }
        </div>
        <div class="bars-axis muted small-text">
          <span>{{ d.last30Days[0].day | dt: true }}</span>
          <span>max {{ maxDay() | fcfa }}</span>
          <span>{{ d.today | dt: true }}</span>
        </div>
      </div>

      <div class="two-cols">
        <div class="card">
          <div class="chart-head">
            <h3>Meilleures ventes du mois</h3>
            <a routerLink="/rapports" [queryParams]="{ onglet: 'produits' }" class="small-text">Tout voir</a>
          </div>
          <div class="table-wrap">
          <table class="table compact">
            <thead><tr><th>Produit</th><th class="num hide-sm">Quantité</th><th class="num">CA</th><th class="num">Marge</th></tr></thead>
            <tbody>
              @for (p of d.topProducts; track p.productId) {
                <tr><td>{{ p.productName }}</td><td class="num hide-sm">{{ p.quantity | qty }} {{ p.unitSymbol }}</td>
                  <td class="num">{{ p.revenue | fcfa }}</td><td class="num" [class.danger]="p.margin < 0">{{ p.margin | fcfa }}</td></tr>
              } @empty { <tr><td colspan="4" class="empty">Aucune vente ce mois-ci.</td></tr> }
            </tbody>
          </table>
          </div>
        </div>

        <div class="card">
          <div class="chart-head">
            <h3>Stock à surveiller</h3>
            <a routerLink="/rapports" [queryParams]="{ onglet: 'stock' }" class="small-text">Tout voir</a>
          </div>
          <p class="alert-counts">
            <span class="badge s-CANCELLED">{{ d.ruptures }} en rupture</span>
            <span class="badge s-DRAFT">{{ d.faibles }} stock faible</span>
          </p>
          <ul class="plain">
            @for (a of d.stockAlerts; track $index) {
              <li>
                <span class="badge" [class.s-CANCELLED]="a.alert === 'RUPTURE'" [class.s-DRAFT]="a.alert === 'FAIBLE'">{{ a.alert === 'RUPTURE' ? 'Rupture' : 'Faible' }}</span>
                {{ a.productName }}&nbsp;<span class="muted">· {{ a.stockLocationName ?? 'jamais reçu' }} · {{ a.quantityOnHand | qty }} {{ a.unitSymbol }} (min. {{ a.minimumStock | qty }})</span>
              </li>
            } @empty { <li class="muted">Aucune alerte : le stock est au-dessus des minimums.</li> }
          </ul>
        </div>
      </div>

      <div class="two-cols">
        <div class="card">
          <div class="chart-head">
            <h3>Dettes</h3>
            <a routerLink="/rapports" [queryParams]="{ onglet: 'dettes' }" class="small-text">Tout voir</a>
          </div>
          <div class="kv">
            <div class="kv-box in"><span>Les clients vous doivent</span><strong>{{ d.customerDebts.total | fcfa }}</strong><span>{{ d.customerDebts.count }} client(s)</span></div>
            <div class="kv-box out"><span>Vous devez aux fournisseurs</span><strong>{{ d.supplierDebts.total | fcfa }}</strong><span>{{ d.supplierDebts.count }} fournisseur(s)</span></div>
          </div>
          <ul class="plain">
            @for (c of d.topDebtors; track c.id) {
              <li><a [routerLink]="['/clients', c.id]">{{ c.name }}</a> : <strong>{{ c.outstanding | fcfa }}</strong>
                @if (c.oldestUnpaidAt) { &nbsp;<span class="muted small-text">· impayé depuis le {{ c.oldestUnpaidAt | dt: true }}</span> }</li>
            }
          </ul>
        </div>

        <div class="card">
          <div class="chart-head">
            <h3>Caisse</h3>
            <a routerLink="/rapports" [queryParams]="{ onglet: 'caisse' }" class="small-text">Tout voir</a>
          </div>
          <ul class="plain">
            @for (r of d.registers; track r.cashRegisterId) {
              <li [class.inactive]="!r.active">
                <strong>{{ r.name }}</strong>&nbsp;<span class="muted">({{ r.storeLocationName }})</span> :
                @if (r.openSessionId) {
                  <span class="pill ok-pill">ouverte</span> espèces attendues <strong>{{ r.expectedCash | fcfa }}</strong>
                } @else {
                  <span class="pill">fermée</span>
                  @if (r.lastDifference !== null && r.lastDifference !== 0) {
                    <span class="small-text" [class.danger]="r.lastDifference < 0"> · écart à la dernière clôture {{ r.lastDifference | fcfa }}</span>
                  }
                }
              </li>
            } @empty { <li class="muted">Aucune caisse.</li> }
          </ul>
          <h3>Encaissé aujourd'hui</h3>
          <ul class="plain">
            @for (m of todayIn(); track m.method) {
              <li>{{ m.method | label }} : <strong>{{ m.amount | fcfa }}</strong>&nbsp;<span class="muted small-text">({{ m.count }})</span></li>
            } @empty { <li class="muted">Rien encaissé aujourd'hui.</li> }
          </ul>
        </div>
      </div>
      <p class="muted small-text">{{ d.scope }} · chiffres du {{ d.generatedAt | dt }} · CA net = ventes après remises, moins les retours ; marge calculée au coût moyen pondéré (CUMP).</p>
    } @else if (loading()) {
      <p class="muted">Chargement du tableau de bord…</p>
    }
  `,
})
export class DashboardPanel {
  private readonly api = inject(Api);
  readonly data = signal<Dashboard | null>(null);
  readonly loading = signal(false);
  readonly error = signal<string | null>(null);
  readonly hover = signal<DayPoint | null>(null);
  store: string | null = null;
  depot: string | null = null;

  readonly maxDay = computed(() => Math.max(0, ...(this.data()?.last30Days ?? []).map((p) => p.netRevenue)));
  readonly todayIn = computed(() => (this.data()?.todayPayments ?? []).filter((m) => m.direction === 'IN'));
  /** Écart avec hier, en %. */
  readonly trend = computed(() => {
    const d = this.data();
    if (!d || d.yesterdaySales.netRevenue === 0) return 0;
    return ((d.todaySales.netRevenue - d.yesterdaySales.netRevenue) / Math.abs(d.yesterdaySales.netRevenue)) * 100;
  });
  readonly trendText = computed(() => {
    const d = this.data();
    if (!d) return '';
    if (d.yesterdaySales.netRevenue === 0) return `hier : ${fcfa(0)}`;
    const t = Math.round(this.trend());
    return `${t > 0 ? '+' : ''}${t} % par rapport à hier (${fcfa(d.yesterdaySales.netRevenue)})`;
  });
  readonly chartLabel = computed(() => {
    const d = this.data();
    if (!d) return '';
    const total = d.last30Days.reduce((a, p) => a + p.netRevenue, 0);
    return `Chiffre d'affaires net des 30 derniers jours : ${fcfa(total)} au total, ${qty(d.last30Days.filter((p) => p.salesCount > 0).length)} jours avec ventes`;
  });

  constructor() {
    this.load();
  }

  barHeight(p: DayPoint): number {
    const max = this.maxDay();
    if (max <= 0 || p.netRevenue <= 0) return 0;
    return Math.max(2, (p.netRevenue / max) * 100);
  }

  load(): void {
    this.loading.set(true);
    this.error.set(null);
    this.api.get<Dashboard>('/reports/dashboard', { storeLocationId: this.store, stockLocationId: this.depot }).subscribe({
      next: (d) => {
        this.data.set(d);
        this.hover.set(null);
        this.loading.set(false);
      },
      error: () => {
        this.loading.set(false);
        this.error.set('Le tableau de bord n\'a pas pu être chargé.');
      },
    });
  }
}
