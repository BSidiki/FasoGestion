import { Component, OnInit, computed, inject, input, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { Router } from '@angular/router';
import { Api } from '../../core/api';
import { Auth } from '../../core/auth';
import { FORMAT_PIPES, PAYMENT_METHODS, fcfa, round2 } from '../../core/format';
import { CashRegister, Sale, SalesReturn, StoreLocation } from '../../core/models';
import { Notify } from '../../core/notify';
import { RefData, nameOf } from '../../core/refdata';
import { BrandingStore } from '../../core/branding';

interface ReturnRow {
  saleItemId: string;
  name: string;
  unit: string;
  max: number;
  quantity: number;
  restock: boolean;
}

@Component({
  selector: 'fg-sale-detail',
  imports: [FormsModule, ...FORMAT_PIPES],
  template: `
    @if (sale(); as s) {
      <div class="page-head">
        <h1>Vente {{ s.number || '(brouillon)' }} <span class="badge" [class]="'s-' + s.status">{{ s.status | label }}</span></h1>
        <div class="actions-row no-print">
          <button type="button" class="btn" (click)="print()">Imprimer</button>
          @if (canReturn()) { <button type="button" class="btn" (click)="startReturn()">Retour client</button> }
          @if (canPay()) { <button type="button" class="btn primary" (click)="paying.set(!paying())">Encaisser le reste</button> }
          @if (canCancel()) { <button type="button" class="btn danger-btn" (click)="cancel()">Annuler la vente</button> }
        </div>
      </div>

      <div class="print-area card">
        <div class="print-only print-brand">
          @if (brand.logo(); as src) { <img [src]="src" alt="" /> }
          <div><strong>{{ brand.printName() }}</strong>@if (brand.slogan(); as sl) { <br /><small>{{ sl }}</small> }</div>
        </div>
        <div class="kv">
          <div><span>Date</span><strong>{{ s.validatedAt ?? s.saleDate | dt }}</strong></div>
          <div><span>Boutique</span><strong>{{ storeName(s.storeLocationId) }}</strong></div>
          <div><span>Client</span><strong>{{ s.customerName || 'Client de passage' }}</strong></div>
          <div><span>Total</span><strong>{{ s.totalAmount | fcfa }}</strong></div>
          <div><span>Payé</span><strong>{{ s.amountPaid | fcfa }}</strong></div>
          <div><span>Reste dû</span><strong [class.danger]="s.remainingDue > 0">{{ s.remainingDue | fcfa }}</strong></div>
        </div>
        <div class="table-wrap">
          <table class="table">
            <thead><tr><th>Produit</th><th class="num">Qté</th><th class="num">Prix</th><th class="num">Remise</th><th class="num">Total</th><th class="num">Retourné</th></tr></thead>
            <tbody>
              @for (l of s.lines; track l.id) {
                <tr>
                  <td>{{ l.productName }}</td>
                  <td class="num">{{ l.quantity | qty }} {{ l.unitSymbol }}</td>
                  <td class="num">{{ l.unitPrice | fcfa }}</td>
                  <td class="num">{{ l.discountAmount ? (l.discountAmount | fcfa) : '' }}</td>
                  <td class="num">{{ l.lineTotal | fcfa }}</td>
                  <td class="num">{{ l.returnedQuantity ? (l.returnedQuantity | qty) : '' }}</td>
                </tr>
              }
            </tbody>
            <tfoot>
              <tr><td colspan="4">Sous-total</td><td class="num">{{ s.subtotal | fcfa }}</td><td></td></tr>
              @if (s.discountAmount) { <tr><td colspan="4">Remise</td><td class="num">− {{ s.discountAmount | fcfa }}</td><td></td></tr> }
              <tr class="grand"><td colspan="4">Total</td><td class="num">{{ s.totalAmount | fcfa }}</td><td></td></tr>
            </tfoot>
          </table>
        </div>
        @if (s.payments.length) {
          <h3>Paiements</h3>
          <ul class="plain">
            @for (p of s.payments; track $index) { <li>{{ p.method | label }} : {{ p.amount | fcfa }}</li> }
          </ul>
        }
        @if (s.notes) { <p class="muted">{{ s.notes }}</p> }
      </div>

      @if (paying()) {
        <form class="card form-grid" (ngSubmit)="pay()">
          <h3 class="full">Règlement du client sur cette vente</h3>
          <label>Montant <input type="number" inputmode="decimal" name="amt" [(ngModel)]="payAmount" min="1" step="any" required /></label>
          <label>Mode
            <select name="m" [(ngModel)]="payMethod">
              @for (m of methods; track m.code) { <option [value]="m.code">{{ m.label }}</option> }
            </select>
          </label>
          @if (payMethod === 'CASH') {
            <label>Caisse
              <select name="reg" [(ngModel)]="paySession" required>
                @for (r of openRegisters(); track r.id) { <option [value]="r.openSessionId">{{ r.name }}</option> }
              </select>
            </label>
          } @else {
            <label>Référence <input name="ref" [(ngModel)]="payRef" /></label>
          }
          <div class="full actions-row">
            <button type="submit" class="btn primary" [disabled]="busy()">Enregistrer le règlement</button>
            <button type="button" class="btn ghost" (click)="paying.set(false)">Fermer</button>
          </div>
        </form>
      }

      @if (returnRows(); as rows) {
        <form class="card" (ngSubmit)="saveReturn()">
          <h3>Retour de marchandise</h3>
          <div class="table-wrap">
            <table class="table">
              <thead><tr><th>Produit</th><th class="num">Retournable</th><th>Quantité rendue</th><th>Remettre en stock</th></tr></thead>
              <tbody>
                @for (r of rows; track r.saleItemId) {
                  <tr>
                    <td>{{ r.name }}</td>
                    <td class="num">{{ r.max | qty }} {{ r.unit }}</td>
                    <td><input type="number" inputmode="decimal" class="narrow" min="0" [max]="r.max" step="any" [name]="'q' + r.saleItemId" [(ngModel)]="r.quantity" /></td>
                    <td><input type="checkbox" [name]="'r' + r.saleItemId" [(ngModel)]="r.restock" /> <span class="muted small-text">décocher si abîmé</span></td>
                  </tr>
                }
              </tbody>
            </table>
          </div>
          <div class="form-grid">
            <label class="full">Motif <input name="reason" [(ngModel)]="returnReason" placeholder="Ex. produit périmé" /></label>
            <label>Rembourser le client
              <select name="refund" [(ngModel)]="refundMethod">
                <option value="">Non (avoir / baisse de la dette)</option>
                @for (m of methods; track m.code) { <option [value]="m.code">Oui, en {{ m.label }}</option> }
              </select>
            </label>
            @if (refundMethod === 'CASH') {
              <label>Caisse
                <select name="rsess" [(ngModel)]="refundSession" required>
                  @for (r of openRegisters(); track r.id) { <option [value]="r.openSessionId">{{ r.name }}</option> }
                </select>
              </label>
            }
          </div>
          <div class="actions-row">
            <button type="submit" class="btn primary" [disabled]="busy()">Valider le retour</button>
            <button type="button" class="btn ghost" (click)="returnRows.set(null)">Fermer</button>
          </div>
        </form>
      }
    }
  `,
})
export class SaleDetailPage implements OnInit {
  readonly id = input.required<string>();
  readonly auth = inject(Auth);
  private readonly api = inject(Api);
  private readonly notify = inject(Notify);
  private readonly router = inject(Router);
  private readonly refData = inject(RefData);
  readonly brand = inject(BrandingStore);
  readonly methods = PAYMENT_METHODS;

  readonly sale = signal<Sale | null>(null);
  readonly stores = signal<StoreLocation[]>([]);
  readonly registers = signal<CashRegister[]>([]);
  readonly busy = signal(false);
  readonly paying = signal(false);
  readonly returnRows = signal<ReturnRow[] | null>(null);
  payAmount: number | null = null;
  payMethod = 'CASH';
  payRef = '';
  paySession = '';
  returnReason = '';
  refundMethod = '';
  refundSession = '';

  readonly openRegisters = computed(() =>
    this.registers().filter((r) => r.openSessionId && (!this.sale() || r.storeLocationId === this.sale()!.storeLocationId)),
  );
  readonly done = computed(() => ['VALIDATED', 'PARTIALLY_RETURNED'].includes(this.sale()?.status ?? ''));
  readonly canCancel = computed(() => this.auth.has('SALE_CANCEL') && (this.done() || this.sale()?.status === 'DRAFT'));
  readonly canReturn = computed(() => this.auth.has('RETURN_MANAGE') && this.done());
  readonly canPay = computed(() => this.auth.has('PAYMENT_MANAGE') && this.done() && !!this.sale()?.customerId && this.sale()!.remainingDue > 0);

  constructor() {
    this.refData.storeLocations().subscribe((s) => this.stores.set(s));
    this.refData.cashRegisters().subscribe({
      next: (r) => {
        this.registers.set(r);
      },
      error: () => undefined,
    });
  }

  ngOnInit(): void {
    this.load();
  }

  load(): void {
    this.api.get<Sale>('/sales/' + this.id()).subscribe({
      next: (s) => {
        this.sale.set(s);
        this.payAmount = s.remainingDue;
        this.paySession = this.openRegisters()[0]?.openSessionId ?? '';
        this.refundSession = this.paySession;
      },
      error: (e) => this.notify.error(e),
    });
  }

  storeName(id: string): string {
    return nameOf(this.stores(), id);
  }

  print(): void {
    window.print();
  }

  cancel(): void {
    const reason = prompt("Motif de l'annulation (obligatoire) :");
    if (!reason?.trim()) return;
    const cancelPayments = (this.sale()?.amountPaid ?? 0) > 0
      ? confirm('Annuler aussi les paiements reçus (rembourser le client) ?\nOK = oui, Annuler = non')
      : false;
    this.busy.set(true);
    this.api.post<Sale>(`/sales/${this.id()}/cancel`, { reason: reason.trim(), cancelPayments }).subscribe({
      next: (s) => {
        this.busy.set(false);
        this.sale.set(s);
        this.notify.ok('Vente annulée, stock remis en place.');
      },
      error: (e) => {
        this.busy.set(false);
        this.notify.error(e);
      },
    });
  }

  pay(): void {
    const s = this.sale();
    if (!s?.customerId || !this.payAmount) return;
    this.busy.set(true);
    this.api
      .post(`/customers/${s.customerId}/payments`, {
        amount: this.payAmount,
        method: this.payMethod,
        cashSessionId: this.payMethod === 'CASH' ? this.paySession || null : null,
        reference: this.payRef || null,
        documentIds: [s.id],
      })
      .subscribe({
        next: () => {
          this.busy.set(false);
          this.paying.set(false);
          this.notify.ok('Règlement enregistré.');
          this.load();
        },
        error: (e) => {
          this.busy.set(false);
          this.notify.error(e);
        },
      });
  }

  startReturn(): void {
    const s = this.sale();
    if (!s) return;
    this.returnRows.set(
      s.lines
        .map((l) => ({
          saleItemId: l.id, name: l.productName, unit: l.unitSymbol,
          max: round2(l.quantity - (l.returnedQuantity ?? 0)), quantity: 0, restock: true,
        }))
        .filter((r) => r.max > 0),
    );
  }

  saveReturn(): void {
    const rows = (this.returnRows() ?? []).filter((r) => Number(r.quantity) > 0);
    if (!rows.length) {
      this.notify.error('Indiquez au moins une quantité rendue.');
      return;
    }
    if (rows.some((r) => r.quantity > r.max)) {
      this.notify.error('Une quantité dépasse ce qui peut être rendu.');
      return;
    }
    const body = {
      reason: this.returnReason || null,
      validate: true,
      lines: rows.map((r) => ({ saleItemId: r.saleItemId, quantity: Number(r.quantity), restock: r.restock })),
      refund: this.refundMethod
        ? { method: this.refundMethod, cashSessionId: this.refundMethod === 'CASH' ? this.refundSession || null : null }
        : null,
    };
    this.busy.set(true);
    this.api.post<SalesReturn>(`/sales/${this.id()}/returns`, body).subscribe({
      next: (r) => {
        this.busy.set(false);
        this.notify.ok(`Retour ${r.number} validé : avoir de ${fcfa(r.totalCredit)}.`);
        this.router.navigate(['/retours', r.id]);
      },
      error: (e) => {
        this.busy.set(false);
        this.notify.error(e);
      },
    });
  }
}
