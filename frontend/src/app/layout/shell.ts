import { Component, computed, inject, signal } from '@angular/core';
import { NavigationEnd, Router, RouterLink, RouterLinkActive, RouterOutlet } from '@angular/router';
import { filter } from 'rxjs';
import { Auth } from '../core/auth';
import { DateTimePipe } from '../core/format';
import { Notify } from '../core/notify';
import { RefData } from '../core/refdata';
import { NAV } from '../nav';

@Component({
  selector: 'fg-shell',
  imports: [RouterOutlet, RouterLink, RouterLinkActive, DateTimePipe],
  template: `
    <header class="topbar">
      <button type="button" class="menu-btn" (click)="menuOpen.set(!menuOpen())" aria-label="Menu">☰</button>
      <a routerLink="/" class="brand">Faso<span>Gestion</span></a>
      <span class="spacer"></span>
      <span class="who">{{ auth.username() }} · {{ auth.session()?.storeCode }}</span>
      <button type="button" class="btn small ghost-light" (click)="auth.logout()">Déconnexion</button>
    </header>

    <div class="layout">
      <nav class="sidebar" [class.open]="menuOpen()">
        <a routerLink="/" class="nav-link" routerLinkActive="active" [routerLinkActiveOptions]="{ exact: true }">Accueil</a>
        @for (g of groups(); track g.title) {
          <div class="nav-group">{{ g.title }}</div>
          @for (i of g.items; track i.path) {
            <a [routerLink]="i.path" class="nav-link" routerLinkActive="active">{{ i.label }}</a>
          }
        }
      </nav>
      @if (menuOpen()) {
        <div class="backdrop" (click)="menuOpen.set(false)"></div>
      }

      <main class="content">
        @if (license(); as l) {
          @if (l.state === 'GRACE') {
            <div class="banner warn">
              Votre abonnement est arrivé à échéance. Les ventes restent possibles jusqu'au {{ l.restrictedFrom | dt: true }} :
              pensez à le renouveler. <a routerLink="/licence">Enregistrer une nouvelle clé</a>
            </div>
          } @else if (l.state === 'EXPIRED' || l.state === 'NONE') {
            <div class="banner error">
              Licence {{ l.state === 'NONE' ? 'absente' : 'expirée' }} : la consultation, les encaissements de dettes et la caisse
              restent possibles, mais pas les nouvelles ventes ni les achats. Contactez votre fournisseur FasoGestion,
              puis <a routerLink="/licence">enregistrez la clé reçue</a>.
            </div>
          }
        }
        <router-outlet />
      </main>
    </div>

    <div class="toasts" aria-live="polite">
      @for (t of notify.toasts(); track t.id) {
        <div class="toast" [class]="t.kind" (click)="notify.dismiss(t.id)">{{ t.text }}</div>
      }
    </div>
  `,
})
export class Shell {
  readonly auth = inject(Auth);
  readonly notify = inject(Notify);
  private readonly refData = inject(RefData);
  readonly menuOpen = signal(false);
  readonly license = this.refData.license;

  readonly groups = computed(() => {
    this.auth.session(); // recalcul quand les permissions changent
    return NAV.map((g) => ({ ...g, items: g.items.filter((i) => this.auth.has(...i.perms)) })).filter((g) => g.items.length);
  });

  constructor() {
    this.auth.refresh();
    this.refData.loadLicense().subscribe({ error: () => undefined });
    inject(Router)
      .events.pipe(filter((e) => e instanceof NavigationEnd))
      .subscribe(() => this.menuOpen.set(false));
  }
}
