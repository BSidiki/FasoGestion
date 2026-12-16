import { Component, inject, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { Router } from '@angular/router';
import { Auth } from '../../core/auth';
import { errorMessage } from '../../core/errors';

@Component({
  selector: 'fg-login',
  imports: [FormsModule],
  template: `
    <div class="login-page">
      <form class="card login-card" (ngSubmit)="submit()" #f="ngForm">
        <h1 class="brand big">Faso<span>Gestion</span></h1>
        <p class="muted">Gestion commerciale de votre boutique</p>
        @if (auth.notice()) {
          <div class="banner warn">{{ auth.notice() }}</div>
        }
        @if (error()) {
          <div class="banner error">{{ error() }}</div>
        }
        <label>Code entreprise
          <input name="storeCode" [(ngModel)]="storeCode" required autocapitalize="characters" autocomplete="organization" />
        </label>
        <label>Identifiant
          <input name="username" [(ngModel)]="username" required autocapitalize="none" autocomplete="username" />
        </label>
        <label>Mot de passe
          <input name="password" type="password" [(ngModel)]="password" required autocomplete="current-password" />
        </label>
        <button type="submit" class="btn primary block" [disabled]="busy() || f.invalid">
          {{ busy() ? 'Connexion…' : 'Se connecter' }}
        </button>
      </form>
    </div>
  `,
})
export class LoginPage {
  readonly auth = inject(Auth);
  private readonly router = inject(Router);
  storeCode = this.auth.lastStoreCode();
  username = '';
  password = '';
  readonly busy = signal(false);
  readonly error = signal<string | null>(null);

  submit(): void {
    this.busy.set(true);
    this.error.set(null);
    this.auth.login(this.storeCode, this.username, this.password).subscribe({
      next: () => {
        this.busy.set(false);
        this.router.navigateByUrl('/');
      },
      error: (e) => {
        this.busy.set(false);
        this.password = '';
        this.error.set(errorMessage(e));
      },
    });
  }
}
