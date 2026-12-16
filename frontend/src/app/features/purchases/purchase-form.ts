import { Component, OnInit, computed, inject, input, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { Router, RouterLink } from '@angular/router';
import { Api } from '../../core/api';
import { FORMAT_PIPES, round2, today } from '../../core/format';
import { Packaging, Product, Purchase, Supplier } from '../../core/models';
import { Notify } from '../../core/notify';
import { ProductPicker } from '../../shared/product-picker';

interface Line {
  productId: string;
  name: string;
  packagings: Packaging[];
  productUnitId: string;
  quantity: number;
  unitCost: number;
}

@Component({
  selector: 'fg-purchase-form',
  imports: [FormsModule, RouterLink, ProductPicker, ...FORMAT_PIPES],
  template: `
    <div class="page-head">
      <h1>{{ id() ? 'Modifier le brouillon' : 'Nouvel achat' }}</h1>
      <a class="btn ghost" [routerLink]="id() ? ['/achats', id()] : '/achats'">‹ Retour</a>
    </div>

    <div class="card form-grid">
      <label>Fournisseur *
        <select [(ngModel)]="supplierId" required>
          <option [ngValue]="null" disabled>Choisir…</option>
          @for (s of suppliers(); track s.id) { <option [ngValue]="s.id">{{ s.name }}</option> }
        </select>
        @if (!suppliers().length) { <a routerLink="/fournisseurs" class="small-text">Créer un fournisseur</a> }
      </label>
      <label>Date <input type="date" [(ngModel)]="date" /></label>
      <label class="full">Notes <input [(ngModel)]="notes" /></label>
    </div>

    <div class="card">
      <fg-product-picker (picked)="add($event)" />
      <div class="table-wrap">
        <table class="table">
          <thead><tr><th>Produit</th><th>Conditionnement</th><th>Quantité</th><th>Coût unitaire</th><th class="num">Total</th><th></th></tr></thead>
          <tbody>
            @for (l of lines(); track $index; let i = $index) {
              <tr>
                <td>{{ l.name }}</td>
                <td>
                  <select [ngModel]="l.productUnitId" (ngModelChange)="setUnit(i, $event)" aria-label="Conditionnement">
                    @for (p of l.packagings; track p.id) { @if (p.active) { <option [value]="p.id">{{ p.unitSymbol }}{{ p.baseUnit ? '' : ' de ' + (p.conversionFactor | qty) }}</option> } }
                  </select>
                </td>
                <td><input type="number" class="narrow" inputmode="decimal" min="0" step="any" [ngModel]="l.quantity" (ngModelChange)="patch(i, { quantity: +$event })" aria-label="Quantité" /></td>
                <td><input type="number" class="narrow" inputmode="decimal" min="0" step="any" [ngModel]="l.unitCost" (ngModelChange)="patch(i, { unitCost: +$event })" aria-label="Coût" /></td>
                <td class="num">{{ lineTotal(l) | fcfa }}</td>
                <td><button type="button" class="btn small danger-btn" (click)="remove(i)" aria-label="Retirer">✕</button></td>
              </tr>
            } @empty {
              <tr><td colspan="6" class="empty">Ajoutez les produits commandés.</td></tr>
            }
          </tbody>
          <tfoot>
            <tr><td colspan="4">Sous-total</td><td class="num">{{ subtotal() | fcfa }}</td><td></td></tr>
            <tr><td colspan="4">Remise obtenue</td><td class="num"><input type="number" class="narrow" min="0" step="any" [(ngModel)]="discount" aria-label="Remise" /></td><td></td></tr>
            <tr class="grand"><td colspan="4">Total</td><td class="num">{{ subtotal() - (discount || 0) | fcfa }}</td><td></td></tr>
          </tfoot>
        </table>
      </div>
    </div>

    <div class="actions-row">
      <button type="button" class="btn" [disabled]="!valid() || busy()" (click)="save(false)">Enregistrer le brouillon</button>
      <button type="button" class="btn primary" [disabled]="!valid() || busy()" (click)="save(true)">Enregistrer et confirmer la commande</button>
    </div>
  `,
})
export class PurchaseFormPage implements OnInit {
  readonly id = input<string>();
  private readonly api = inject(Api);
  private readonly notify = inject(Notify);
  private readonly router = inject(Router);

  readonly suppliers = signal<Supplier[]>([]);
  readonly lines = signal<Line[]>([]);
  readonly busy = signal(false);
  supplierId: string | null = null;
  date = today();
  notes = '';
  discount = 0;

  readonly subtotal = computed(() => round2(this.lines().reduce((a, l) => a + this.lineTotal(l), 0)));
  readonly valid = computed(() => this.lines().length > 0 && this.lines().every((l) => l.quantity > 0));

  constructor() {
    this.api.get<Supplier[]>('/suppliers').subscribe({ next: (s) => this.suppliers.set(s.filter((x) => x.active)), error: (e) => this.notify.error(e) });
  }

  ngOnInit(): void {
    const id = this.id();
    if (!id) return;
    this.api.get<Purchase>('/purchases/' + id).subscribe({
      next: (p) => {
        this.supplierId = p.supplierId;
        this.date = p.purchaseDate.slice(0, 10);
        this.notes = p.notes ?? '';
        this.discount = p.discountAmount;
        // les conditionnements de chaque produit sont relus pour pouvoir en changer
        const ids = [...new Set(p.lines.map((l) => l.productId))];
        const packs = new Map<string, Packaging[]>();
        let pending = ids.length;
        const finish = () =>
          this.lines.set(
            p.lines.map((l) => ({
              productId: l.productId, name: l.productName, packagings: packs.get(l.productId) ?? [],
              productUnitId: l.productUnitId, quantity: l.quantity, unitCost: l.unitCost,
            })),
          );
        if (!pending) finish();
        ids.forEach((pid) =>
          this.api.get<Product>('/products/' + pid).subscribe({
            next: (prod) => packs.set(pid, prod.packagings),
            complete: () => --pending === 0 && finish(),
            error: () => --pending === 0 && finish(),
          }),
        );
      },
      error: (e) => this.notify.error(e),
    });
  }

  add(p: Product): void {
    const active = p.packagings.filter((x) => x.active);
    // par defaut le plus grand conditionnement (on achete souvent au sac ou au carton)
    const pk = [...active].sort((a, b) => b.conversionFactor - a.conversionFactor)[0];
    if (!pk) return;
    this.lines.update((l) => [...l, { productId: p.id, name: p.name, packagings: p.packagings, productUnitId: pk.id, quantity: 1, unitCost: pk.purchasePrice }]);
  }

  lineTotal(l: Line): number {
    return round2((Number(l.quantity) || 0) * (Number(l.unitCost) || 0));
  }

  patch(i: number, c: Partial<Line>): void {
    this.lines.update((list) => list.map((l, j) => (j === i ? { ...l, ...c } : l)));
  }

  setUnit(i: number, unitId: string): void {
    const pk = this.lines()[i].packagings.find((p) => p.id === unitId);
    if (pk) this.patch(i, { productUnitId: unitId, unitCost: pk.purchasePrice });
  }

  remove(i: number): void {
    this.lines.update((l) => l.filter((_, j) => j !== i));
  }

  save(confirmAfter: boolean): void {
    if (!this.supplierId) {
      this.notify.error('Choisissez le fournisseur.');
      return;
    }
    const body = {
      supplierId: this.supplierId,
      purchaseDate: this.date ? new Date(this.date + 'T12:00:00').toISOString() : null,
      discountAmount: Number(this.discount) || 0,
      notes: this.notes || null,
      lines: this.lines().map((l) => ({ productUnitId: l.productUnitId, quantity: l.quantity, unitCost: l.unitCost })),
    };
    const id = this.id();
    this.busy.set(true);
    (id ? this.api.put<Purchase>('/purchases/' + id, body) : this.api.post<Purchase>('/purchases', body)).subscribe({
      next: (p) => {
        if (!confirmAfter) {
          this.busy.set(false);
          this.notify.ok('Brouillon enregistré.');
          this.router.navigate(['/achats', p.id]);
          return;
        }
        this.api.post<Purchase>(`/purchases/${p.id}/confirm`).subscribe({
          next: (c) => {
            this.busy.set(false);
            this.notify.ok(`Commande ${c.number} confirmée.`);
            this.router.navigate(['/achats', c.id]);
          },
          error: (e) => {
            this.busy.set(false);
            this.notify.error(e);
            this.router.navigate(['/achats', p.id]);
          },
        });
      },
      error: (e) => {
        this.busy.set(false);
        this.notify.error(e);
      },
    });
  }
}
