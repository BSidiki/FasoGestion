import { Component, inject, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { Api } from '../../core/api';
import { Auth } from '../../core/auth';
import { FORMAT_PIPES, dayEnd, dayStart, today } from '../../core/format';
import { BalanceRow, CashRegister, Page, SaleSummary, StockBalance } from '../../core/models';
import { RefData } from '../../core/refdata';
import { DashboardPanel } from '../reports/dashboard';
import { Icon } from '../../shared/icon';

@Component({
  selector: 'fg-home',
  imports: [RouterLink, DashboardPanel, Icon, ...FORMAT_PIPES],
  template: `
    <section class="hello">
      <div>
        <p class="eyebrow">{{ greeting() }}</p>
        <h1>{{ auth.username() }}, voici votre boutique aujourd'hui</h1>
      </div>
    </section>

    <div class="quick-actions">
      @if (auth.has('SALE_CREATE')) {
        <a routerLink="/vente" class="qa qa-primary"><span class="qa-icon"><fg-icon name="cart" [size]="24" /></span>
          <span class="qa-text"><b>Nouvelle vente</b><small>Encaisser un client</small></span><fg-icon name="chevron" class="qa-go" /></a>
      }
      @if (auth.has('PURCHASE_MANAGE')) {
        <a routerLink="/achats/nouveau" class="qa"><span class="qa-icon c-blue"><fg-icon name="truck" [size]="22" /></span>
          <span class="qa-text"><b>Nouvel achat</b><small>Commander au fournisseur</small></span><fg-icon name="chevron" class="qa-go" /></a>
      }
      @if (auth.has('EXPENSE_MANAGE')) {
        <a routerLink="/depenses" class="qa"><span class="qa-icon c-rose"><fg-icon name="banknote" [size]="22" /></span>
          <span class="qa-text"><b>Dépense</b><small>Loyer, transport, courant…</small></span><fg-icon name="chevron" class="qa-go" /></a>
      }
      @if (auth.has('CASH_OPEN_CLOSE')) {
        <a routerLink="/caisse" class="qa"><span class="qa-icon c-amber"><fg-icon name="wallet" [size]="22" /></span>
          <span class="qa-text"><b>Caisse</b><small>Ouvrir, compter, clôturer</small></span><fg-icon name="chevron" class="qa-go" /></a>
      }
    </div>

    @if (auth.has('REPORT_READ')) {
      <fg-dashboard />
    } @else {
    <div class="tiles">
      @if (sales(); as s) {
        <a class="tile" routerLink="/ventes">
          <span class="tile-label"><span class="tile-icon"><fg-icon name="receipt" [size]="18" /></span>Ventes du jour</span>
          <span class="tile-value">{{ s.total | fcfa }}</span>
          <span class="muted">{{ s.count }} vente{{ s.count > 1 ? 's' : '' }} · encaissé {{ s.paid | fcfa }}</span>
        </a>
      }
      @if (registers(); as regs) {
        <a class="tile" routerLink="/caisse">
          <span class="tile-label"><span class="tile-icon c-amber"><fg-icon name="wallet" [size]="18" /></span>Caisses</span>
          @for (r of regs; track r.id) {
            <span>{{ r.name }} : <strong [class.ok]="r.openSessionId" [class.danger]="!r.openSessionId">{{ r.openSessionId ? 'ouverte' : 'fermée' }}</strong></span>
          } @empty {
            <span class="muted">Aucune caisse créée</span>
          }
        </a>
      }
      @if (lowStock() !== null) {
        <a class="tile" routerLink="/stock" [queryParams]="{ alerte: 1 }">
          <span class="tile-label"><span class="tile-icon c-rose"><fg-icon name="alert" [size]="18" /></span>Produits sous le stock minimum</span>
          <span class="tile-value" [class.danger]="lowStock()! > 0">{{ lowStock() }}</span>
        </a>
      }
      @if (debts(); as d) {
        <a class="tile" routerLink="/clients">
          <span class="tile-label"><span class="tile-icon c-blue"><fg-icon name="users" [size]="18" /></span>Dettes clients</span>
          <span class="tile-value">{{ d.total | fcfa }}</span>
          <span class="muted">{{ d.count }} client{{ d.count > 1 ? 's' : '' }} débiteur{{ d.count > 1 ? 's' : '' }}</span>
        </a>
      }
      @if (refData.license(); as l) {
        <a class="tile" routerLink="/licence">
          <span class="tile-label"><span class="tile-icon c-violet"><fg-icon name="key" [size]="18" /></span>Licence</span>
          <span class="tile-value small">{{ l.state | label }}</span>
          @if (l.endsAt) { <span class="muted">jusqu'au {{ l.endsAt | dt: true }}</span> }
        </a>
      }
    </div>
    }
  `,
})
export class HomePage {
  readonly auth = inject(Auth);
  readonly refData = inject(RefData);
  private readonly api = inject(Api);

  readonly sales = signal<{ total: number; paid: number; count: number } | null>(null);
  readonly registers = signal<CashRegister[] | null>(null);
  readonly lowStock = signal<number | null>(null);
  readonly debts = signal<{ total: number; count: number } | null>(null);

  readonly greeting = () => {
    const h = new Date().getHours();
    const day = new Intl.DateTimeFormat('fr-FR', { weekday: 'long', day: 'numeric', month: 'long' }).format(new Date());
    return (h < 12 ? 'Bonjour' : h < 18 ? 'Bon après-midi' : 'Bonsoir') + ' · ' + day;
  };

  constructor() {
    // avec REPORT_READ, le tableau de bord complet remplace ces tuiles (une seule requete)
    if (this.auth.has('REPORT_READ')) return;
    const d = today();
    if (this.auth.has('SALE_CREATE', 'REPORT_READ')) {
      this.api.get<Page<SaleSummary>>('/sales', { from: dayStart(d), to: dayEnd(d), size: 200 }).subscribe((p) => {
        const done = p.items.filter((s) => s.status !== 'DRAFT' && s.status !== 'CANCELLED');
        this.sales.set({
          total: done.reduce((a, s) => a + s.totalAmount, 0),
          paid: done.reduce((a, s) => a + s.amountPaid, 0),
          count: done.length,
        });
      });
    }
    if (this.auth.has('CASH_OPEN_CLOSE', 'REPORT_READ')) {
      this.refData.cashRegisters().subscribe((r) => this.registers.set(r.filter((x) => x.active)));
    }
    if (this.auth.has('STOCK_READ')) {
      this.api.get<Page<StockBalance>>('/stock', { belowMinimum: true, size: 1 }).subscribe((p) => this.lowStock.set(p.total));
    }
    if (this.auth.has('CUSTOMER_MANAGE', 'PAYMENT_MANAGE', 'REPORT_READ')) {
      this.api.get<Page<BalanceRow>>('/customers/balances', { debtorsOnly: true, size: 200 }).subscribe((p) =>
        this.debts.set({ total: p.items.reduce((a, b) => a + b.outstanding, 0), count: p.total }),
      );
    }
  }
}
