import { Component, OnDestroy, computed, inject, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { RouterLink } from '@angular/router';
import {
  BrandingStore,
  DEFAULT_ACCENT,
  DEFAULT_PRIMARY,
  accentProblem,
  contrast,
  isHex,
  primaryProblem,
} from '../../core/branding';
import { errorMessage } from '../../core/errors';
import { Notify } from '../../core/notify';
import { RefData } from '../../core/refdata';
import { Icon, Logo } from '../../shared/icon';

const PRIMARY_SWATCHES = [
  { c: DEFAULT_PRIMARY, n: 'Émeraude (FasoGestion)' },
  { c: '#0f766e', n: 'Sarcelle' },
  { c: '#1d4ed8', n: 'Bleu' },
  { c: '#4338ca', n: 'Indigo' },
  { c: '#7c3aed', n: 'Violet' },
  { c: '#be185d', n: 'Framboise' },
  { c: '#b91c1c', n: 'Rouge' },
  { c: '#c2410c', n: 'Orange brûlé' },
  { c: '#92400e', n: 'Terre' },
  { c: '#334155', n: 'Ardoise' },
];
const ACCENT_SWATCHES = [
  { c: DEFAULT_ACCENT, n: 'Or du Faso' },
  { c: '#facc15', n: 'Jaune' },
  { c: '#fb923c', n: 'Orange' },
  { c: '#f87171', n: 'Corail' },
  { c: '#f472b6', n: 'Rose' },
  { c: '#38bdf8', n: 'Ciel' },
  { c: '#34d399', n: 'Menthe' },
  { c: '#a78bfa', n: 'Lavande' },
];

/** Taille maximale du logo enregistré (côté le plus long), en pixels. */
const LOGO_PX = 320;

/**
 * Écran « Personnalisation » (SETTINGS_MANAGE) : nom affiché, slogan, logo, couleurs et message des tickets.
 * Chaque changement s'applique tout de suite à l'écran (aperçu) ; rien n'est enregistré avant « Enregistrer ».
 */
@Component({
  selector: 'fg-branding',
  imports: [FormsModule, RouterLink, Icon, Logo],
  template: `
    <div class="page-head">
      <div>
        <h1>Personnalisation</h1>
        <p class="muted page-sub">Aux couleurs de votre commerce : logo, nom, slogan et couleurs, sur tous les postes de la boutique.</p>
      </div>
      <div class="actions-row">
        @if (dirty()) { <button type="button" class="btn" (click)="undo()" [disabled]="busy()">Annuler les changements</button> }
        <button type="button" class="btn primary" (click)="save()" [disabled]="locked() || busy() || !dirty() || !!pErr() || !!aErr()">
          <fg-icon name="check" [size]="18" />{{ busy() ? 'Enregistrement…' : 'Enregistrer' }}
        </button>
      </div>
    </div>

    @if (locked()) {
      <div class="banner error">
        <fg-icon name="lock" />
        <span>Licence {{ refData.license()?.state === 'NONE' ? 'absente' : 'expirée' }} : la personnalisation ne peut pas être modifiée.
        L'apparence enregistrée reste affichée. <a routerLink="/licence">Enregistrer une nouvelle clé</a></span>
      </div>
    }
    @if (dirty()) {
      <div class="banner warn"><fg-icon name="alert" /><span>Aperçu : les changements s'affichent déjà sur cet écran, mais ne sont pas encore enregistrés.</span></div>
    }

    <div class="brand-layout">
      <fieldset class="brand-forms" [disabled]="locked()">
        <section class="card">
          <h3>Identité</h3>
          <div class="form-grid">
            <label class="full">Nom affiché
              <input [ngModel]="displayName()" (ngModelChange)="displayName.set($event); live()" maxlength="60"
                     [placeholder]="storeName() || 'Ex. : Alimentation Wend-Konta'" />
              <small class="muted">Remplace « FasoGestion » dans le menu, sur l'écran de connexion et sur les impressions.</small>
            </label>
            <label class="full">Slogan
              <input [ngModel]="slogan()" (ngModelChange)="slogan.set($event); live()" maxlength="120" placeholder="Ex. : La qualité au juste prix" />
            </label>
            <label class="full">Message en bas des tickets
              <textarea rows="2" [ngModel]="ticket()" (ngModelChange)="ticket.set($event)" maxlength="200"
                        placeholder="Merci de votre visite !"></textarea>
            </label>
          </div>
        </section>

        <section class="card">
          <h3>Logo</h3>
          <div class="logo-row">
            <div class="logo-box">
              @if (logo(); as src) { <img [src]="src" alt="Logo" /> } @else { <fg-logo [size]="64" /> }
            </div>
            <div class="logo-actions">
              <label class="btn file-btn">
                <fg-icon name="upload" [size]="18" />{{ logo() ? 'Changer le logo' : 'Choisir une image' }}
                <input type="file" accept="image/png,image/jpeg,image/webp,image/svg+xml,image/gif,image/bmp" (change)="pick($event)" hidden />
              </label>
              @if (logo()) {
                <button type="button" class="btn ghost" (click)="logo.set(null); live()">Retirer le logo</button>
                <button type="button" class="btn ghost" (click)="fromLogo()" title="Prendre la couleur dominante du logo"><fg-icon name="palette" [size]="18" />Couleurs du logo</button>
              }
              <small class="muted">PNG, JPEG, WebP ou SVG. L'image est réduite à {{ px }} pixels et gardée dans la base : elle suit vos sauvegardes.</small>
            </div>
          </div>
        </section>

        <section class="card">
          <h3>Couleur principale</h3>
          <p class="muted small-text">Boutons, liens, menu et graphiques. Le thème sombre en est déduit automatiquement.</p>
          <div class="swatches">
            @for (s of primarySwatches; track s.c) {
              <button type="button" class="swatch" [style.background]="s.c" [title]="s.n" [attr.aria-label]="s.n"
                      [class.on]="(primary() ?? defaultPrimary) === s.c" (click)="setPrimary(s.c)"></button>
            }
            <label class="swatch custom" title="Autre couleur">
              <input type="color" [ngModel]="primary() ?? defaultPrimary" (ngModelChange)="setPrimary($event)" />
            </label>
            <input class="hex" [ngModel]="primary() ?? defaultPrimary" (ngModelChange)="setPrimary($event)" maxlength="7" aria-label="Code couleur principale" />
          </div>
          @if (pErr(); as e) { <p class="field-error">{{ e }}</p> }

          <h3>Couleur d'accent</h3>
          <p class="muted small-text">La touche lumineuse : étoile du logo, initiales, chiffres mis en avant.</p>
          <div class="swatches">
            @for (s of accentSwatches; track s.c) {
              <button type="button" class="swatch" [style.background]="s.c" [title]="s.n" [attr.aria-label]="s.n"
                      [class.on]="(accent() ?? defaultAccent) === s.c" (click)="setAccent(s.c)"></button>
            }
            <label class="swatch custom" title="Autre couleur">
              <input type="color" [ngModel]="accent() ?? defaultAccent" (ngModelChange)="setAccent($event)" />
            </label>
            <input class="hex" [ngModel]="accent() ?? defaultAccent" (ngModelChange)="setAccent($event)" maxlength="7" aria-label="Code couleur d'accent" />
          </div>
          @if (aErr(); as e) { <p class="field-error">{{ e }}</p> }
        </section>

        <section class="card reset-card">
          <div>
            <h3>Apparence FasoGestion</h3>
            <p class="muted small-text">Revenir au logo, aux couleurs et au nom d'origine sur tous les postes.</p>
          </div>
          <button type="button" class="btn" (click)="resetAll()" [disabled]="busy() || !brand.current()"><fg-icon name="refresh" [size]="18" />Rétablir</button>
        </section>
      </fieldset>

      <aside class="brand-preview">
        <div class="preview-label">Aperçu</div>
        <div class="preview-hero">
          <div class="preview-brand">
            @if (logo(); as src) { <img class="brand-logo" [src]="src" alt="" width="40" height="40" /> } @else { <fg-logo [size]="40" /> }
            <div>
              @if (displayName().trim()) { <b>{{ displayName() }}</b> } @else { <b>Faso<span class="gold">Gestion</span></b> }
              @if (slogan().trim()) { <small>{{ slogan() }}</small> }
            </div>
          </div>
          <p class="preview-title">Pilotez votre commerce,<br /><em>même sans Internet.</em></p>
        </div>
        <div class="preview-body">
          <div class="tile tile-hero preview-tile">
            <span class="tile-label">Ventes du jour</span>
            <strong class="tile-value">245 500 F</strong>
          </div>
          <div class="preview-buttons">
            <button type="button" class="btn primary small" tabindex="-1">Encaisser</button>
            <button type="button" class="btn small" tabindex="-1">Imprimer</button>
            <span class="pill">12 ventes</span>
          </div>
          <div class="preview-ticket">
            @if (logo(); as src) { <img [src]="src" alt="" /> }
            <strong>{{ displayName().trim() || storeName() || 'Votre boutique' }}</strong>
            @if (slogan().trim()) { <small>{{ slogan() }}</small> }
            <span class="dots"></span>
            <span class="ticket-line"><span>Riz 25 kg</span><span>17 500 F</span></span>
            <span class="ticket-line"><b>Total</b><b>17 500 F</b></span>
            <span class="dots"></span>
            <small class="center">{{ ticket().trim() || 'Merci de votre visite !' }}</small>
          </div>
        </div>
      </aside>
    </div>
  `,
})
export class BrandingPage implements OnDestroy {
  readonly brand = inject(BrandingStore);
  private readonly notify = inject(Notify);
  readonly refData = inject(RefData);

  readonly primarySwatches = PRIMARY_SWATCHES;
  readonly accentSwatches = ACCENT_SWATCHES;
  readonly defaultPrimary = DEFAULT_PRIMARY;
  readonly defaultAccent = DEFAULT_ACCENT;
  readonly px = LOGO_PX;

  readonly displayName = signal('');
  readonly slogan = signal('');
  readonly ticket = signal('');
  readonly logo = signal<string | null>(null);
  /** null = couleur FasoGestion par défaut. */
  readonly primary = signal<string | null>(null);
  readonly accent = signal<string | null>(null);
  readonly busy = signal(false);
  readonly storeName = computed(() => this.brand.current()?.storeName ?? this.refData.license()?.storeName ?? '');

  /** Licence expirée ou absente : modification refusée (le serveur refuse aussi, FG011). */
  readonly locked = computed(() => {
    const l = this.refData.license();
    return !!l && !l.canSell;
  });
  readonly pErr = computed(() => primaryProblem(this.primary()));
  readonly aErr = computed(() => accentProblem(this.accent()));
  readonly dirty = computed(() => {
    const c = this.brand.current();
    return (
      norm(this.displayName()) !== (c?.displayName ?? null) ||
      norm(this.slogan()) !== (c?.slogan ?? null) ||
      norm(this.ticket()) !== (c?.ticketMessage ?? null) ||
      this.logo() !== (c?.logo ?? null) ||
      this.primary() !== (c?.primaryColor ?? null) ||
      this.accent() !== (c?.accentColor ?? null)
    );
  });

  constructor() {
    this.fill();
    this.brand.load().subscribe({ next: () => this.fill(), error: (e) => this.notify.error(e) });
    if (!this.refData.license()) this.refData.loadLicense().subscribe({ error: () => undefined });
  }

  ngOnDestroy(): void {
    this.brand.preview(null); // quitter sans enregistrer : l'apparence enregistrée revient
  }

  setPrimary(c: string): void {
    const v = (c ?? '').trim().toLowerCase();
    this.primary.set(v === DEFAULT_PRIMARY ? null : v || null);
    this.live();
  }

  setAccent(c: string): void {
    const v = (c ?? '').trim().toLowerCase();
    this.accent.set(v === DEFAULT_ACCENT ? null : v || null);
    this.live();
  }

  /** Aperçu en direct sur toute l'application (menu, boutons...). */
  live(): void {
    this.brand.preview({
      displayName: norm(this.displayName()),
      slogan: norm(this.slogan()),
      logo: this.logo(),
      primaryColor: this.primary() && !this.pErr() && isHex(this.primary()!) ? this.primary() : null,
      accentColor: this.accent() && !this.aErr() && isHex(this.accent()!) ? this.accent() : null,
    });
  }

  async pick(ev: Event): Promise<void> {
    const input = ev.target as HTMLInputElement;
    const file = input.files?.[0];
    input.value = '';
    if (!file) return;
    if (file.size > 8 * 1024 * 1024) {
      this.notify.error('Image trop lourde (8 Mo au plus).');
      return;
    }
    try {
      this.logo.set(await shrink(file));
      this.live();
    } catch {
      this.notify.error("Cette image n'a pas pu être lue. Essayez un fichier PNG ou JPEG.");
    }
  }

  /** Propose la couleur dominante du logo, foncée si besoin pour rester lisible. */
  async fromLogo(): Promise<void> {
    const src = this.logo();
    if (!src) return;
    const c = await dominant(src);
    if (!c) {
      this.notify.info('Le logo ne contient pas de couleur franche : choisissez-en une ci-dessous.');
      return;
    }
    let p = c;
    for (let i = 0; i < 20 && contrast(p, '#ffffff') < 3.2; i++) p = shade(p, 0.88);
    this.setPrimary(p);
    this.notify.ok('Couleur principale prise dans le logo.');
  }

  save(): void {
    this.busy.set(true);
    this.brand
      .save({
        displayName: norm(this.displayName()),
        slogan: norm(this.slogan()),
        ticketMessage: norm(this.ticket()),
        logo: this.logo(),
        primaryColor: this.primary(),
        accentColor: this.accent(),
      })
      .subscribe({
        next: () => {
          this.busy.set(false);
          this.fill();
          this.notify.ok('Apparence enregistrée. Les autres postes la verront à leur prochain chargement.');
        },
        error: (e) => {
          this.busy.set(false);
          this.notify.error(errorMessage(e));
        },
      });
  }

  undo(): void {
    this.fill();
    this.brand.preview(null);
  }

  resetAll(): void {
    if (!confirm("Revenir à l'apparence FasoGestion d'origine sur tous les postes ? Le logo et les couleurs choisis seront effacés.")) return;
    this.busy.set(true);
    this.brand.reset().subscribe({
      next: () => {
        this.busy.set(false);
        this.fill();
        this.notify.ok("Apparence FasoGestion rétablie.");
      },
      error: (e) => {
        this.busy.set(false);
        this.notify.error(errorMessage(e));
      },
    });
  }

  private fill(): void {
    const c = this.brand.current();
    this.displayName.set(c?.displayName ?? '');
    this.slogan.set(c?.slogan ?? '');
    this.ticket.set(c?.ticketMessage ?? '');
    this.logo.set(c?.logo ?? null);
    this.primary.set(c?.primaryColor ?? null);
    this.accent.set(c?.accentColor ?? null);
  }
}

function norm(s: string): string | null {
  const t = (s ?? '').trim().replace(/\s+/g, ' ');
  return t ? t : null;
}

function loadImage(src: string): Promise<HTMLImageElement> {
  return new Promise((resolve, reject) => {
    const img = new Image();
    img.onload = () => resolve(img);
    img.onerror = reject;
    img.src = src;
  });
}

/** Réduit l'image (SVG compris) à LOGO_PX pixels au plus et la convertit en PNG (transparence gardée). */
async function shrink(file: File): Promise<string> {
  const url = URL.createObjectURL(file);
  try {
    const img = await loadImage(url);
    let w = img.naturalWidth || LOGO_PX, h = img.naturalHeight || LOGO_PX;
    const k = Math.min(1, LOGO_PX / Math.max(w, h));
    w = Math.max(1, Math.round(w * k));
    h = Math.max(1, Math.round(h * k));
    const canvas = document.createElement('canvas');
    canvas.width = w;
    canvas.height = h;
    const ctx = canvas.getContext('2d')!;
    ctx.imageSmoothingQuality = 'high';
    ctx.drawImage(img, 0, 0, w, h);
    let out = canvas.toDataURL('image/png');
    if (out.length > 380_000) out = canvas.toDataURL('image/webp', 0.9);
    if (!out.startsWith('data:image/webp') && out.length > 380_000) out = canvas.toDataURL('image/jpeg', 0.88);
    return out;
  } finally {
    URL.revokeObjectURL(url);
  }
}

/** Teinte la plus présente parmi les pixels colorés et opaques du logo. */
async function dominant(src: string): Promise<string | null> {
  const img = await loadImage(src);
  const n = 64;
  const canvas = document.createElement('canvas');
  canvas.width = n;
  canvas.height = n;
  const ctx = canvas.getContext('2d', { willReadFrequently: true })!;
  ctx.drawImage(img, 0, 0, n, n);
  const d = ctx.getImageData(0, 0, n, n).data;
  const buckets = new Map<number, { w: number; r: number; g: number; b: number }>();
  for (let i = 0; i < d.length; i += 4) {
    const [r, g, b, a] = [d[i], d[i + 1], d[i + 2], d[i + 3]];
    if (a < 200) continue;
    const max = Math.max(r, g, b), min = Math.min(r, g, b);
    const sat = max === 0 ? 0 : (max - min) / max;
    if (sat < 0.3 || max < 40) continue; // gris, blanc, noir : ignorés
    const key = ((r >> 5) << 6) | ((g >> 5) << 3) | (b >> 5);
    const e = buckets.get(key) ?? { w: 0, r: 0, g: 0, b: 0 };
    const wgt = sat;
    e.w += wgt; e.r += r * wgt; e.g += g * wgt; e.b += b * wgt;
    buckets.set(key, e);
  }
  let best: { w: number; r: number; g: number; b: number } | null = null;
  for (const e of buckets.values()) if (!best || e.w > best.w) best = e;
  if (!best) return null;
  const hex = (v: number) => Math.round(v / best!.w).toString(16).padStart(2, '0');
  return '#' + hex(best.r) + hex(best.g) + hex(best.b);
}

function shade(hex: string, f: number): string {
  const n = parseInt(hex.slice(1), 16);
  const c = [(n >> 16) & 255, (n >> 8) & 255, n & 255].map((v) => Math.round(v * f).toString(16).padStart(2, '0'));
  return '#' + c.join('');
}
