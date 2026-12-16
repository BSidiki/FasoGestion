import { Component, Directive, computed, inject, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { RouterLink } from '@angular/router';
import { Observable, of } from 'rxjs';
import { Api } from '../../core/api';
import { Auth } from '../../core/auth';
import { FORMAT_PIPES } from '../../core/format';
import { BalanceRow, Customer, Page, PartnerRequest, Supplier } from '../../core/models';
import { Notify } from '../../core/notify';

type Row = Supplier & { creditLimit?: number | null; outstanding?: number };

/** Liste + fiche des clients ou des fournisseurs (même écran, deux paramétrages). */
@Directive()
abstract class PartnersBase {
  protected readonly api = inject(Api);
  protected readonly notify = inject(Notify);
  readonly auth = inject(Auth);

  abstract readonly kind: 'customers' | 'suppliers';
  abstract readonly managePerm: string;

  readonly rows = signal<Row[]>([]);
  readonly q = signal('');
  readonly debtorsOnly = signal(false);
  readonly editing = signal<(PartnerRequest & { id?: string }) | null>(null);
  readonly busy = signal(false);

  readonly filtered = computed(() => {
    const q = this.q().trim().toLowerCase();
    return this.rows().filter(
      (r) =>
        (!q || [r.name, r.code, r.phone].some((v) => v?.toLowerCase().includes(q))) &&
        (!this.debtorsOnly() || (r.outstanding ?? 0) > 0),
    );
  });
  readonly totalDue = computed(() => this.filtered().reduce((a, r) => a + Math.max(0, r.outstanding ?? 0), 0));

  canManage(): boolean {
    return this.auth.has(this.managePerm);
  }

  abstract load(): void;

  create(): void {
    this.editing.set({ code: null, name: '', phone: null, email: null, address: null, creditLimit: null, active: true });
  }

  edit(r: Row): void {
    this.editing.set({ id: r.id, code: r.code, name: r.name, phone: r.phone, email: r.email, address: r.address, creditLimit: r.creditLimit ?? null, active: r.active });
  }

  save(): void {
    const e = this.editing();
    if (!e) return;
    const { id, ...body } = e;
    const req = id ? this.api.put(`/${this.kind}/${id}`, body) : this.api.post(`/${this.kind}`, body);
    this.busy.set(true);
    req.subscribe({
      next: () => {
        this.busy.set(false);
        this.editing.set(null);
        this.notify.ok('Fiche enregistrée.');
        this.load();
      },
      error: (err) => {
        this.busy.set(false);
        this.notify.error(err);
      },
    });
  }
}

const TEMPLATE = `
  <div class="page-head">
    <h1>{{ title }}</h1>
    @if (canManage()) { <button type="button" class="btn primary" (click)="create()">Nouveau {{ singular }}</button> }
  </div>

  @if (editing(); as e) {
    <form class="card form-grid" (ngSubmit)="save()" #f="ngForm">
      <h3 class="full">{{ e.id ? 'Modifier' : 'Nouveau' }} {{ singular }}</h3>
      <label>Nom * <input name="name" [(ngModel)]="e.name" required maxlength="160" /></label>
      <label>Téléphone <input name="phone" type="tel" [(ngModel)]="e.phone" maxlength="30" /></label>
      <label>Code <input name="code" [(ngModel)]="e.code" maxlength="40" /></label>
      <label>E-mail <input name="email" type="email" [(ngModel)]="e.email" maxlength="160" /></label>
      <label class="full">Adresse <input name="address" [(ngModel)]="e.address" /></label>
      @if (kind === 'customers') {
        <label>Plafond de crédit (FCFA) <input name="limit" type="number" min="0" step="any" [(ngModel)]="e.creditLimit" placeholder="Sans plafond" /></label>
      }
      @if (e.id) { <label class="check"><input name="active" type="checkbox" [(ngModel)]="e.active" /> Actif</label> }
      <div class="full actions-row">
        <button type="submit" class="btn primary" [disabled]="busy() || f.invalid">Enregistrer</button>
        <button type="button" class="btn ghost" (click)="editing.set(null)">Annuler</button>
      </div>
    </form>
  }

  <div class="filters card">
    <input type="search" placeholder="Rechercher (nom, code, téléphone)" [ngModel]="q()" (ngModelChange)="q.set($event)" aria-label="Rechercher" />
    <label class="check"><input type="checkbox" [ngModel]="debtorsOnly()" (ngModelChange)="debtorsOnly.set($event)" /> {{ kind === 'customers' ? 'Seulement ceux qui doivent' : 'Seulement ceux à payer' }}</label>
    <span class="spacer"></span>
    <span>{{ kind === 'customers' ? 'Total des dettes' : 'Total à payer' }} : <strong>{{ totalDue() | fcfa }}</strong></span>
  </div>

  <div class="table-wrap card">
    <table class="table">
      <thead><tr><th>Nom</th><th>Téléphone</th><th class="hide-sm">Code</th><th class="num">{{ kind === 'customers' ? 'Doit' : 'À payer' }}</th><th></th></tr></thead>
      <tbody>
        @for (r of filtered(); track r.id) {
          <tr [class.inactive]="!r.active">
            <td><a [routerLink]="[base, r.id]">{{ r.name }}</a>@if (!r.active) { <span class="muted"> (inactif)</span> }</td>
            <td>{{ r.phone }}</td>
            <td class="hide-sm">{{ r.code }}</td>
            <td class="num" [class.danger]="(r.outstanding ?? 0) > 0">{{ r.outstanding ?? 0 | fcfa }}</td>
            <td class="num">
              <a class="btn small" [routerLink]="[base, r.id]">Compte</a>
              @if (canManage()) { <button type="button" class="btn small ghost" (click)="edit(r)">Modifier</button> }
            </td>
          </tr>
        } @empty {
          <tr><td colspan="5" class="empty">Aucun {{ singular }}.</td></tr>
        }
      </tbody>
    </table>
  </div>
`;

@Component({ selector: 'fg-customers', imports: [FormsModule, RouterLink, ...FORMAT_PIPES], template: TEMPLATE })
export class CustomersPage extends PartnersBase {
  readonly kind: 'customers' | 'suppliers' = 'customers';
  readonly managePerm = 'CUSTOMER_MANAGE';
  readonly title = 'Clients et dettes';
  readonly singular = 'client';
  readonly base = '/clients';

  constructor() {
    super();
    this.load();
  }

  load(): void {
    // la liste ne porte pas l'encours : il vient de la vue des soldes (droits CUSTOMER_MANAGE, PAYMENT_MANAGE, REPORT_READ)
    const canBalances = this.auth.has('CUSTOMER_MANAGE', 'PAYMENT_MANAGE', 'REPORT_READ');
    const canList = this.auth.has('CUSTOMER_MANAGE', 'SALE_CREATE');
    const balances: Observable<Page<BalanceRow> | null> = canBalances
      ? this.api.get<Page<BalanceRow>>('/customers/balances', { debtorsOnly: false, size: 200 })
      : of(null);
    balances.subscribe({
      next: (p) => {
        const due = new Map<string, number>((p?.items ?? []).map((b) => [b.id, b.outstanding]));
        if (!canList) {
          this.rows.set((p?.items ?? []).map((b) => ({ ...b, email: null, address: null, active: true })));
          return;
        }
        this.api.get<Customer[]>('/customers').subscribe({
          next: (list) => this.rows.set(list.map((c) => ({ ...c, outstanding: due.get(c.id) ?? c.outstanding ?? 0 }))),
          error: (e) => this.notify.error(e),
        });
      },
      error: (e) => this.notify.error(e),
    });
  }
}

@Component({ selector: 'fg-suppliers', imports: [FormsModule, RouterLink, ...FORMAT_PIPES], template: TEMPLATE })
export class SuppliersPage extends PartnersBase {
  readonly kind: 'customers' | 'suppliers' = 'suppliers';
  readonly managePerm = 'SUPPLIER_MANAGE';
  readonly title = 'Fournisseurs';
  readonly singular = 'fournisseur';
  readonly base = '/fournisseurs';

  constructor() {
    super();
    this.load();
  }

  load(): void {
    const canList = this.auth.has('SUPPLIER_MANAGE', 'PURCHASE_MANAGE');
    const canBalances = this.auth.has('SUPPLIER_MANAGE', 'PAYMENT_MANAGE', 'REPORT_READ');
    const balances: Observable<Page<BalanceRow> | null> = canBalances
      ? this.api.get<Page<BalanceRow>>('/suppliers/balances', { creditorsOnly: false, size: 200 })
      : of(null);
    balances.subscribe({
      next: (p) => {
        const due = new Map<string, number>((p?.items ?? []).map((b) => [b.id, b.outstanding]));
        if (!canList) {
          this.rows.set((p?.items ?? []).map((b) => ({ ...b, email: null, address: null, active: true })));
          return;
        }
        this.api.get<Supplier[]>('/suppliers').subscribe({
          next: (list) => this.rows.set(list.map((s) => ({ ...s, outstanding: due.get(s.id) ?? 0 }))),
          error: (e) => this.notify.error(e),
        });
      },
      error: (e) => this.notify.error(e),
    });
  }
}
