import { Component, inject, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { Router, RouterLink } from '@angular/router';
import { Api } from '../../core/api';
import { Auth } from '../../core/auth';
import { FORMAT_PIPES } from '../../core/format';
import { CashRegister, CashSession, CashSessionSummary, Page, StoreLocation } from '../../core/models';
import { Notify } from '../../core/notify';
import { RefData } from '../../core/refdata';
import { Pager } from '../../shared/pager';

@Component({
  selector: 'fg-cash',
  imports: [FormsModule, RouterLink, Pager, ...FORMAT_PIPES],
  template: `
    <div class="page-head">
      <h1>Caisse</h1>
      @if (auth.has('SETTINGS_MANAGE')) { <button type="button" class="btn" (click)="newRegister()">Nouvelle caisse</button> }
    </div>

    @if (regForm(); as f) {
      <form class="card form-grid" (ngSubmit)="saveRegister()" #rf="ngForm">
        <h3 class="full">{{ f.id ? 'Modifier la caisse' : 'Nouvelle caisse' }}</h3>
        <label>Boutique
          <select name="store" [(ngModel)]="f.storeLocationId" required>
            @for (s of stores(); track s.id) { <option [value]="s.id">{{ s.name }}</option> }
          </select>
        </label>
        <label>Code * <input name="code" [(ngModel)]="f.code" required maxlength="30" placeholder="C1" /></label>
        <label>Nom * <input name="name" [(ngModel)]="f.name" required maxlength="100" placeholder="Caisse principale" /></label>
        @if (f.id) { <label class="check"><input type="checkbox" name="active" [(ngModel)]="f.active" /> Active</label> }
        <div class="full actions-row">
          <button type="submit" class="btn primary" [disabled]="rf.invalid">Enregistrer</button>
          <button type="button" class="btn ghost" (click)="regForm.set(null)">Annuler</button>
        </div>
      </form>
    }

    <div class="tiles">
      @for (r of registers(); track r.id) {
        <div class="tile static" [class.inactive]="!r.active">
          <span class="tile-label">{{ r.name }} · {{ r.storeLocationName }}</span>
          @if (r.openSessionId) {
            <span class="tile-value small ok">Ouverte</span>
            <a class="btn primary" [routerLink]="['/caisse', r.openSessionId]">Voir / clôturer</a>
          } @else {
            <span class="tile-value small danger">Fermée</span>
            @if (auth.has('CASH_OPEN_CLOSE') && r.active) {
              <div class="inline-fields">
                <input type="number" inputmode="decimal" min="0" step="any" placeholder="Fond de caisse" [(ngModel)]="opening[r.id]" aria-label="Fond de caisse" />
                <button type="button" class="btn primary" (click)="open(r)">Ouvrir</button>
              </div>
            }
          }
          @if (auth.has('SETTINGS_MANAGE')) { <button type="button" class="btn small ghost" (click)="editRegister(r)">Modifier</button> }
        </div>
      } @empty {
        <p class="empty">Aucune caisse. @if (auth.has('SETTINGS_MANAGE')) { Créez-en une pour encaisser en espèces. } @else { Demandez à l'administrateur d'en créer une. }</p>
      }
    </div>

    <h3>Historique des sessions</h3>
    @if (sessions(); as p) {
      <div class="table-wrap card">
        <table class="table">
          <thead><tr><th>Caisse</th><th>Ouverte le</th><th>Clôturée le</th><th class="num">Fond</th><th class="num">Attendu</th><th class="num">Écart</th></tr></thead>
          <tbody>
            @for (s of p.items; track s.id) {
              <tr class="clickable" [routerLink]="['/caisse', s.id]">
                <td><a [routerLink]="['/caisse', s.id]">{{ s.registerName }}</a></td>
                <td>{{ s.openedAt | dt }}</td>
                <td>{{ s.closedAt ? (s.closedAt | dt) : 'En cours' }}</td>
                <td class="num">{{ s.openingAmount | fcfa }}</td>
                <td class="num">{{ s.expectedCash | fcfa }}</td>
                <td class="num" [class.danger]="(s.differenceAmount ?? 0) < 0" [class.ok]="(s.differenceAmount ?? 0) > 0">{{ s.differenceAmount | fcfa }}</td>
              </tr>
            } @empty {
              <tr><td colspan="6" class="empty">Aucune session.</td></tr>
            }
          </tbody>
        </table>
      </div>
      <fg-pager [page]="p.page" [size]="p.size" [total]="p.total" (go)="loadSessions($event)" />
    }
  `,
})
export class CashPage {
  readonly auth = inject(Auth);
  private readonly api = inject(Api);
  private readonly notify = inject(Notify);
  private readonly refData = inject(RefData);
  private readonly router = inject(Router);

  readonly registers = signal<CashRegister[]>([]);
  readonly stores = signal<StoreLocation[]>([]);
  readonly sessions = signal<Page<CashSessionSummary> | null>(null);
  readonly regForm = signal<{ id?: string; storeLocationId: string; code: string; name: string; active: boolean } | null>(null);
  opening: Record<string, number | null> = {};

  constructor() {
    this.refData.storeLocations().subscribe((s) => this.stores.set(s));
    this.load();
    this.loadSessions(0);
  }

  load(): void {
    this.refData.cashRegisters().subscribe({ next: (r) => this.registers.set(r), error: (e) => this.notify.error(e) });
  }

  loadSessions(n: number): void {
    this.api.get<Page<CashSessionSummary>>('/cash-sessions', { page: n, size: 20 }).subscribe({
      next: (p) => this.sessions.set(p),
      error: () => undefined,
    });
  }

  open(r: CashRegister): void {
    this.api.post<CashSession>('/cash-sessions', { cashRegisterId: r.id, openingAmount: Number(this.opening[r.id]) || 0 }).subscribe({
      next: (s) => {
        this.notify.ok(`${r.name} ouverte.`);
        this.router.navigate(['/caisse', s.id]);
      },
      error: (e) => this.notify.error(e),
    });
  }

  newRegister(): void {
    this.regForm.set({ storeLocationId: this.stores()[0]?.id ?? '', code: '', name: '', active: true });
  }

  editRegister(r: CashRegister): void {
    this.regForm.set({ id: r.id, storeLocationId: r.storeLocationId, code: r.code, name: r.name, active: r.active });
  }

  saveRegister(): void {
    const f = this.regForm();
    if (!f) return;
    const { id, ...body } = f;
    (id ? this.api.put(`/cash-registers/${id}`, body) : this.api.post('/cash-registers', body)).subscribe({
      next: () => {
        this.regForm.set(null);
        this.notify.ok('Caisse enregistrée.');
        this.load();
      },
      error: (e) => this.notify.error(e),
    });
  }
}
