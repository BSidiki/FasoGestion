import { Component, OnInit, inject, input, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { Router, RouterLink } from '@angular/router';
import { Api } from '../../core/api';
import { Auth } from '../../core/auth';
import { FORMAT_PIPES } from '../../core/format';
import { Category, PriceChange, Product, Unit } from '../../core/models';
import { Notify } from '../../core/notify';
import { RefData } from '../../core/refdata';

interface ProductForm {
  name: string;
  reference: string | null;
  barcode: string | null;
  description: string | null;
  categoryId: string | null;
  baseUnitId: string | null;
  minimumStock: number;
  trackStock: boolean;
  active: boolean;
  purchasePrice: number | null;
  sellingPrice: number | null;
}

interface NewPack {
  unitId: string | null;
  conversionFactor: number | null;
  purchasePrice: number | null;
  sellingPrice: number | null;
}

@Component({
  selector: 'fg-product-form',
  imports: [FormsModule, RouterLink, ...FORMAT_PIPES],
  template: `
    <div class="page-head">
      <h1>{{ product() ? product()!.name : 'Nouveau produit' }}</h1>
      <a class="btn ghost" routerLink="/produits">‹ Produits</a>
    </div>

    <form class="card form-grid" (ngSubmit)="save()" #pf="ngForm">
      <label class="full">Nom du produit * <input name="name" [(ngModel)]="f.name" required maxlength="180" [disabled]="!canEdit" placeholder="Ex. Riz parfumé 25 kg" /></label>
      <label>Référence <input name="ref" [(ngModel)]="f.reference" maxlength="60" [disabled]="!canEdit" /></label>
      <label>Code-barres <input name="barcode" [(ngModel)]="f.barcode" maxlength="80" [disabled]="!canEdit" inputmode="numeric" /></label>
      <label>Catégorie
        <select name="cat" [(ngModel)]="f.categoryId" [disabled]="!canEdit">
          <option [ngValue]="null">Sans catégorie</option>
          @for (c of categories(); track c.id) { <option [ngValue]="c.id">{{ c.name }}</option> }
        </select>
        @if (canEdit) { <button type="button" class="link-btn small-text" (click)="addCategory()">+ Nouvelle catégorie</button> }
      </label>
      <label>Unité de base (unité de vente au détail) *
        <select name="unit" [(ngModel)]="f.baseUnitId" required [disabled]="!!product() || !canEdit">
          @for (u of units(); track u.id) { <option [ngValue]="u.id">{{ u.name }} ({{ u.symbol }})</option> }
        </select>
      </label>
      @if (!product()) {
        <label>Prix d'achat (par unité de base) * <input name="pp" type="number" inputmode="decimal" min="0" step="any" [(ngModel)]="f.purchasePrice" required /></label>
        <label>Prix de vente (par unité de base) * <input name="sp" type="number" inputmode="decimal" min="0" step="any" [(ngModel)]="f.sellingPrice" required /></label>
      }
      <label>Stock minimum (alerte) <input name="min" type="number" inputmode="decimal" min="0" step="any" [(ngModel)]="f.minimumStock" [disabled]="!canEdit" /></label>
      <label class="check"><input type="checkbox" name="track" [(ngModel)]="f.trackStock" [disabled]="!canEdit" /> Suivre le stock</label>
      @if (product()) { <label class="check"><input type="checkbox" name="active" [(ngModel)]="f.active" [disabled]="!canEdit" /> Produit actif (vendable)</label> }
      <label class="full">Description <textarea name="desc" rows="2" [(ngModel)]="f.description" [disabled]="!canEdit"></textarea></label>

      @if (!product()) {
        <div class="full">
          <h3>Autres conditionnements (facultatif)</h3>
          <p class="muted small-text">Ex. un carton de 12 pièces, un sac de 25 kg : facteur = nombre d'unités de base dedans.</p>
          @for (pk of newPacks(); track $index; let i = $index) {
            <div class="inline-fields">
              <select [name]="'u' + i" [(ngModel)]="pk.unitId" aria-label="Unité">
                @for (u of units(); track u.id) { <option [ngValue]="u.id">{{ u.name }}</option> }
              </select>
              <input [name]="'k' + i" type="number" min="0" step="any" [(ngModel)]="pk.conversionFactor" placeholder="Facteur" aria-label="Facteur" />
              <input [name]="'a' + i" type="number" min="0" step="any" [(ngModel)]="pk.purchasePrice" placeholder="Prix d'achat" aria-label="Prix d'achat" />
              <input [name]="'v' + i" type="number" min="0" step="any" [(ngModel)]="pk.sellingPrice" placeholder="Prix de vente" aria-label="Prix de vente" />
              <button type="button" class="btn small ghost" (click)="removeNewPack(i)" aria-label="Retirer">✕</button>
            </div>
          }
          <button type="button" class="btn small" (click)="addNewPack()">+ Ajouter un conditionnement</button>
        </div>
      }

      @if (canEdit) {
        <div class="full actions-row">
          <button type="submit" class="btn primary" [disabled]="pf.invalid || busy()">Enregistrer</button>
        </div>
      }
    </form>

    @if (product(); as p) {
      <div class="card">
        <h3>Prix et conditionnements</h3>
        <p class="muted small-text">Stock total : {{ p.quantityOnHand | qty }} {{ baseSymbol(p) }}. Chaque changement de prix est historisé.</p>
        <div class="table-wrap">
          <table class="table">
            <thead><tr><th>Conditionnement</th><th>Prix d'achat</th><th>Prix de vente</th><th>Actif</th><th></th></tr></thead>
            <tbody>
              @for (pk of p.packagings; track pk.id) {
                <tr>
                  <td>{{ pk.unitSymbol }}{{ pk.baseUnit ? ' (unité de base)' : ' de ' + (pk.conversionFactor | qty) + ' ' + baseSymbol(p) }}</td>
                  <td><input type="number" class="narrow" min="0" step="any" [(ngModel)]="pk.purchasePrice" [disabled]="!canEdit" aria-label="Prix d'achat" /></td>
                  <td><input type="number" class="narrow" min="0" step="any" [(ngModel)]="pk.sellingPrice" [disabled]="!canEdit" aria-label="Prix de vente" /></td>
                  <td><input type="checkbox" [(ngModel)]="pk.active" [disabled]="!canEdit || pk.baseUnit" aria-label="Actif" /></td>
                  <td class="num">
                    @if (canEdit) { <button type="button" class="btn small" (click)="savePack(pk.id)">Enregistrer</button> }
                    <button type="button" class="btn small ghost" (click)="history(pk.id)">Historique</button>
                  </td>
                </tr>
                @if (historyFor() === pk.id) {
                  <tr><td colspan="5">
                    <ul class="plain small-text">
                      @for (h of prices(); track $index) { <li>{{ h.effectiveAt | dt }} : achat {{ h.purchasePrice | fcfa }}, vente {{ h.sellingPrice | fcfa }}</li> }
                      @empty { <li class="muted">Pas d'historique.</li> }
                    </ul>
                  </td></tr>
                }
              }
            </tbody>
          </table>
        </div>
        @if (canEdit) {
          <h4>Ajouter un conditionnement</h4>
          <div class="inline-fields">
            <select [(ngModel)]="extra.unitId" aria-label="Unité">
              @for (u of units(); track u.id) { <option [ngValue]="u.id">{{ u.name }}</option> }
            </select>
            <input type="number" min="0" step="any" [(ngModel)]="extra.conversionFactor" placeholder="Facteur" aria-label="Facteur" />
            <input type="number" min="0" step="any" [(ngModel)]="extra.purchasePrice" placeholder="Prix d'achat" aria-label="Prix d'achat" />
            <input type="number" min="0" step="any" [(ngModel)]="extra.sellingPrice" placeholder="Prix de vente" aria-label="Prix de vente" />
            <button type="button" class="btn" (click)="addPack()">Ajouter</button>
          </div>
        }
      </div>
    }
  `,
})
export class ProductFormPage implements OnInit {
  readonly id = input<string>();
  readonly auth = inject(Auth);
  private readonly api = inject(Api);
  private readonly notify = inject(Notify);
  private readonly router = inject(Router);
  private readonly refData = inject(RefData);

  readonly product = signal<Product | null>(null);
  readonly units = signal<Unit[]>([]);
  readonly categories = signal<Category[]>([]);
  readonly newPacks = signal<NewPack[]>([]);
  readonly busy = signal(false);
  readonly historyFor = signal<string | null>(null);
  readonly prices = signal<PriceChange[]>([]);
  readonly canEdit = this.auth.has('PRODUCT_MANAGE');

  f: ProductForm = {
    name: '', reference: null, barcode: null, description: null, categoryId: null, baseUnitId: null,
    minimumStock: 0, trackStock: true, active: true, purchasePrice: null, sellingPrice: null,
  };
  extra: NewPack = { unitId: null, conversionFactor: null, purchasePrice: null, sellingPrice: null };

  constructor() {
    this.refData.units().subscribe((u) => {
      this.units.set(u);
      if (!this.f.baseUnitId) this.f.baseUnitId = u.find((x) => x.code === 'UNIT')?.id ?? u[0]?.id ?? null;
    });
    this.loadCategories();
  }

  ngOnInit(): void {
    if (this.id()) this.load();
  }

  load(): void {
    this.api.get<Product>('/products/' + this.id()).subscribe({
      next: (p) => {
        this.product.set(p);
        this.f = { ...this.f, ...p, purchasePrice: null, sellingPrice: null };
      },
      error: (e) => this.notify.error(e),
    });
  }

  loadCategories(): void {
    this.refData.categories().subscribe({ next: (c) => this.categories.set(c.filter((x) => x.active)), error: () => undefined });
  }

  baseSymbol(p: Product): string {
    return p.packagings.find((x) => x.baseUnit)?.unitSymbol ?? '';
  }

  addCategory(): void {
    const name = prompt('Nom de la nouvelle catégorie :');
    if (!name?.trim()) return;
    this.api.post<Category>('/categories', { name: name.trim() }).subscribe({
      next: (c) => {
        this.refData.invalidate('/categories');
        this.loadCategories();
        this.f.categoryId = c.id;
      },
      error: (e) => this.notify.error(e),
    });
  }

  addNewPack(): void {
    this.newPacks.update((l) => [...l, { unitId: this.units().find((u) => u.code === 'BOX')?.id ?? null, conversionFactor: null, purchasePrice: null, sellingPrice: null }]);
  }

  removeNewPack(i: number): void {
    this.newPacks.update((l) => l.filter((_, j) => j !== i));
  }

  save(): void {
    const f = this.f;
    const p = this.product();
    this.busy.set(true);
    const done = (saved: Product, msg: string) => {
      this.busy.set(false);
      this.notify.ok(msg);
      if (!p) this.router.navigate(['/produits', saved.id]);
      else this.product.set(saved);
    };
    const fail = (e: unknown) => {
      this.busy.set(false);
      this.notify.error(e);
    };
    if (p) {
      this.api
        .put<Product>('/products/' + p.id, {
          name: f.name, reference: f.reference || null, barcode: f.barcode || null, description: f.description || null,
          categoryId: f.categoryId, minimumStock: Number(f.minimumStock) || 0, trackStock: f.trackStock, active: f.active,
        })
        .subscribe({ next: (s) => done(s, 'Produit enregistré.'), error: fail });
    } else {
      const packs = this.newPacks().filter((x) => x.unitId && x.conversionFactor);
      this.api
        .post<Product>('/products', {
          name: f.name, reference: f.reference || null, barcode: f.barcode || null, description: f.description || null,
          categoryId: f.categoryId, baseUnitId: f.baseUnitId, minimumStock: Number(f.minimumStock) || 0, trackStock: f.trackStock,
          purchasePrice: Number(f.purchasePrice) || 0, sellingPrice: Number(f.sellingPrice) || 0,
          packagings: packs.map((x) => ({ ...x, purchasePrice: Number(x.purchasePrice) || 0, sellingPrice: Number(x.sellingPrice) || 0 })),
        })
        .subscribe({ next: (s) => done(s, 'Produit créé.'), error: fail });
    }
  }

  savePack(packId: string): void {
    const p = this.product();
    const pk = p?.packagings.find((x) => x.id === packId);
    if (!p || !pk) return;
    this.api
      .put<Product>(`/products/${p.id}/packagings/${pk.id}`, { purchasePrice: Number(pk.purchasePrice) || 0, sellingPrice: Number(pk.sellingPrice) || 0, active: pk.active })
      .subscribe({
        next: () => {
          this.notify.ok('Prix enregistrés.');
          this.load();
        },
        error: (e) => this.notify.error(e),
      });
  }

  addPack(): void {
    const p = this.product();
    const x = this.extra;
    if (!p || !x.unitId || !x.conversionFactor) {
      this.notify.error("Choisissez l'unité et le facteur.");
      return;
    }
    this.api
      .post(`/products/${p.id}/packagings`, { ...x, purchasePrice: Number(x.purchasePrice) || 0, sellingPrice: Number(x.sellingPrice) || 0 })
      .subscribe({
        next: () => {
          this.extra = { unitId: null, conversionFactor: null, purchasePrice: null, sellingPrice: null };
          this.notify.ok('Conditionnement ajouté.');
          this.load();
        },
        error: (e) => this.notify.error(e),
      });
  }

  history(packId: string): void {
    if (this.historyFor() === packId) {
      this.historyFor.set(null);
      return;
    }
    this.api.get<PriceChange[]>(`/products/${this.product()!.id}/packagings/${packId}/prices`).subscribe({
      next: (h) => {
        this.prices.set(h);
        this.historyFor.set(packId);
      },
      error: (e) => this.notify.error(e),
    });
  }
}
