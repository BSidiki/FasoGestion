import { Component, inject, input, model, output, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { StockLocation, StoreLocation } from '../../core/models';
import { RefData } from '../../core/refdata';

/**
 * Filtres boutique / dépôt des rapports. Les listes viennent du serveur : un utilisateur limité à
 * certaines boutiques ne voit que les siennes (le serveur refuse les autres de toute façon).
 */
@Component({
  selector: 'fg-scope-filter',
  imports: [FormsModule],
  template: `
    @if (stores().length > 1) {
      <label>Boutique
        <select [ngModel]="storeLocationId()" (ngModelChange)="setStore($event)">
          <option [ngValue]="null">Toutes</option>
          @for (s of stores(); track s.id) { <option [ngValue]="s.id">{{ s.name }}</option> }
        </select>
      </label>
    }
    @if (withDepot() && depots().length > 1) {
      <label>Dépôt
        <select [ngModel]="stockLocationId()" (ngModelChange)="setDepot($event)">
          <option [ngValue]="null">Tous</option>
          @for (d of visibleDepots(); track d.id) { <option [ngValue]="d.id">{{ d.name }}</option> }
        </select>
      </label>
    }
  `,
  styles: [':host { display: contents; }'],
})
export class ScopeFilter {
  private readonly refData = inject(RefData);
  readonly withDepot = input(true);
  readonly storeLocationId = model<string | null>(null);
  readonly stockLocationId = model<string | null>(null);
  readonly changed = output<void>();

  readonly stores = signal<StoreLocation[]>([]);
  readonly depots = signal<StockLocation[]>([]);

  constructor() {
    this.refData.storeLocations().subscribe((s) => this.stores.set(s));
    this.refData.stockLocations().subscribe((d) => this.depots.set(d));
  }

  /** Dépôts des boutiques accessibles ; ceux de la boutique choisie si une boutique est choisie. */
  visibleDepots(): StockLocation[] {
    const stores = this.stores();
    const store = stores.find((s) => s.id === this.storeLocationId());
    const ids = new Set((store ? [store] : stores).flatMap((s) => s.stockLocationIds ?? []));
    return this.depots().filter((d) => ids.has(d.id));
  }

  setStore(id: string | null): void {
    this.storeLocationId.set(id);
    if (this.stockLocationId() && !this.visibleDepots().some((d) => d.id === this.stockLocationId())) {
      this.stockLocationId.set(null);
    }
    this.changed.emit();
  }

  setDepot(id: string | null): void {
    this.stockLocationId.set(id);
    this.changed.emit();
  }
}
