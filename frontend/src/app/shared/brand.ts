import { ChangeDetectionStrategy, Component, inject, input } from '@angular/core';
import { BrandingStore } from '../core/branding';
import { Logo } from './icon';

/**
 * Logo + nom de l'application. Sans personnalisation : logo et nom FasoGestion d'origine.
 * Avec : logo de l'entreprise, nom affiché et (option) slogan.
 */
@Component({
  selector: 'fg-brand',
  imports: [Logo],
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: { style: 'display: contents' },
  template: `
    @if (b.logo(); as src) {
      <img class="brand-logo" [src]="src" alt="" [style.width.px]="size()" [style.height.px]="size()" />
    } @else {
      <fg-logo [size]="size()" />
    }
    @if (b.name() || (slogan() && b.slogan())) {
      <span class="brand-stack">
        @if (b.name(); as n) {
          <span class="brand-text brand-custom" [title]="n"><b>{{ n }}</b></span>
        } @else {
          <span class="brand-text"><b>Faso</b><span>Gestion</span></span>
        }
        @if (slogan() && b.slogan()) { <small class="brand-slogan">{{ b.slogan() }}</small> }
      </span>
    } @else {
      <span class="brand-text"><b>Faso</b><span>Gestion</span></span>
    }
  `,
})
export class Brand {
  readonly b = inject(BrandingStore);
  readonly size = input<number>(36);
  /** Afficher le slogan sous le nom. */
  readonly slogan = input<boolean>(false);
}
