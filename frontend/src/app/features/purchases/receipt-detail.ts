import { Component, OnInit, inject, input, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { Api } from '../../core/api';
import { Auth } from '../../core/auth';
import { FORMAT_PIPES } from '../../core/format';
import { Receipt } from '../../core/models';
import { Notify } from '../../core/notify';

@Component({
  selector: 'fg-receipt-detail',
  imports: [RouterLink, ...FORMAT_PIPES],
  template: `
    @if (r(); as r) {
      <div class="page-head">
        <h1>Réception {{ r.number || '(brouillon)' }} <span class="badge" [class]="'s-' + r.status">{{ r.status | label }}</span></h1>
        <div class="actions-row no-print">
          <a class="btn ghost" [routerLink]="['/achats', r.purchaseId]">‹ Achat {{ r.purchaseNumber }}</a>
          @if (r.status === 'DRAFT' && auth.has('PURCHASE_RECEIVE')) {
            <button type="button" class="btn primary" (click)="act('validate')">Valider (entrée en stock)</button>
            <button type="button" class="btn danger-btn" (click)="act('cancel')">Annuler</button>
          }
        </div>
      </div>
      <div class="card">
        <p>Reçu le {{ r.receivedAt | dt }}</p>
        <div class="table-wrap">
          <table class="table">
            <thead><tr><th>Produit</th><th class="num">Quantité</th><th class="num">En unité de base</th><th class="num">Coût</th></tr></thead>
            <tbody>
              @for (l of r.lines; track l.id) {
                <tr><td>{{ l.productName }}</td><td class="num">{{ l.quantityReceived | qty }}</td><td class="num">{{ l.baseQuantity | qty }}</td><td class="num">{{ l.unitCost | fcfa }}</td></tr>
              }
            </tbody>
          </table>
        </div>
      </div>
    }
  `,
})
export class ReceiptDetailPage implements OnInit {
  readonly id = input.required<string>();
  readonly auth = inject(Auth);
  private readonly api = inject(Api);
  private readonly notify = inject(Notify);
  readonly r = signal<Receipt | null>(null);

  ngOnInit(): void {
    this.api.get<Receipt>('/goods-receipts/' + this.id()).subscribe({ next: (r) => this.r.set(r), error: (e) => this.notify.error(e) });
  }

  act(a: 'validate' | 'cancel'): void {
    if (a === 'cancel' && !confirm('Annuler ce bon de réception ?')) return;
    this.api.post<Receipt>(`/goods-receipts/${this.id()}/${a}`).subscribe({
      next: (r) => {
        this.r.set(r);
        this.notify.ok(a === 'validate' ? 'Stock mis à jour.' : 'Bon annulé.');
      },
      error: (e) => this.notify.error(e),
    });
  }
}
