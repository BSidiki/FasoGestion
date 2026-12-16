import { Component, inject, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { RouterLink } from '@angular/router';
import { Api } from '../../core/api';
import { Auth } from '../../core/auth';
import { FORMAT_PIPES } from '../../core/format';
import { Notify } from '../../core/notify';
import { RefData } from '../../core/refdata';

@Component({
  selector: 'fg-account',
  imports: [FormsModule, RouterLink, ...FORMAT_PIPES],
  template: `
    <h1>Mon compte</h1>
    <div class="two-cols">
      <div class="card">
        <h3>Licence</h3>
        @if (refData.license(); as l) {
          <div class="kv">
            <div><span>État</span><strong>{{ l.state | label }}</strong></div>
            @if (l.planCode) { <div><span>Formule</span><strong>{{ l.planCode }}</strong></div> }
            @if (l.endsAt) { <div><span>Fin de période</span><strong>{{ l.endsAt | dt: true }}</strong></div> }
            @if (l.restrictedFrom) { <div><span>Restrictions à partir du</span><strong>{{ l.restrictedFrom | dt: true }}</strong></div> }
            <div><span>Utilisateurs max.</span><strong>{{ l.maxUsers ?? 'illimité' }}</strong></div>
            <div><span>Boutiques max.</span><strong>{{ l.maxLocations ?? 'illimité' }}</strong></div>
          </div>
          <p><a routerLink="/licence">Voir la licence ou enregistrer une clé</a></p>
        } @else {
          <p class="muted">Chargement…</p>
        }
        <h3>Connexion</h3>
        <p>Identifiant : <strong>{{ auth.username() }}</strong> · Entreprise : <strong>{{ auth.session()?.storeCode }}</strong></p>
        <p class="muted small-text">Session valable jusqu'au {{ auth.session()?.expiresAt ?? null | dt }}.</p>
      </div>
      <form class="card" (ngSubmit)="change()" #pf="ngForm">
        <h3>Changer mon mot de passe</h3>
        <label>Mot de passe actuel <input type="password" name="cur" [(ngModel)]="current" required autocomplete="current-password" /></label>
        <label>Nouveau mot de passe (8 caractères au moins) <input type="password" name="new" [(ngModel)]="next" required minlength="8" autocomplete="new-password" /></label>
        <label>Confirmer <input type="password" name="conf" [(ngModel)]="confirm" required autocomplete="new-password" /></label>
        @if (confirm && next !== confirm) { <p class="danger small-text">Les deux mots de passe sont différents.</p> }
        <button type="submit" class="btn primary" [disabled]="pf.invalid || next !== confirm || busy()">Changer</button>
      </form>
    </div>
  `,
})
export class AccountPage {
  readonly auth = inject(Auth);
  readonly refData = inject(RefData);
  private readonly api = inject(Api);
  private readonly notify = inject(Notify);
  readonly busy = signal(false);
  current = '';
  next = '';
  confirm = '';

  constructor() {
    this.refData.loadLicense().subscribe({ error: () => undefined });
  }

  change(): void {
    this.busy.set(true);
    this.api.post('/auth/password', { currentPassword: this.current, newPassword: this.next }).subscribe({
      next: () => {
        this.busy.set(false);
        this.current = this.next = this.confirm = '';
        this.notify.ok('Mot de passe changé.');
      },
      error: (e) => {
        this.busy.set(false);
        this.notify.error(e);
      },
    });
  }
}
