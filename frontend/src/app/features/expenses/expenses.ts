import { Component, computed, inject, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { Api } from '../../core/api';
import { Auth } from '../../core/auth';
import { FORMAT_PIPES, PAYMENT_METHODS, dayEnd, dayStart } from '../../core/format';
import { CashRegister, Expense, ExpenseCategory, Page, StoreLocation } from '../../core/models';
import { Notify } from '../../core/notify';
import { RefData } from '../../core/refdata';
import { Pager } from '../../shared/pager';

interface ExpenseForm {
  expenseCategoryId: string;
  amount: number | null;
  description: string;
  method: string;
  cashSessionId: string | null;
  reference: string | null;
  storeLocationId: string | null;
}

@Component({
  selector: 'fg-expenses',
  imports: [FormsModule, Pager, ...FORMAT_PIPES],
  template: `
    <div class="page-head">
      <h1>Dépenses</h1>
      @if (canManage()) {
        <div class="actions-row">
          <button type="button" class="btn" (click)="showCats.set(!showCats())">Catégories</button>
          <button type="button" class="btn primary" (click)="startNew()">Nouvelle dépense</button>
        </div>
      }
    </div>

    @if (showCats()) {
      <div class="card">
        <h3>Catégories de dépenses</h3>
        <ul class="plain">
          @for (c of categories(); track c.id) {
            <li [class.inactive]="!c.active">{{ c.name }} <span class="muted">({{ c.code }})</span>
              <button type="button" class="btn small ghost" (click)="toggleCat(c)">{{ c.active ? 'Désactiver' : 'Réactiver' }}</button></li>
          } @empty { <li class="muted">Aucune catégorie : créez-en une (Loyer, Électricité, Transport…).</li> }
        </ul>
        <form class="inline-fields" (ngSubmit)="addCat()">
          <input name="cc" [(ngModel)]="catCode" placeholder="Code (ex. LOYER)" required maxlength="40" />
          <input name="cn" [(ngModel)]="catName" placeholder="Nom (ex. Loyer)" required maxlength="120" />
          <button type="submit" class="btn" [disabled]="!catCode || !catName">Ajouter</button>
        </form>
      </div>
    }

    @if (form(); as f) {
      <form class="card form-grid" (ngSubmit)="save()" #ef="ngForm">
        <h3 class="full">Nouvelle dépense</h3>
        <label>Catégorie *
          <select name="cat" [(ngModel)]="f.expenseCategoryId" required>
            @for (c of activeCats(); track c.id) { <option [value]="c.id">{{ c.name }}</option> }
          </select>
        </label>
        <label>Montant (FCFA) * <input name="amount" type="number" inputmode="decimal" min="1" step="any" [(ngModel)]="f.amount" required /></label>
        <label class="full">Description * <input name="desc" [(ngModel)]="f.description" required maxlength="500" placeholder="Ex. facture SONABEL de novembre" /></label>
        <label>Payé en
          <select name="method" [(ngModel)]="f.method">
            @for (m of methods; track m.code) { <option [value]="m.code">{{ m.label }}</option> }
          </select>
        </label>
        @if (f.method === 'CASH') {
          <label>Caisse *
            <select name="sess" [(ngModel)]="f.cashSessionId" required>
              @for (r of openRegisters(); track r.id) { <option [value]="r.openSessionId">{{ r.name }}</option> }
            </select>
            @if (!openRegisters().length) { <span class="danger small-text">Aucune caisse ouverte</span> }
          </label>
        } @else {
          <label>Référence <input name="ref" [(ngModel)]="f.reference" /></label>
          @if (stores().length > 1) {
            <label>Boutique
              <select name="store" [(ngModel)]="f.storeLocationId">
                <option [ngValue]="null">Générale</option>
                @for (s of stores(); track s.id) { <option [ngValue]="s.id">{{ s.name }}</option> }
              </select>
            </label>
          }
        }
        <div class="full actions-row">
          <button type="submit" class="btn primary" [disabled]="ef.invalid || busy()">Enregistrer</button>
          <button type="button" class="btn ghost" (click)="form.set(null)">Annuler</button>
        </div>
      </form>
    }

    <div class="filters card">
      <label>Du <input type="date" [(ngModel)]="from" (change)="load(0)" /></label>
      <label>Au <input type="date" [(ngModel)]="to" (change)="load(0)" /></label>
      <label>Catégorie
        <select [(ngModel)]="catFilter" (change)="load(0)">
          <option value="">Toutes</option>
          @for (c of categories(); track c.id) { <option [value]="c.id">{{ c.name }}</option> }
        </select>
      </label>
    </div>
    @if (page(); as p) {
      <div class="summary-line">Total affiché : <strong>{{ total(p.items) | fcfa }}</strong></div>
      <div class="table-wrap card">
        <table class="table">
          <thead><tr><th>N°</th><th>Date</th><th>Catégorie</th><th>Description</th><th>Mode</th><th class="num">Montant</th><th></th></tr></thead>
          <tbody>
            @for (x of p.items; track x.id) {
              <tr [class.inactive]="x.status === 'CANCELLED'">
                <td>{{ x.number }}</td><td>{{ x.expenseDate | dt }}</td><td>{{ x.categoryName }}</td><td>{{ x.description }}</td>
                <td>{{ x.method | label }}</td><td class="num">{{ x.amount | fcfa }}</td>
                <td>
                  @if (x.status === 'CANCELLED') { <span class="badge s-CANCELLED">Annulée</span> }
                  @else if (canManage()) { <button type="button" class="btn small ghost" (click)="cancel(x)">Annuler</button> }
                </td>
              </tr>
            } @empty {
              <tr><td colspan="7" class="empty">Aucune dépense.</td></tr>
            }
          </tbody>
        </table>
      </div>
      <fg-pager [page]="p.page" [size]="p.size" [total]="p.total" (go)="load($event)" />
    }
  `,
})
export class ExpensesPage {
  readonly auth = inject(Auth);
  private readonly api = inject(Api);
  private readonly notify = inject(Notify);
  private readonly refData = inject(RefData);
  readonly methods = PAYMENT_METHODS;

  readonly categories = signal<ExpenseCategory[]>([]);
  readonly activeCats = computed(() => this.categories().filter((c) => c.active));
  readonly registers = signal<CashRegister[]>([]);
  readonly openRegisters = computed(() => this.registers().filter((r) => r.openSessionId));
  readonly stores = signal<StoreLocation[]>([]);
  readonly page = signal<Page<Expense> | null>(null);
  readonly form = signal<ExpenseForm | null>(null);
  readonly showCats = signal(false);
  readonly busy = signal(false);
  from = '';
  to = '';
  catFilter = '';
  catCode = '';
  catName = '';

  constructor() {
    this.loadCats();
    this.refData.storeLocations().subscribe((s) => this.stores.set(s));
    this.refData.cashRegisters().subscribe({ next: (r) => this.registers.set(r), error: () => undefined });
    this.load(0);
  }

  canManage(): boolean {
    return this.auth.has('EXPENSE_MANAGE');
  }

  loadCats(): void {
    this.api.get<ExpenseCategory[]>('/expense-categories').subscribe({ next: (c) => this.categories.set(c), error: () => undefined });
  }

  load(n: number): void {
    this.api
      .get<Page<Expense>>('/expenses', { from: dayStart(this.from), to: dayEnd(this.to), categoryId: this.catFilter, page: n })
      .subscribe({ next: (p) => this.page.set(p), error: (e) => this.notify.error(e) });
  }

  total(items: Expense[]): number {
    return items.filter((x) => x.status !== 'CANCELLED').reduce((a, x) => a + x.amount, 0);
  }

  startNew(): void {
    if (!this.activeCats().length) {
      this.showCats.set(true);
      this.notify.info("Créez d'abord une catégorie de dépense.");
      return;
    }
    this.form.set({
      expenseCategoryId: this.activeCats()[0].id, amount: null, description: '', method: 'CASH',
      cashSessionId: this.openRegisters()[0]?.openSessionId ?? null, reference: null, storeLocationId: null,
    });
  }

  save(): void {
    const f = this.form();
    if (!f) return;
    const body = { ...f, cashSessionId: f.method === 'CASH' ? f.cashSessionId : null };
    this.busy.set(true);
    this.api.post<Expense>('/expenses', body).subscribe({
      next: (x) => {
        this.busy.set(false);
        this.form.set(null);
        this.notify.ok(`Dépense ${x.number} enregistrée.`);
        this.load(0);
      },
      error: (e) => {
        this.busy.set(false);
        this.notify.error(e);
      },
    });
  }

  cancel(x: Expense): void {
    const reason = prompt(`Motif de l'annulation de ${x.number} :`);
    if (!reason?.trim()) return;
    this.api.post(`/expenses/${x.id}/cancel`, { reason: reason.trim() }).subscribe({
      next: () => {
        this.notify.ok('Dépense annulée.');
        this.load(this.page()?.page ?? 0);
      },
      error: (e) => this.notify.error(e),
    });
  }

  addCat(): void {
    this.api.post('/expense-categories', { code: this.catCode.trim().toUpperCase(), name: this.catName.trim(), active: true }).subscribe({
      next: () => {
        this.catCode = '';
        this.catName = '';
        this.loadCats();
      },
      error: (e) => this.notify.error(e),
    });
  }

  toggleCat(c: ExpenseCategory): void {
    this.api.put(`/expense-categories/${c.id}`, { code: c.code, name: c.name, active: !c.active }).subscribe({
      next: () => this.loadCats(),
      error: (e) => this.notify.error(e),
    });
  }
}
