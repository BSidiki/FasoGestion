import { Component, OnInit, inject, input, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { RouterLink } from '@angular/router';
import { Api } from '../../core/api';
import { Auth } from '../../core/auth';
import { FORMAT_PIPES, fcfa } from '../../core/format';
import { CashSession } from '../../core/models';
import { Notify } from '../../core/notify';

@Component({
  selector: 'fg-session-detail',
  imports: [FormsModule, RouterLink, ...FORMAT_PIPES],
  template: `
    @if (s(); as s) {
      <div class="page-head">
        <h1>{{ s.registerName }} <span class="badge" [class]="'s-' + s.status">{{ s.status | label }}</span></h1>
        <div class="actions-row no-print">
          <a class="btn ghost" routerLink="/caisse">‹ Caisses</a>
          <button type="button" class="btn" (click)="print()">Imprimer</button>
        </div>
      </div>
      <div class="kv card print-area">
        <div><span>Ouverte le</span><strong>{{ s.openedAt | dt }}</strong></div>
        <div><span>Fond de caisse</span><strong>{{ s.openingAmount | fcfa }}</strong></div>
        <div><span>Entrées</span><strong class="ok">{{ s.cashIn | fcfa }}</strong></div>
        <div><span>Sorties</span><strong class="danger">{{ s.cashOut | fcfa }}</strong></div>
        <div><span>Espèces attendues</span><strong>{{ s.expectedCash | fcfa }}</strong></div>
        @if (s.status === 'CLOSED') {
          <div><span>Compté à la clôture</span><strong>{{ s.actualClosingAmount | fcfa }}</strong></div>
          <div><span>Écart</span><strong [class.danger]="(s.differenceAmount ?? 0) < 0">{{ s.differenceAmount | fcfa }}</strong></div>
          <div><span>Clôturée le</span><strong>{{ s.closedAt | dt }}</strong></div>
        }
      </div>

      @if (s.status === 'OPEN' && auth.has('CASH_OPEN_CLOSE')) {
        <div class="two-cols">
          <form class="card form-grid" (ngSubmit)="movement()">
            <h3 class="full">Apport ou retrait d'espèces</h3>
            <label>Type
              <select name="dir" [(ngModel)]="direction">
                <option value="IN">Apport (ajout de monnaie…)</option>
                <option value="OUT">Retrait (dépôt en banque…)</option>
              </select>
            </label>
            <label>Montant <input name="amt" type="number" inputmode="decimal" min="1" step="any" [(ngModel)]="amount" required /></label>
            <label class="full">Motif * <input name="desc" [(ngModel)]="description" required maxlength="500" /></label>
            <div class="full"><button type="submit" class="btn" [disabled]="!amount || !description">Enregistrer</button></div>
          </form>
          <form class="card form-grid" (ngSubmit)="close()">
            <h3 class="full">Clôturer la caisse</h3>
            <label class="full">Espèces comptées (FCFA) <input name="actual" type="number" inputmode="decimal" min="0" step="any" [(ngModel)]="actual" required /></label>
            @if (actual !== null && actual !== undefined) {
              <p class="full">Écart prévu : <strong [class.danger]="actual - s.expectedCash < 0">{{ actual - s.expectedCash | fcfa }}</strong></p>
            }
            <div class="full"><button type="submit" class="btn primary" [disabled]="actual === null || actual === undefined">Clôturer</button></div>
          </form>
        </div>
      }

      <h3>Mouvements</h3>
      <div class="table-wrap card">
        <table class="table">
          <thead><tr><th>Heure</th><th>Type</th><th>Libellé</th><th class="num">Entrée</th><th class="num">Sortie</th></tr></thead>
          <tbody>
            @for (m of s.movements; track m.id) {
              <tr>
                <td>{{ m.occurredAt | dt }}</td>
                <td>{{ m.type | label }}</td>
                <td>{{ m.description || m.paymentNumber }}</td>
                <td class="num ok">{{ m.direction === 'IN' ? (m.amount | fcfa) : '' }}</td>
                <td class="num danger">{{ m.direction === 'OUT' ? (m.amount | fcfa) : '' }}</td>
              </tr>
            } @empty {
              <tr><td colspan="5" class="empty">Aucun mouvement.</td></tr>
            }
          </tbody>
        </table>
      </div>
    }
  `,
})
export class SessionDetailPage implements OnInit {
  readonly id = input.required<string>();
  readonly auth = inject(Auth);
  private readonly api = inject(Api);
  private readonly notify = inject(Notify);
  readonly s = signal<CashSession | null>(null);
  direction: 'IN' | 'OUT' = 'OUT';
  amount: number | null = null;
  description = '';
  actual: number | null = null;

  ngOnInit(): void {
    this.load();
  }

  load(): void {
    this.api.get<CashSession>('/cash-sessions/' + this.id()).subscribe({
      next: (s) => this.s.set(s),
      error: (e) => this.notify.error(e),
    });
  }

  movement(): void {
    this.api.post(`/cash-sessions/${this.id()}/movements`, { direction: this.direction, amount: this.amount, description: this.description }).subscribe({
      next: () => {
        this.amount = null;
        this.description = '';
        this.notify.ok('Mouvement enregistré.');
        this.load();
      },
      error: (e) => this.notify.error(e),
    });
  }

  close(): void {
    const s = this.s();
    if (!s || this.actual === null) return;
    if (!confirm(`Clôturer la caisse avec ${fcfa(this.actual)} comptés ? Elle ne pourra plus recevoir d'opérations.`)) return;
    this.api.post<CashSession>(`/cash-sessions/${this.id()}/close`, { actualAmount: this.actual }).subscribe({
      next: (r) => {
        this.s.set(r);
        this.notify.ok(`Caisse clôturée. Écart : ${fcfa(r.differenceAmount)}.`);
      },
      error: (e) => this.notify.error(e),
    });
  }

  print(): void {
    window.print();
  }
}
