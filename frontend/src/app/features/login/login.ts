import { Component, inject, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { Router } from '@angular/router';
import { Auth } from '../../core/auth';
import { errorMessage } from '../../core/errors';
import { Icon } from '../../shared/icon';
import { Brand } from '../../shared/brand';
import { BrandingStore } from '../../core/branding';

@Component({
  selector: 'fg-login',
  imports: [FormsModule, Icon, Brand],
  template: `
    <div class="login-page">
      <aside class="login-hero">
        <div class="hero-pattern" aria-hidden="true"></div>
        <div class="hero-inner">
          <div class="hero-brand"><fg-brand [size]="44" [slogan]="true" /></div>
          <h2 class="hero-title">Pilotez votre commerce,<br /><em>même sans Internet.</em></h2>
          <ul class="hero-points">
            <li><span><fg-icon name="lock" /></span><div><b>Vos données chez vous</b><small>Tout reste sur l'ordinateur de la boutique.</small></div></li>
            <li><span><fg-icon name="wifi" /></span><div><b>Toute l'équipe connectée</b><small>Ordinateurs et téléphones via le réseau local.</small></div></li>
            <li><span><fg-icon name="chart" /></span><div><b>Des chiffres clairs</b><small>Ventes, marges, stock et dettes en un coup d'œil.</small></div></li>
          </ul>
          <p class="hero-foot">
            @if (brand.current()) { Propulsé par FasoGestion · conçu au Burkina Faso. } @else { Conçu au Burkina Faso, pour les commerçants d'ici. }
          </p>
        </div>
      </aside>

      <main class="login-side">
        <form class="login-card" (ngSubmit)="submit()" #f="ngForm">
          <div class="login-mobile-brand"><fg-brand [size]="40" [slogan]="true" /></div>
          <div>
            <h1>Bon retour</h1>
            <p class="muted">Connectez-vous pour ouvrir votre boutique.</p>
          </div>
          @if (auth.notice()) {
            <div class="banner warn"><fg-icon name="alert" /><span>{{ auth.notice() }}</span></div>
          }
          @if (error()) {
            <div class="banner error"><fg-icon name="alert" /><span>{{ error() }}</span></div>
          }
          <label>Code entreprise
            <span class="field-icon"><fg-icon name="store" [size]="18" />
              <input name="storeCode" [(ngModel)]="storeCode" required autocapitalize="characters" autocomplete="organization" placeholder="Ex. : WK" />
            </span>
          </label>
          <label>Identifiant
            <span class="field-icon"><fg-icon name="user" [size]="18" />
              <input name="username" [(ngModel)]="username" required autocapitalize="none" autocomplete="username" placeholder="Votre identifiant" />
            </span>
          </label>
          <label>Mot de passe
            <span class="field-icon"><fg-icon name="lock" [size]="18" />
              <input name="password" [type]="showPwd() ? 'text' : 'password'" [(ngModel)]="password" required autocomplete="current-password" placeholder="••••••••" />
              <button type="button" class="field-action" (click)="showPwd.set(!showPwd())">{{ showPwd() ? 'Masquer' : 'Afficher' }}</button>
            </span>
          </label>
          <button type="submit" class="btn primary block big" [disabled]="busy() || f.invalid">
            {{ busy() ? 'Connexion…' : 'Se connecter' }}
            @if (!busy()) { <fg-icon name="chevron" [size]="18" /> }
          </button>
          <p class="muted small-text center">Mot de passe oublié ? Demandez à l'administrateur de la boutique.</p>
        </form>
      </main>
    </div>
  `,
})
export class LoginPage {
  readonly auth = inject(Auth);
  readonly brand = inject(BrandingStore);
  private readonly router = inject(Router);
  storeCode = this.auth.lastStoreCode();
  username = '';
  password = '';
  readonly busy = signal(false);
  readonly showPwd = signal(false);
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
