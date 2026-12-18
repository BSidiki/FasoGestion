import { Component, inject, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { RouterLink } from '@angular/router';
import { Subject, debounceTime } from 'rxjs';
import { Api } from '../../core/api';
import { Auth } from '../../core/auth';
import { FORMAT_PIPES } from '../../core/format';
import { Category, Page, ProductSummary } from '../../core/models';
import { Notify } from '../../core/notify';
import { RefData, nameOf } from '../../core/refdata';
import { Pager } from '../../shared/pager';

@Component({
  selector: 'fg-products-list',
  imports: [FormsModule, RouterLink, Pager, ...FORMAT_PIPES],
  template: `
    <div class="page-head">
      <h1>Produits</h1>
      @if (auth.has('PRODUCT_MANAGE')) {
        <div class="actions-row">
          <a routerLink="/produits/importer" class="btn">Importer un fichier</a>
          <a routerLink="/produits/nouveau" class="btn primary">Nouveau produit</a>
        </div>
      }
    </div>
    <div class="filters card">
      <input type="search" placeholder="Nom, référence ou code-barres" [(ngModel)]="q" (ngModelChange)="search$.next()" aria-label="Rechercher" />
      <label>Afficher
        <select [(ngModel)]="active" (change)="load(0)">
          <option value="true">Actifs</option>
          <option value="false">Désactivés</option>
          <option value="">Tous</option>
        </select>
      </label>
    </div>
    @if (page(); as p) {
      <div class="table-wrap card">
        <table class="table">
          <thead><tr><th>Produit</th><th class="hide-sm">Référence</th><th class="hide-sm">Catégorie</th><th class="num">Prix de vente</th><th class="num">Stock</th></tr></thead>
          <tbody>
            @for (x of p.items; track x.id) {
              <tr class="clickable" [routerLink]="['/produits', x.id]" [class.inactive]="!x.active">
                <td><a [routerLink]="['/produits', x.id]">{{ x.name }}</a></td>
                <td class="hide-sm">{{ x.reference }}</td>
                <td class="hide-sm">{{ catName(x.categoryId) }}</td>
                <td class="num">{{ x.sellingPrice | fcfa }} / {{ x.baseUnitSymbol }}</td>
                <td class="num" [class.danger]="x.quantityOnHand <= x.minimumStock && x.minimumStock > 0">{{ x.quantityOnHand | qty }} {{ x.baseUnitSymbol }}</td>
              </tr>
            } @empty {
              <tr><td colspan="5" class="empty">Aucun produit.
                @if (auth.has('PRODUCT_MANAGE') && !q && active !== 'false') {
                  <a routerLink="/produits/importer">Importer votre liste de produits depuis Excel</a>
                }
              </td></tr>
            }
          </tbody>
        </table>
      </div>
      <fg-pager [page]="p.page" [size]="p.size" [total]="p.total" (go)="load($event)" />
    }
  `,
})
export class ProductsListPage {
  readonly auth = inject(Auth);
  private readonly api = inject(Api);
  private readonly notify = inject(Notify);
  readonly page = signal<Page<ProductSummary> | null>(null);
  readonly categories = signal<Category[]>([]);
  readonly search$ = new Subject<void>();
  q = '';
  active = 'true';

  constructor() {
    inject(RefData).categories().subscribe({ next: (c) => this.categories.set(c), error: () => undefined });
    this.search$.pipe(debounceTime(300)).subscribe(() => this.load(0));
    this.load(0);
  }

  load(n: number): void {
    this.api.get<Page<ProductSummary>>('/products', { q: this.q.trim(), active: this.active, page: n }).subscribe({
      next: (p) => this.page.set(p),
      error: (e) => this.notify.error(e),
    });
  }

  catName(id: string | null): string {
    return nameOf(this.categories(), id);
  }
}
