import { Component, Directive, OnInit, computed, inject, input, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { RouterLink } from '@angular/router';
import { Api } from '../../core/api';
import { Auth } from '../../core/auth';
import { FORMAT_PIPES, PAYMENT_METHODS, fcfa } from '../../core/format';
import { CashRegister, PaymentView, Statement } from '../../core/models';
import { Notify } from '../../core/notify';
import { RefData } from '../../core/refdata';

/** Compte d'un client ou d'un fournisseur : documents non soldés, derniers paiements, règlement. */
@Directive()
abstract class StatementBase implements OnInit {
  readonly id = input.required<string>();
  readonly auth = inject(Auth);
  protected readonly api = inject(Api);
  protected readonly notify = inject(Notify);
  readonly methods = PAYMENT_METHODS;
  abstract readonly kind: 'customers' | 'suppliers';

  readonly st = signal<Statement | null>(null);
  readonly registers = signal<CashRegister[]>([]);
  readonly selected = signal<Set<string>>(new Set());
  readonly busy = signal(false);
  amount: number | null = null;
  method = 'CASH';
  sessionId = '';
  reference = '';
  notes = '';

  readonly openRegisters = computed(() => this.registers().filter((r) => r.openSessionId));
  readonly selectedDue = computed(() =>
    (this.st()?.openDocuments ?? []).filter((d) => this.selected().has(d.id)).reduce((a, d) => a + d.due, 0),
  );

  constructor() {
    inject(RefData).cashRegisters().subscribe({
      next: (r) => {
        this.registers.set(r);
        this.sessionId = this.openRegisters()[0]?.openSessionId ?? '';
      },
      error: () => undefined,
    });
  }

  ngOnInit(): void {
    this.load();
  }

  load(): void {
    this.api.get<Statement>(`/${this.kind}/${this.id()}/statement`).subscribe({
      next: (s) => {
        this.st.set(s);
        this.selected.set(new Set());
        this.amount = s.outstanding > 0 ? s.outstanding : null;
      },
      error: (e) => this.notify.error(e),
    });
  }

  toggle(id: string): void {
    const s = new Set(this.selected());
    if (s.has(id)) s.delete(id);
    else s.add(id);
    this.selected.set(s);
    if (s.size) this.amount = Math.round(this.selectedDue() * 100) / 100;
  }

  pay(): void {
    if (!this.amount || this.amount <= 0) return;
    this.busy.set(true);
    this.api
      .post<PaymentView>(`/${this.kind}/${this.id()}/payments`, {
        amount: this.amount,
        method: this.method,
        cashSessionId: this.method === 'CASH' ? this.sessionId || null : null,
        reference: this.reference || null,
        documentIds: [...this.selected()],
        notes: this.notes || null,
      })
      .subscribe({
        next: (p) => {
          this.busy.set(false);
          this.reference = '';
          this.notes = '';
          this.notify.ok(`Paiement ${p.number} de ${fcfa(p.amount)} enregistré.`);
          this.load();
        },
        error: (e) => {
          this.busy.set(false);
          this.notify.error(e);
        },
      });
  }
}

const TEMPLATE = `
  @if (st(); as s) {
    <div class="page-head">
      <h1>{{ s.name }}</h1>
      <a class="btn ghost" [routerLink]="back">‹ Retour à la liste</a>
    </div>
    <div class="kv card">
      <div><span>{{ kind === 'customers' ? 'Doit au total' : 'À payer au total' }}</span><strong [class.danger]="s.outstanding > 0">{{ s.outstanding | fcfa }}</strong></div>
      <div><span>Solde d'ouverture</span><strong>{{ s.openingBalance | fcfa }}</strong></div>
      @if (s.creditLimit) { <div><span>Plafond de crédit</span><strong>{{ s.creditLimit | fcfa }}</strong></div> }
      @if (s.outstanding < 0) { <div><span>Avance</span><strong class="ok">{{ -s.outstanding | fcfa }}</strong></div> }
    </div>

    <h3>{{ kind === 'customers' ? 'Ventes non soldées' : 'Achats non soldés' }}</h3>
    <div class="table-wrap card">
      <table class="table">
        <thead><tr>@if (canPay()) {<th></th>}<th>N°</th><th>Date</th><th class="num">Total</th><th class="num">Payé</th>@if (kind === 'customers') {<th class="num hide-sm">Avoirs</th>}<th class="num">Reste</th></tr></thead>
        <tbody>
          @for (d of s.openDocuments; track d.id) {
            <tr>
              @if (canPay()) { <td><input type="checkbox" [checked]="selected().has(d.id)" (change)="toggle(d.id)" aria-label="Régler ce document" /></td> }
              <td><a [routerLink]="[docBase, d.id]">{{ d.number }}</a></td>
              <td>{{ d.date | dt: true }}</td>
              <td class="num">{{ d.total | fcfa }}</td>
              <td class="num">{{ d.paid | fcfa }}</td>
              @if (kind === 'customers') { <td class="num hide-sm">{{ d.returnedCredit ? (d.returnedCredit | fcfa) : '' }}</td> }
              <td class="num danger">{{ d.due | fcfa }}</td>
            </tr>
          } @empty {
            <tr><td colspan="7" class="empty">Rien à régler.</td></tr>
          }
        </tbody>
      </table>
    </div>

    @if (canPay()) {
      <form class="card form-grid" (ngSubmit)="pay()">
        <h3 class="full">{{ kind === 'customers' ? 'Encaisser un règlement du client' : 'Payer le fournisseur' }}</h3>
        <p class="full muted small-text">Cochez les documents à régler en priorité ; sinon, le paiement règle d'abord les plus anciens. Un surplus devient une avance.</p>
        <label>Montant (FCFA) <input name="amount" type="number" inputmode="decimal" min="1" step="any" [(ngModel)]="amount" required /></label>
        <label>Mode
          <select name="method" [(ngModel)]="method">
            @for (m of methods; track m.code) { <option [value]="m.code">{{ m.label }}</option> }
          </select>
        </label>
        @if (method === 'CASH') {
          <label>Caisse
            <select name="session" [(ngModel)]="sessionId" required>
              @for (r of openRegisters(); track r.id) { <option [value]="r.openSessionId">{{ r.name }}</option> }
            </select>
            @if (!openRegisters().length) { <span class="danger small-text">Aucune caisse ouverte</span> }
          </label>
        } @else {
          <label>Référence <input name="ref" [(ngModel)]="reference" placeholder="N° de transaction" /></label>
        }
        <label class="full">Note <input name="notes" [(ngModel)]="notes" /></label>
        <div class="full"><button type="submit" class="btn primary" [disabled]="busy() || !amount">Enregistrer le paiement</button></div>
      </form>
    }

    <h3>Derniers paiements</h3>
    <div class="table-wrap card">
      <table class="table">
        <thead><tr><th>N°</th><th>Date</th><th>Mode</th><th class="num">Montant</th><th>Statut</th></tr></thead>
        <tbody>
          @for (p of s.lastPayments; track p.id) {
            <tr [class.inactive]="p.status === 'CANCELLED'">
              <td>{{ p.number }}</td><td>{{ p.date | dt }}</td><td>{{ p.method | label }}</td>
              <td class="num">{{ p.amount | fcfa }}</td><td>{{ p.status | label }}</td>
            </tr>
          } @empty {
            <tr><td colspan="5" class="empty">Aucun paiement.</td></tr>
          }
        </tbody>
      </table>
    </div>
  }
`;

@Component({ selector: 'fg-customer-statement', imports: [FormsModule, RouterLink, ...FORMAT_PIPES], template: TEMPLATE })
export class CustomerStatementPage extends StatementBase {
  readonly kind: 'customers' | 'suppliers' = 'customers';
  readonly back = '/clients';
  readonly docBase = '/ventes';
  canPay(): boolean {
    return this.auth.has('PAYMENT_MANAGE');
  }
}

@Component({ selector: 'fg-supplier-statement', imports: [FormsModule, RouterLink, ...FORMAT_PIPES], template: TEMPLATE })
export class SupplierStatementPage extends StatementBase {
  readonly kind: 'customers' | 'suppliers' = 'suppliers';
  readonly back = '/fournisseurs';
  readonly docBase = '/achats';
  canPay(): boolean {
    return this.auth.has('PAYMENT_MANAGE');
  }
}
