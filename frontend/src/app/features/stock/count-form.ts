import { Component, OnInit, computed, inject, input, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { Router, RouterLink } from '@angular/router';
import { Api } from '../../core/api';
import { Auth } from '../../core/auth';
import { FORMAT_PIPES, fcfa } from '../../core/format';
import { InventoryCount, Page, Product, StockBalance, StockLocation } from '../../core/models';
import { Notify } from '../../core/notify';
import { RefData } from '../../core/refdata';
import { ProductPicker } from '../../shared/product-picker';

interface Line {
  productId: string;
  name: string;
  unit: string;
  theoretical: number;
  counted: number | null;
  difference?: number;
  differenceValue?: number | null;
}

@Component({
  selector: 'fg-count-form',
  imports: [FormsModule, RouterLink, ProductPicker, ...FORMAT_PIPES],
  template: `
    <div class="page-head">
      <h1>
        {{ doc() ? 'Inventaire ' + (doc()!.number || '(brouillon)') : 'Nouvel inventaire' }}
        @if (doc(); as d) { <span class="badge" [class]="'s-' + d.status">{{ d.status | label }}</span> }
      </h1>
      <div class="actions-row no-print">
        <a class="btn ghost" routerLink="/inventaires">‹ Inventaires</a>
        <button type="button" class="btn" (click)="print()">Imprimer la feuille</button>
      </div>
    </div>

    @if (editable()) {
      <div class="card form-grid no-print">
        <label>Dépôt compté
          <select [(ngModel)]="depot" [disabled]="!!doc()">
            @for (d of depots(); track d.id) { <option [value]="d.id">{{ d.name }}</option> }
          </select>
        </label>
        <div class="actions-row">
          <button type="button" class="btn" (click)="loadAll()">Charger tous les produits du dépôt</button>
        </div>
        <div class="full"><fg-product-picker placeholder="Ajouter un produit compté…" (picked)="add($event)" /></div>
        <p class="full muted small-text">Saisissez la quantité réellement comptée, en unité de base. À la validation, l'écart est recalculé sur le stock du moment et le stock est corrigé.</p>
      </div>
    } @else if (doc(); as d) {
      <div class="kv card">
        <div><span>Dépôt</span><strong>{{ d.stockLocationName }}</strong></div>
        <div><span>Date</span><strong>{{ d.validatedAt ?? d.countedAt | dt }}</strong></div>
        @if (d.totalDifferenceValue !== null) { <div><span>Écart en valeur</span><strong [class.danger]="d.totalDifferenceValue < 0">{{ d.totalDifferenceValue | fcfa }}</strong></div> }
      </div>
    }

    <div class="card print-area">
      <div class="table-wrap">
        <table class="table">
          <thead><tr><th>Produit</th><th class="num">Théorique</th><th>Compté</th><th class="num">Écart</th>@if (!editable()) {<th class="num">Valeur</th>}</tr></thead>
          <tbody>
            @for (l of lines(); track l.productId; let i = $index) {
              <tr>
                <td>{{ l.name }}</td>
                <td class="num">{{ l.theoretical | qty }} {{ l.unit }}</td>
                <td>
                  @if (editable()) {
                    <input type="number" class="narrow" inputmode="decimal" min="0" step="any" [ngModel]="l.counted" (ngModelChange)="setCount(i, $event)" aria-label="Quantité comptée" />
                  } @else { {{ l.counted | qty }} }
                </td>
                <td class="num" [class.danger]="diff(l) < 0" [class.ok]="diff(l) > 0">{{ l.counted === null ? '' : (diff(l) | qty) }}</td>
                @if (!editable()) { <td class="num">{{ l.differenceValue | fcfa }}</td> }
              </tr>
            } @empty {
              <tr><td colspan="5" class="empty">Chargez les produits du dépôt ou ajoutez-les un par un.</td></tr>
            }
          </tbody>
        </table>
      </div>
    </div>

    @if (editable() && auth.has('INVENTORY_MANAGE')) {
      <div class="actions-row">
        <span class="muted">{{ countedCount() }} / {{ lines().length }} produits comptés</span>
        <button type="button" class="btn" [disabled]="!valid() || busy()" (click)="save(false)">Enregistrer le brouillon</button>
        <button type="button" class="btn primary" [disabled]="!valid() || busy()" (click)="save(true)">Valider et corriger le stock</button>
        @if (doc()) { <button type="button" class="btn danger-btn" (click)="cancel()">Annuler</button> }
      </div>
    }
  `,
})
export class CountFormPage implements OnInit {
  readonly id = input.required<string>();
  readonly auth = inject(Auth);
  private readonly api = inject(Api);
  private readonly notify = inject(Notify);
  private readonly router = inject(Router);

  readonly depots = signal<StockLocation[]>([]);
  readonly doc = signal<InventoryCount | null>(null);
  readonly lines = signal<Line[]>([]);
  readonly busy = signal(false);
  depot = '';
  readonly editable = computed(() => !this.doc() || this.doc()!.status === 'DRAFT');
  readonly countedCount = computed(() => this.lines().filter((l) => l.counted !== null).length);
  readonly valid = computed(() => this.countedCount() > 0);

  constructor() {
    inject(RefData).stockLocations().subscribe((d) => {
      this.depots.set(d.filter((x) => x.active));
      if (!this.depot) this.depot = this.depots()[0]?.id ?? '';
    });
  }

  ngOnInit(): void {
    if (this.id() !== 'nouveau') {
      this.api.get<InventoryCount>('/inventory-counts/' + this.id()).subscribe({ next: (c) => this.show(c), error: (e) => this.notify.error(e) });
    }
  }

  private show(c: InventoryCount): void {
    this.doc.set(c);
    this.depot = c.stockLocationId;
    this.lines.set(
      c.lines.map((l) => ({
        productId: l.productId, name: l.productName, unit: l.baseUnitSymbol, theoretical: l.theoreticalQuantity,
        counted: l.countedQuantity, difference: l.differenceQuantity, differenceValue: l.differenceValue,
      })),
    );
  }

  diff(l: Line): number {
    return l.counted === null ? 0 : Math.round((l.counted - l.theoretical) * 1000) / 1000;
  }

  /** Tous les produits en stock dans le dépôt, avec leur quantité théorique. */
  loadAll(): void {
    const fetch = (page: number, acc: StockBalance[]) =>
      this.api.get<Page<StockBalance>>('/stock', { stockLocationId: this.depot, page, size: 200 }).subscribe({
        next: (p) => {
          const all = [...acc, ...p.items];
          if ((page + 1) * p.size < p.total) fetch(page + 1, all);
          else {
            const known = new Set(this.lines().map((l) => l.productId));
            const added = all
              .filter((b) => !known.has(b.productId))
              .map((b) => ({ productId: b.productId, name: b.productName, unit: b.baseUnitSymbol, theoretical: b.quantityOnHand, counted: null }));
            this.lines.update((l) => [...l, ...added].sort((a, b) => a.name.localeCompare(b.name)));
            this.notify.info(`${added.length} produit(s) ajouté(s).`);
          }
        },
        error: (e) => this.notify.error(e),
      });
    fetch(0, []);
  }

  add(p: Product): void {
    if (this.lines().some((l) => l.productId === p.id)) {
      this.notify.info(`${p.name} est déjà dans la liste.`);
      return;
    }
    this.api.get<Page<StockBalance>>('/stock', { stockLocationId: this.depot, productId: p.id, size: 1 }).subscribe({
      next: (b) =>
        this.lines.update((l) => [
          { productId: p.id, name: p.name, unit: p.packagings.find((x) => x.baseUnit)?.unitSymbol ?? '', theoretical: b.items[0]?.quantityOnHand ?? 0, counted: null },
          ...l,
        ]),
      error: (e) => this.notify.error(e),
    });
  }

  setCount(i: number, v: number | string | null): void {
    const counted = v === null || v === '' ? null : Number(v);
    this.lines.update((list) => list.map((l, j) => (j === i ? { ...l, counted } : l)));
  }

  save(validate: boolean): void {
    const counted = this.lines().filter((l) => l.counted !== null);
    if (validate && counted.length < this.lines().length &&
        !confirm(`${this.lines().length - counted.length} produit(s) non comptés seront ignorés. Continuer ?`)) return;
    const body = { stockLocationId: this.depot, lines: counted.map((l) => ({ productId: l.productId, countedQuantity: l.counted })), validate };
    const d = this.doc();
    this.busy.set(true);
    (d ? this.api.put<InventoryCount>('/inventory-counts/' + d.id, body) : this.api.post<InventoryCount>('/inventory-counts', body)).subscribe({
      next: (c) => {
        this.busy.set(false);
        this.notify.ok(c.status === 'VALIDATED' ? `Inventaire validé. Écart : ${fcfa(c.totalDifferenceValue)}.` : 'Brouillon enregistré.');
        this.show(c);
        this.router.navigate(['/inventaires', c.id], { replaceUrl: true });
      },
      error: (e) => {
        this.busy.set(false);
        this.notify.error(e);
      },
    });
  }

  cancel(): void {
    if (!confirm('Annuler ce brouillon ?')) return;
    this.api.post<InventoryCount>(`/inventory-counts/${this.doc()!.id}/cancel`).subscribe({ next: (c) => this.show(c), error: (e) => this.notify.error(e) });
  }

  print(): void {
    window.print();
  }
}
