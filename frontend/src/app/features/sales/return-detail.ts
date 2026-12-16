import { Component, OnInit, inject, input, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { Api } from '../../core/api';
import { FORMAT_PIPES } from '../../core/format';
import { SalesReturn } from '../../core/models';
import { Notify } from '../../core/notify';

@Component({
  selector: 'fg-return-detail',
  imports: [RouterLink, ...FORMAT_PIPES],
  template: `
    @if (ret(); as r) {
      <div class="page-head">
        <h1>Retour {{ r.number || '(brouillon)' }} <span class="badge" [class]="'s-' + r.status">{{ r.status | label }}</span></h1>
        <div class="actions-row no-print">
          <a class="btn" [routerLink]="['/ventes', r.saleId]">Voir la vente {{ r.saleNumber }}</a>
          <button type="button" class="btn" (click)="print()">Imprimer</button>
        </div>
      </div>
      <div class="card print-area">
        <div class="kv">
          <div><span>Date</span><strong>{{ r.returnedAt | dt }}</strong></div>
          <div><span>Client</span><strong>{{ r.customerName || 'Client de passage' }}</strong></div>
          <div><span>Avoir total</span><strong>{{ r.totalCredit | fcfa }}</strong></div>
          <div><span>Reste dû sur la vente</span><strong>{{ r.saleRemainingDue | fcfa }}</strong></div>
        </div>
        @if (r.reason) { <p>Motif : {{ r.reason }}</p> }
        <div class="table-wrap">
          <table class="table">
            <thead><tr><th>Produit</th><th class="num">Quantité</th><th class="num">Avoir</th><th>Remis en stock</th></tr></thead>
            <tbody>
              @for (l of r.lines; track l.id) {
                <tr>
                  <td>{{ l.productName }}</td>
                  <td class="num">{{ l.quantity | qty }} {{ l.unitSymbol }}</td>
                  <td class="num">{{ l.refundAmount | fcfa }}</td>
                  <td>{{ l.restock ? 'Oui' : 'Non (abîmé)' }}</td>
                </tr>
              }
            </tbody>
          </table>
        </div>
        @for (p of r.refunds; track p.paymentId) {
          <p>Remboursé : {{ p.amount | fcfa }} en {{ p.method | label }} ({{ p.paymentNumber }})</p>
        }
      </div>
    }
  `,
})
export class ReturnDetailPage implements OnInit {
  readonly id = input.required<string>();
  private readonly api = inject(Api);
  private readonly notify = inject(Notify);
  readonly ret = signal<SalesReturn | null>(null);

  ngOnInit(): void {
    this.api.get<SalesReturn>('/sales-returns/' + this.id()).subscribe({
      next: (r) => this.ret.set(r),
      error: (e) => this.notify.error(e),
    });
  }

  print(): void {
    window.print();
  }
}
