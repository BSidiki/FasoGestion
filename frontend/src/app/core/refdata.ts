import { Injectable, inject, signal } from '@angular/core';
import { Observable, of, shareReplay, tap } from 'rxjs';
import { Api } from './api';
import { CashRegister, Category, LicenseStatus, StockLocation, StoreLocation, Unit } from './models';

/** Listes de reference chargees une fois puis gardees en memoire (rechargees apres une modification). */
@Injectable({ providedIn: 'root' })
export class RefData {
  private readonly api = inject(Api);
  private cache = new Map<string, Observable<unknown>>();

  readonly license = signal<LicenseStatus | null>(null);

  units(): Observable<Unit[]> {
    return this.cached('/units');
  }
  categories(): Observable<Category[]> {
    return this.cached('/categories');
  }
  stockLocations(): Observable<StockLocation[]> {
    return this.cached('/stock-locations');
  }
  storeLocations(): Observable<StoreLocation[]> {
    return this.cached('/store-locations');
  }
  cashRegisters(): Observable<CashRegister[]> {
    // l'etat des sessions change souvent : jamais en cache
    return this.api.get<CashRegister[]>('/cash-registers');
  }

  loadLicense(): Observable<LicenseStatus> {
    return this.api.get<LicenseStatus>('/license').pipe(tap((l) => this.license.set(l)));
  }

  invalidate(path?: string): void {
    if (path) this.cache.delete(path);
    else this.cache.clear();
  }

  private cached<T>(path: string): Observable<T> {
    let obs = this.cache.get(path) as Observable<T> | undefined;
    if (!obs) {
      obs = this.api.get<T>(path).pipe(
        tap({ error: () => this.cache.delete(path) }),
        shareReplay(1),
      );
      this.cache.set(path, obs);
    }
    return obs;
  }
}

export function nameOf<T extends { id: string; name: string }>(list: T[] | null | undefined, id: string | null | undefined): string {
  return list?.find((x) => x.id === id)?.name ?? '';
}

export const EMPTY_LIST = of([]);
