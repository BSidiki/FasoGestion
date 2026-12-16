import { Component, OnInit, computed, inject, input, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { Router, RouterLink } from '@angular/router';
import { Api } from '../../core/api';
import { Auth } from '../../core/auth';
import { FORMAT_PIPES } from '../../core/format';
import { Purchase, Receipt, StockLocation } from '../../core/models';
import { Notify } from '../../core/notify';
import { RefData } from '../../core/refdata';

@Component({
  selector: 'fg-purchase-detail',
  imports: [FormsModule, RouterLink, ...FORMAT_PIPES],
  template: `
    @if (p(); as p) {
      <div class="page-head">
        <h1>Achat {{ p.number || '(brouillon)' }} <span class="badge" [class]="'s-' + p.status">{{ p.status | label }}</span></h1>
        <div class="actions-row no-print">
          <a class="btn ghost" routerLink="/achats">‹ Achats</a>
          <button type="button" class="btn" (click)="print()">Imprimer</button>
          @if (p.status === 'DRAFT' && auth.has('PURCHASE_MANAGE')) {
            <a class="btn" [routerLink]="['/achats', p.id, 'modifier']">Modifier</a>
            <button type="button" class="btn primary" (click)="act('confirm')">Confirmer la commande</button>
          }
          @if (receivable() && auth.has('PURCHASE_RECEIVE')) {
            <button type="button" class="btn primary" (click)="startReceipt()">Réceptionner</button>
          }
          @if ((p.status === 'DRAFT' || p.status === 'CONFIRMED') && auth.has('PURCHASE_MANAGE')) {
            <button type="button" class="btn danger-btn" (click)="act('cancel')">Annuler</button>
          }
          @if (p.status !== 'DRAFT' && p.status !== 'CANCELLED' && auth.has('PAYMENT_MANAGE')) {
            <a class="btn" [routerLink]="['/fournisseurs', p.supplierId]">Payer le fournisseur</a>
          }
        </div>
      </div>

      <div class="card print-area">
        <div class="kv">
          <div><span>Fournisseur</span><strong>{{ p.supplierName }}</strong></div>
          <div><span>Date</span><strong>{{ p.purchaseDate | dt: true }}</strong></div>
          <div><span>Total</span><strong>{{ p.totalAmount | fcfa }}</strong></div>
          <div><span>Payé</span><strong>{{ p.amountPaid | fcfa }}</strong></div>
        </div>
        <div class="table-wrap">
          <table class="table">
            <thead><tr><th>Produit</th><th class="num">Commandé</th><th class="num">Coût</th><th class="num">Total</th><th class="num">Reçu</th><th class="num">Reste</th></tr></thead>
            <tbody>
              @for (l of p.lines; track l.id) {
                <tr>
                  <td>{{ l.productName }}</td>
                  <td class="num">{{ l.quantity | qty }} {{ l.unitSymbol }}</td>
                  <td class="num">{{ l.unitCost | fcfa }}</td>
                  <td class="num">{{ l.lineTotal | fcfa }}</td>
                  <td class="num">{{ l.receivedQuantity | qty }}</td>
                  <td class="num" [class.danger]="l.remainingQuantity > 0 && p.status !== 'DRAFT'">{{ l.remainingQuantity | qty }}</td>
                </tr>
              }
            </tbody>
            <tfoot>
              @if (p.discountAmount) { <tr><td colspan="3">Remise</td><td class="num">− {{ p.discountAmount | fcfa }}</td><td colspan="2"></td></tr> }
              <tr class="grand"><td colspan="3">Total</td><td class="num">{{ p.totalAmount | fcfa }}</td><td colspan="2"></td></tr>
            </tfoot>
          </table>
        </div>
        @if (p.notes) { <p class="muted">{{ p.notes }}</p> }
      </div>

      @if (receipt(); as r) {
        <form class="card" (ngSubmit)="receive()">
          <h3>Réception de marchandise</h3>
          <div class="form-grid">
            <label>Dépôt de destination
              <select name="loc" [(ngModel)]="r.stockLocationId" required>
                @for (d of depots(); track d.id) { <option [value]="d.id">{{ d.name }}</option> }
              </select>
            </label>
            <label class="check"><input type="checkbox" name="val" [(ngModel)]="r.validate" /> Entrer en stock tout de suite</label>
          </div>
          <div class="table-wrap">
            <table class="table">
              <thead><tr><th>Produit</th><th class="num">Reste à recevoir</th><th>Quantité reçue</th></tr></thead>
              <tbody>
                @for (l of r.lines; track l.purchaseItemId) {
                  <tr>
                    <td>{{ l.name }}</td>
                    <td class="num">{{ l.remaining | qty }} {{ l.unit }}</td>
                    <td><input type="number" class="narrow" inputmode="decimal" min="0" [max]="l.remaining" step="any" [name]="'q' + l.purchaseItemId" [(ngModel)]="l.quantity" /></td>
                  </tr>
                }
              </tbody>
            </table>
          </div>
          <div class="actions-row">
            <button type="submit" class="btn primary" [disabled]="busy()">Enregistrer la réception</button>
            <button type="button" class="btn ghost" (click)="receipt.set(null)">Fermer</button>
          </div>
        </form>
      }

      @if (p.receipts.length) {
        <h3>Bons de réception</h3>
        <ul class="plain card">
          @for (r of p.receipts; track r.id) {
            <li><a [routerLink]="['/receptions', r.id]">{{ r.number || 'Brouillon' }}</a> · {{ r.receivedAt | dt }} · <span class="badge" [class]="'s-' + r.status">{{ r.status | label }}</span></li>
          }
        </ul>
      }
    }
  `,
})
export class PurchaseDetailPage implements OnInit {
  readonly id = input.required<string>();
  readonly auth = inject(Auth);
  private readonly api = inject(Api);
  private readonly notify = inject(Notify);
  private readonly router = inject(Router);

  readonly p = signal<Purchase | null>(null);
  readonly depots = signal<StockLocation[]>([]);
  readonly busy = signal(false);
  readonly receipt = signal<{
    stockLocationId: string;
    validate: boolean;
    lines: { purchaseItemId: string; name: string; unit: string; remaining: number; quantity: number }[];
  } | null>(null);
  readonly receivable = computed(() => ['CONFIRMED', 'PARTIALLY_RECEIVED'].includes(this.p()?.status ?? ''));

  constructor() {
    inject(RefData).stockLocations().subscribe((d) => this.depots.set(d.filter((x) => x.active)));
  }

  ngOnInit(): void {
    this.load();
  }

  load(): void {
    this.api.get<Purchase>('/purchases/' + this.id()).subscribe({ next: (p) => this.p.set(p), error: (e) => this.notify.error(e) });
  }

  act(action: 'confirm' | 'cancel'): void {
    if (action === 'cancel' && !confirm('Annuler cet achat ?')) return;
    this.api.post<Purchase>(`/purchases/${this.id()}/${action}`).subscribe({
      next: (p) => {
        this.p.set(p);
        this.notify.ok(action === 'confirm' ? `Commande ${p.number} confirmée.` : 'Achat annulé.');
      },
      error: (e) => this.notify.error(e),
    });
  }

  startReceipt(): void {
    const p = this.p();
    if (!p) return;
    this.receipt.set({
      stockLocationId: this.depots()[0]?.id ?? '',
      validate: true,
      lines: p.lines
        .filter((l) => l.remainingQuantity > 0)
        .map((l) => ({ purchaseItemId: l.id, name: l.productName, unit: l.unitSymbol, remaining: l.remainingQuantity, quantity: l.remainingQuantity })),
    });
  }

  receive(): void {
    const r = this.receipt();
    if (!r) return;
    const lines = r.lines.filter((l) => Number(l.quantity) > 0);
    if (!lines.length) {
      this.notify.error('Indiquez au moins une quantité reçue.');
      return;
    }
    this.busy.set(true);
    this.api
      .post<Receipt>(`/purchases/${this.id()}/receipts`, {
        stockLocationId: r.stockLocationId,
        validate: r.validate,
        lines: lines.map((l) => ({ purchaseItemId: l.purchaseItemId, quantityReceived: Number(l.quantity) })),
      })
      .subscribe({
        next: (rc) => {
          this.busy.set(false);
          this.receipt.set(null);
          this.notify.ok(rc.status === 'VALIDATED' ? `Réception ${rc.number} : stock mis à jour.` : 'Bon de réception enregistré en brouillon.');
          this.load();
        },
        error: (e) => {
          this.busy.set(false);
          this.notify.error(e);
        },
      });
  }

  print(): void {
    window.print();
  }
}
