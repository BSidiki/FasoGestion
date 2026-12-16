import { Component, OnInit, computed, inject, input, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { Router, RouterLink } from '@angular/router';
import { Api } from '../../core/api';
import { Auth } from '../../core/auth';
import { FORMAT_PIPES } from '../../core/format';
import { Product, StockLocation, Transfer } from '../../core/models';
import { Notify } from '../../core/notify';
import { RefData } from '../../core/refdata';
import { ProductPicker } from '../../shared/product-picker';

interface Line {
  productId: string;
  name: string;
  unit: string;
  quantity: number;
}

@Component({
  selector: 'fg-transfer-form',
  imports: [FormsModule, RouterLink, ProductPicker, ...FORMAT_PIPES],
  template: `
    <div class="page-head">
      <h1>
        {{ doc() ? 'Transfert ' + (doc()!.number || '(brouillon)') : 'Nouveau transfert' }}
        @if (doc(); as d) { <span class="badge" [class]="'s-' + d.status">{{ d.status | label }}</span> }
      </h1>
      <a class="btn ghost" routerLink="/transferts">‹ Transferts</a>
    </div>

    @if (depots().length < 2 && editable()) {
      <div class="banner warn">Un transfert demande au moins deux dépôts actifs (par exemple le rayon et le magasin). Votre entreprise n'en a qu'un.</div>
    }
    <div class="card form-grid">
      <label>Depuis le dépôt
        <select [(ngModel)]="source" [disabled]="!editable()">
          @for (d of depots(); track d.id) { <option [value]="d.id">{{ d.name }}</option> }
        </select>
      </label>
      <label>Vers le dépôt
        <select [(ngModel)]="destination" [disabled]="!editable()">
          @for (d of depots(); track d.id) { <option [value]="d.id">{{ d.name }}</option> }
        </select>
      </label>
    </div>

    <div class="card">
      @if (editable()) { <fg-product-picker (picked)="add($event)" /> }
      <div class="table-wrap">
        <table class="table">
          <thead><tr><th>Produit</th><th>Quantité (unité de base)</th>@if (editable()) {<th></th>}</tr></thead>
          <tbody>
            @for (l of lines(); track l.productId; let i = $index) {
              <tr>
                <td>{{ l.name }}</td>
                <td>
                  @if (editable()) {
                    <input type="number" class="narrow" inputmode="decimal" min="0" step="any" [ngModel]="l.quantity" (ngModelChange)="setQty(i, $event)" aria-label="Quantité" /> {{ l.unit }}
                  } @else { {{ l.quantity | qty }} {{ l.unit }} }
                </td>
                @if (editable()) { <td><button type="button" class="btn small danger-btn" (click)="remove(i)" aria-label="Retirer">✕</button></td> }
              </tr>
            } @empty {
              <tr><td colspan="3" class="empty">Ajoutez les produits à déplacer.</td></tr>
            }
          </tbody>
        </table>
      </div>
    </div>

    @if (editable() && auth.has('STOCK_TRANSFER')) {
      <div class="actions-row">
        <button type="button" class="btn" [disabled]="!valid() || busy()" (click)="save(false)">Enregistrer le brouillon</button>
        <button type="button" class="btn primary" [disabled]="!valid() || busy()" (click)="save(true)">Valider le transfert</button>
        @if (doc()) { <button type="button" class="btn danger-btn" (click)="cancel()">Annuler</button> }
      </div>
    }
  `,
})
export class TransferFormPage implements OnInit {
  readonly id = input.required<string>();
  readonly auth = inject(Auth);
  private readonly api = inject(Api);
  private readonly notify = inject(Notify);
  private readonly router = inject(Router);

  readonly depots = signal<StockLocation[]>([]);
  readonly doc = signal<Transfer | null>(null);
  readonly lines = signal<Line[]>([]);
  readonly busy = signal(false);
  source = '';
  destination = '';
  readonly editable = computed(() => !this.doc() || this.doc()!.status === 'DRAFT');
  readonly valid = computed(() => this.lines().length > 0 && this.lines().every((l) => l.quantity > 0));

  constructor() {
    inject(RefData).stockLocations().subscribe((d) => {
      const active = d.filter((x) => x.active);
      this.depots.set(active);
      if (!this.source) this.source = active[0]?.id ?? '';
      if (!this.destination) this.destination = active[1]?.id ?? '';
    });
  }

  ngOnInit(): void {
    if (this.id() !== 'nouveau') this.load(this.id());
  }

  load(id: string): void {
    this.api.get<Transfer>('/stock-transfers/' + id).subscribe({
      next: (t) => this.show(t),
      error: (e) => this.notify.error(e),
    });
  }

  private show(t: Transfer): void {
    this.doc.set(t);
    this.source = t.sourceStockLocationId;
    this.destination = t.destinationStockLocationId;
    this.lines.set(t.lines.map((l) => ({ productId: l.productId, name: l.productName, unit: l.baseUnitSymbol, quantity: l.quantity })));
  }

  add(p: Product): void {
    if (this.lines().some((l) => l.productId === p.id)) return;
    const unit = p.packagings.find((x) => x.baseUnit)?.unitSymbol ?? '';
    this.lines.update((l) => [...l, { productId: p.id, name: p.name, unit, quantity: 1 }]);
  }

  setQty(i: number, v: number): void {
    this.lines.update((list) => list.map((l, j) => (j === i ? { ...l, quantity: Number(v) || 0 } : l)));
  }

  remove(i: number): void {
    this.lines.update((l) => l.filter((_, j) => j !== i));
  }

  save(validate: boolean): void {
    if (!this.source || !this.destination || this.source === this.destination) {
      this.notify.error('Le dépôt de départ et celui d’arrivée doivent être différents.');
      return;
    }
    const body = {
      sourceStockLocationId: this.source,
      destinationStockLocationId: this.destination,
      lines: this.lines().map((l) => ({ productId: l.productId, quantity: l.quantity })),
      validate,
    };
    const d = this.doc();
    this.busy.set(true);
    const req = d ? this.api.put<Transfer>('/stock-transfers/' + d.id, body) : this.api.post<Transfer>('/stock-transfers', body);
    req.subscribe({
      next: (t) => this.saved(t),
      error: (e) => this.failed(e),
    });
  }

  cancel(): void {
    if (!confirm('Annuler ce brouillon ?')) return;
    this.api.post<Transfer>(`/stock-transfers/${this.doc()!.id}/cancel`).subscribe({
      next: (t) => this.show(t),
      error: (e) => this.notify.error(e),
    });
  }

  private saved(t: Transfer): void {
    this.busy.set(false);
    this.notify.ok(t.status === 'VALIDATED' ? `Transfert ${t.number} validé.` : 'Brouillon enregistré.');
    this.show(t);
    this.router.navigate(['/transferts', t.id], { replaceUrl: true });
  }

  private failed(e: unknown): void {
    this.busy.set(false);
    this.notify.error(e);
  }
}
