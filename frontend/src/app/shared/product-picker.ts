import { Component, ElementRef, inject, input, output, signal, viewChild } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { Subject, debounceTime, switchMap, of, catchError } from 'rxjs';
import { Api } from '../core/api';
import { FcfaPipe, QtyPipe } from '../core/format';
import { Page, Product, ProductSummary } from '../core/models';
import { Notify } from '../core/notify';

/**
 * Recherche d'un produit par nom, référence ou code-barres (douchette : le code suivi de Entrée).
 * Émet la fiche complète (avec ses conditionnements).
 */
@Component({
  selector: 'fg-product-picker',
  imports: [FormsModule, FcfaPipe, QtyPipe],
  template: `
    <div class="picker">
      <input #box type="search" [placeholder]="placeholder()" [(ngModel)]="text" (ngModelChange)="search$.next($event)"
             (keydown.enter)="$event.preventDefault(); enter()" (keydown.escape)="close()" autocomplete="off"
             [attr.aria-label]="placeholder()" />
      @if (results().length) {
        <ul class="picker-list" role="listbox">
          @for (p of results(); track p.id) {
            <li role="option" (click)="pick(p.id)" (keydown.enter)="pick(p.id)" tabindex="0">
              <strong>{{ p.name }}</strong>
              <span class="muted">@if (p.reference) { {{ p.reference }} · }{{ p.sellingPrice | fcfa }} / {{ p.baseUnitSymbol }} · stock {{ p.quantityOnHand | qty }}</span>
            </li>
          }
        </ul>
      } @else if (empty()) {
        <ul class="picker-list"><li class="muted">Aucun produit trouvé</li></ul>
      }
    </div>
  `,
})
export class ProductPicker {
  private readonly api = inject(Api);
  private readonly notify = inject(Notify);
  readonly placeholder = input('Rechercher un produit (nom, référence, code-barres)');
  readonly picked = output<Product>();
  readonly box = viewChild<ElementRef<HTMLInputElement>>('box');

  text = '';
  readonly results = signal<ProductSummary[]>([]);
  readonly empty = signal(false);
  readonly search$ = new Subject<string>();

  constructor() {
    this.search$
      .pipe(
        debounceTime(250),
        switchMap((q) =>
          q.trim().length < 2
            ? of(null)
            : this.api.get<Page<ProductSummary>>('/products', { q: q.trim(), active: true, size: 8 }).pipe(catchError(() => of(null))),
        ),
      )
      .subscribe((page) => {
        this.results.set(page?.items ?? []);
        this.empty.set(!!page && page.items.length === 0);
      });
  }

  enter(): void {
    const code = this.text.trim();
    if (!code) return;
    // code-barres exact d'abord, sinon le seul resultat de la recherche
    this.api.get<Product>('/products/barcode/' + encodeURIComponent(code)).subscribe({
      next: (p) => this.emit(p),
      error: () => {
        const list = this.results();
        if (list.length === 1) this.pick(list[0].id);
        else if (list.length === 0) this.notify.error(`Aucun produit pour « ${code} »`);
      },
    });
  }

  pick(id: string): void {
    this.api.get<Product>('/products/' + id).subscribe({
      next: (p) => this.emit(p),
      error: (e) => this.notify.error(e),
    });
  }

  close(): void {
    this.results.set([]);
    this.empty.set(false);
  }

  focus(): void {
    this.box()?.nativeElement.focus();
  }

  private emit(p: Product): void {
    if (!p.active) {
      this.notify.error(`« ${p.name} » est désactivé.`);
      return;
    }
    this.text = '';
    this.search$.next(''); // annule une recherche encore en attente
    this.close();
    this.picked.emit(p);
    this.focus();
  }
}
