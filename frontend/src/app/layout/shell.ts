import { Component, computed, inject, signal } from '@angular/core';
import { NavigationEnd, Router, RouterLink, RouterLinkActive, RouterOutlet } from '@angular/router';
import { filter } from 'rxjs';
import { Auth } from '../core/auth';
import { DateTimePipe } from '../core/format';
import { Notify } from '../core/notify';
import { RefData } from '../core/refdata';
import { NAV } from '../nav';
import { Icon } from '../shared/icon';
import { Brand } from '../shared/brand';
import { BrandingStore } from '../core/branding';
import { Theme } from '../core/theme';

@Component({
  selector: 'fg-shell',
  imports: [RouterOutlet, RouterLink, RouterLinkActive, DateTimePipe, Icon, Brand],
  template: `
    <div class="app" [class.menu-open]="menuOpen()">
      <nav class="sidebar" aria-label="Menu principal">
        <a routerLink="/" class="side-brand">
          <fg-brand [size]="38" [slogan]="true" />
        </a>
        <div class="side-scroll">
          <a routerLink="/" class="nav-link" routerLinkActive="active" [routerLinkActiveOptions]="{ exact: true }">
            <fg-icon name="home" /><span>Accueil</span>
          </a>
          @for (g of groups(); track g.title) {
            <div class="nav-group">{{ g.title }}</div>
            @for (i of g.items; track i.path) {
              <a [routerLink]="i.path" class="nav-link" routerLinkActive="active"><fg-icon [name]="i.icon" /><span>{{ i.label }}</span></a>
            }
          }
        </div>
        <div class="side-user">
          <span class="avatar">{{ initials() }}</span>
          <span class="side-user-text"><b>{{ auth.username() }}</b><small>Entreprise {{ auth.session()?.storeCode }}</small></span>
          <button type="button" class="icon-btn on-dark" (click)="auth.logout()" title="Déconnexion" aria-label="Déconnexion"><fg-icon name="logout" /></button>
        </div>
      </nav>
      @if (menuOpen()) {
        <div class="backdrop" (click)="menuOpen.set(false)"></div>
      }

      <div class="main-col">
        <header class="topbar">
          <button type="button" class="icon-btn menu-btn" (click)="menuOpen.set(!menuOpen())" aria-label="Menu"><fg-icon name="menu" /></button>
          <a routerLink="/" class="top-brand"><fg-brand [size]="30" /></a>
          <span class="top-date"><fg-icon name="calendar" [size]="16" />{{ todayLabel }}</span>
          <span class="spacer"></span>
          <span class="chip chip-live" title="Les données restent sur l'ordinateur de la boutique"><i class="dot"></i>Données locales</span>
          <button type="button" class="icon-btn" (click)="theme.toggle()" [attr.aria-label]="theme.dark() ? 'Thème clair' : 'Thème sombre'"
                  [title]="theme.dark() ? 'Thème clair' : 'Thème sombre'">
            <fg-icon [name]="theme.dark() ? 'sun' : 'moon'" />
          </button>
          <a routerLink="/compte" class="avatar top-avatar" title="Mon compte">{{ initials() }}</a>
        </header>

        <main class="content">
          @if (license(); as l) {
            @if (l.state === 'GRACE') {
              <div class="banner warn">
                <fg-icon name="alert" />
                <span>Votre abonnement est arrivé à échéance. Les ventes restent possibles jusqu'au {{ l.restrictedFrom | dt: true }} :
                pensez à le renouveler. <a routerLink="/licence">Enregistrer une nouvelle clé</a></span>
              </div>
            } @else if (l.state === 'EXPIRED' || l.state === 'NONE') {
              <div class="banner error">
                <fg-icon name="lock" />
                <span>Licence {{ l.state === 'NONE' ? 'absente' : 'expirée' }} : la consultation, les encaissements de dettes et la caisse
                restent possibles, mais pas les nouvelles ventes ni les achats. Contactez votre fournisseur FasoGestion,
                puis <a routerLink="/licence">enregistrez la clé reçue</a>.</span>
              </div>
            }
          }
          <router-outlet />
        </main>
      </div>

      <nav class="bottom-nav" aria-label="Raccourcis">
        <a routerLink="/" routerLinkActive="active" [routerLinkActiveOptions]="{ exact: true }"><fg-icon name="home" [size]="22" /><span>Accueil</span></a>
        @for (b of bottom(); track b.path) {
          <a [routerLink]="b.path" routerLinkActive="active" [class.fab]="b.path === '/vente'">
            <fg-icon [name]="b.icon" [size]="b.path === '/vente' ? 24 : 22" /><span>{{ b.path === '/vente' ? 'Vendre' : b.short }}</span>
          </a>
        }
        <button type="button" (click)="menuOpen.set(true)"><fg-icon name="grid" [size]="22" /><span>Menu</span></button>
      </nav>
    </div>

    <div class="toasts" aria-live="polite">
      @for (t of notify.toasts(); track t.id) {
        <div class="toast" [class]="t.kind" (click)="notify.dismiss(t.id)">
          <fg-icon [name]="t.kind === 'error' ? 'alert' : 'check'" />{{ t.text }}
        </div>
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
  readonly theme = inject(Theme);
  readonly todayLabel = capitalize(new Intl.DateTimeFormat('fr-FR', { weekday: 'long', day: 'numeric', month: 'long' }).format(new Date()));

  readonly initials = computed(() => {
    const u = this.auth.username().replace(/[^\p{L}\p{N}]+/gu, ' ').trim();
    const parts = u.split(' ').filter(Boolean);
    return ((parts[0]?.[0] ?? '?') + (parts[1]?.[0] ?? parts[0]?.[1] ?? '')).toUpperCase();
  });

  /** Barre du bas (téléphone) : vendre, stock, rapports selon les permissions. */
  readonly bottom = computed(() => {
    const all = this.groups().flatMap((g) => g.items);
    const pick = (path: string, short: string) => {
      const i = all.find((x) => x.path === path);
      return i ? [{ ...i, short }] : [];
    };
    const list = [...pick('/vente', 'Vendre'), ...pick('/produits', 'Produits'), ...pick('/rapports', 'Rapports')];
    if (list.length < 3) list.push(...pick('/ventes', 'Ventes'), ...pick('/stock', 'Stock'), ...pick('/clients', 'Clients'));
    // le bouton Vendre au milieu
    const sell = list.findIndex((x) => x.path === '/vente');
    const rest = list.filter((x) => x.path !== '/vente').slice(0, 3 - (sell >= 0 ? 1 : 0));
    if (sell >= 0) rest.splice(Math.min(1, rest.length), 0, list[sell]);
    return rest;
  });

  readonly groups = computed(() => {
    this.auth.session(); // recalcul quand les permissions changent
    return NAV.map((g) => ({ ...g, items: g.items.filter((i) => this.auth.has(...i.perms)) })).filter((g) => g.items.length);
  });

  constructor() {
    this.auth.refresh();
    this.refData.loadLicense().subscribe({ error: () => undefined });
    // apparence de l'entreprise : celle gardée sur le poste s'affiche déjà, on la met à jour
    inject(BrandingStore).load().subscribe({ error: () => undefined });
    inject(Router)
      .events.pipe(filter((e) => e instanceof NavigationEnd))
      .subscribe(() => this.menuOpen.set(false));
  }
}

function capitalize(s: string): string {
  return s.charAt(0).toUpperCase() + s.slice(1);
}
