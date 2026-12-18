import { Injectable, computed, inject, signal } from '@angular/core';
import { Observable, tap } from 'rxjs';
import { Api } from './api';

/** Apparence choisie par l'entreprise (GET /api/branding). null = valeur FasoGestion par défaut. */
export interface Branding {
  storeName: string | null;
  displayName: string | null;
  slogan: string | null;
  primaryColor: string | null;
  accentColor: string | null;
  ticketMessage: string | null;
  /** data:image/...;base64,... */
  logo: string | null;
  updatedAt: string | null;
  customized: boolean;
}

export type BrandingRequest = Pick<Branding, 'displayName' | 'slogan' | 'primaryColor' | 'accentColor' | 'ticketMessage' | 'logo'>;

/** Couleurs FasoGestion (celles de styles.css), proposées comme point de départ. */
export const DEFAULT_PRIMARY = '#059669';
export const DEFAULT_ACCENT = '#f59e0b';

const KEY = 'fasogestion.branding';
const STYLE_ID = 'fg-branding';

/**
 * Personnalisation de l'apparence : couleurs, logo, nom affiché, slogan, message des tickets.
 *
 * - Les couleurs ne touchent que les variables --brand-* et --accent-* de styles.css : tous les écrans
 *   suivent, en thème clair comme en thème sombre. Sans personnalisation, aucune règle n'est ajoutée et
 *   l'apparence est exactement celle de FasoGestion.
 * - La dernière apparence reçue est gardée sur ce poste (logo compris) : elle s'affiche dès le démarrage,
 *   écran de connexion compris, et même si le serveur ne répond pas.
 */
@Injectable({ providedIn: 'root' })
export class BrandingStore {
  private readonly api = inject(Api);
  readonly current = signal<Branding | null>(readCache());

  /** Nom à afficher à la place de « FasoGestion », ou null. */
  readonly name = computed(() => this.current()?.displayName ?? null);
  readonly slogan = computed(() => this.current()?.slogan ?? null);
  readonly logo = computed(() => this.current()?.logo ?? null);
  readonly ticketMessage = computed(() => this.current()?.ticketMessage ?? null);
  /** Nom de l'entreprise pour les impressions : nom affiché, sinon nom enregistré. */
  readonly printName = computed(() => this.current()?.displayName ?? this.current()?.storeName ?? '');

  constructor() {
    applyBranding(this.current());
  }

  load(): Observable<Branding> {
    return this.api.get<Branding>('/branding').pipe(tap((b) => this.set(b)));
  }

  save(body: BrandingRequest): Observable<Branding> {
    return this.api.put<Branding>('/branding', body).pipe(tap((b) => this.set(b)));
  }

  reset(): Observable<Branding> {
    return this.api.delete<Branding>('/branding').pipe(tap((b) => this.set(b)));
  }

  /** Aperçu en direct dans l'écran de personnalisation (rien n'est enregistré). */
  preview(b: Partial<Branding> | null): void {
    applyBranding(b ? { ...(this.current() ?? emptyBranding()), ...b } : this.current());
  }

  private set(b: Branding): void {
    this.current.set(b.customized ? b : null);
    try {
      if (b.customized) localStorage.setItem(KEY, JSON.stringify(b));
      else localStorage.removeItem(KEY);
    } catch {
      // stockage plein (logo lourd) : l'apparence s'affichera quand même après chaque chargement
    }
    applyBranding(this.current());
  }
}

export function emptyBranding(): Branding {
  return { storeName: null, displayName: null, slogan: null, primaryColor: null, accentColor: null,
    ticketMessage: null, logo: null, updatedAt: null, customized: false };
}

function readCache(): Branding | null {
  try {
    const raw = localStorage.getItem(KEY);
    return raw ? (JSON.parse(raw) as Branding) : null;
  } catch {
    return null;
  }
}

// ------------------------------------------------------------------ application au document

export function applyBranding(b: Partial<Branding> | null): void {
  const vars = { ...(b?.primaryColor && isHex(b.primaryColor) ? brandPalette(b.primaryColor) : {}),
    ...(b?.accentColor && isHex(b.accentColor) ? accentPalette(b.accentColor) : {}) };
  let el = document.getElementById(STYLE_ID) as HTMLStyleElement | null;
  const entries = Object.entries(vars);
  if (!entries.length) {
    el?.remove();
  } else {
    if (!el) {
      el = document.createElement('style');
      el.id = STYLE_ID;
      document.head.appendChild(el);
    }
    // :root:root est plus précis que :root et :root[data-theme='dark'] de styles.css : il gagne dans les deux thèmes
    el.textContent = `:root:root { ${entries.map(([k, v]) => `${k}: ${v};`).join(' ')} }`;
  }
  document.title = b?.displayName ? `${b.displayName} · FasoGestion` : 'FasoGestion';
  setFavicon(b?.logo ?? null);
  updateThemeColor();
}

/** Couleur de la barre du navigateur sur téléphone. */
export function updateThemeColor(): void {
  const dark = document.documentElement.dataset['theme'] === 'dark';
  const meta = document.querySelector('meta[name="theme-color"]');
  if (!document.getElementById(STYLE_ID)) {
    meta?.setAttribute('content', dark ? '#0b1410' : '#065f46');   // couleurs FasoGestion
    return;
  }
  const v = getComputedStyle(document.documentElement).getPropertyValue(dark ? '--side-dark-1' : '--brand-800').trim();
  meta?.setAttribute('content', v);
}

function setFavicon(logo: string | null): void {
  let link = document.getElementById('fg-favicon') as HTMLLinkElement | null;
  if (!logo) {
    link?.remove();
    return;
  }
  if (!link) {
    link = document.createElement('link');
    link.id = 'fg-favicon';
    link.rel = 'icon';
    document.head.appendChild(link);
  }
  link.href = logo;
}

// ------------------------------------------------------------------ calcul des nuances

export function isHex(c: string): boolean {
  return /^#[0-9a-fA-F]{6}$/.test(c);
}

type Hsl = [number, number, number];

function hexToRgb(hex: string): [number, number, number] {
  const n = parseInt(hex.slice(1), 16);
  return [(n >> 16) & 255, (n >> 8) & 255, n & 255];
}

function rgbToHex([r, g, b]: number[]): string {
  return '#' + [r, g, b].map((v) => Math.round(Math.min(255, Math.max(0, v))).toString(16).padStart(2, '0')).join('');
}

function rgbToHsl([r, g, b]: number[]): Hsl {
  r /= 255; g /= 255; b /= 255;
  const max = Math.max(r, g, b), min = Math.min(r, g, b);
  const l = (max + min) / 2;
  if (max === min) return [0, 0, l];
  const d = max - min;
  const s = l > 0.5 ? d / (2 - max - min) : d / (max + min);
  let h = max === r ? (g - b) / d + (g < b ? 6 : 0) : max === g ? (b - r) / d + 2 : (r - g) / d + 4;
  return [h * 60, s, l];
}

function hslToRgb([h, s, l]: Hsl): number[] {
  const k = (n: number) => (n + h / 30) % 12;
  const a = s * Math.min(l, 1 - l);
  const f = (n: number) => l - a * Math.max(-1, Math.min(k(n) - 3, Math.min(9 - k(n), 1)));
  return [f(0) * 255, f(8) * 255, f(4) * 255];
}

const hsl = (h: number, s: number, l: number) => rgbToHex(hslToRgb([h, Math.min(1, Math.max(0, s)), Math.min(1, Math.max(0, l))]));
const rgbList = (hex: string) => hexToRgb(hex).join(', ');

/**
 * Nuances de la marque à partir de la couleur principale (qui devient la nuance 600, celle des boutons
 * en thème clair). Les écarts de clarté reprennent ceux de la palette FasoGestion d'origine.
 */
export function brandPalette(primary: string): Record<string, string> {
  const [h, s, l] = rgbToHsl(hexToRgb(primary));
  const up = (t: number) => l + (1 - l) * t;
  const p500 = hsl(h, s * 0.92, up(0.13));
  const p700 = hsl(h, s, l * 0.8);
  const night = Math.min(s, 0.7);
  return {
    '--brand-50': hsl(h, s * 0.85, 0.96),
    '--brand-100': hsl(h, s * 0.85, 0.9),
    '--brand-300': hsl(h, s * 0.8, up(0.53)),
    '--brand-400': hsl(h, s * 0.72, up(0.31)),
    '--brand-500': p500,
    '--brand-600': primary.toLowerCase(),
    '--brand-700': p700,
    '--brand-800': hsl(h, s * 0.94, l * 0.66),
    '--brand-900': hsl(h, s * 0.92, l * 0.53),
    '--brand-rgb': rgbList(p500),
    '--brand-glow-rgb': rgbList(primary),
    '--brand-deep-rgb': rgbList(p700),
    '--brand-night-1': hsl(h, night * 0.95, 0.14),
    '--brand-night-2': hsl(h, night, 0.09),
    '--brand-night-3': hsl(h, night, 0.05),
    '--brand-hero-text': hsl(h, Math.max(s, 0.6), 0.96),
    '--side-1': hsl(h, night * 0.8, 0.1),
    '--side-2': hsl(h, night * 0.82, 0.065),
    '--side-dark-1': hsl(h, night * 0.5, 0.067),
    '--side-dark-2': hsl(h, night * 0.47, 0.041),
  };
}

/** Nuances de la couleur d'accent (étoile, initiales, touche lumineuse) ; elle devient --gold. */
export function accentPalette(accent: string): Record<string, string> {
  const [h, s, l] = rgbToHsl(hexToRgb(accent));
  const up = (t: number) => l + (1 - l) * t;
  const soft = hsl(h, s, up(0.12));
  return {
    '--gold': accent.toLowerCase(),
    '--gold-soft': soft,
    '--accent-300': hsl(h, s, up(0.3)),
    '--accent-200': hsl(h, s, up(0.54)),
    '--accent-rgb': rgbList(soft),
  };
}

/** Rapport de contraste WCAG (mêmes règles que le serveur). */
export function contrast(a: string, b: string): number {
  const lum = (hex: string) => {
    const c = hexToRgb(hex).map((v) => {
      const x = v / 255;
      return x <= 0.03928 ? x / 12.92 : Math.pow((x + 0.055) / 1.055, 2.4);
    });
    return 0.2126 * c[0] + 0.7152 * c[1] + 0.0722 * c[2];
  };
  const la = lum(a), lb = lum(b);
  return (Math.max(la, lb) + 0.05) / (Math.min(la, lb) + 0.05);
}

/** Message d'erreur si la couleur principale rend le texte blanc des boutons illisible. */
export function primaryProblem(c: string | null): string | null {
  if (!c) return null;
  if (!isHex(c)) return 'Couleur au format #RRGGBB attendue.';
  return contrast(c, '#ffffff') < 3 ? 'Trop claire : le texte blanc des boutons serait illisible. Choisissez une teinte plus foncée.' : null;
}

export function accentProblem(c: string | null): string | null {
  if (!c) return null;
  if (!isHex(c)) return 'Couleur au format #RRGGBB attendue.';
  return contrast(c, '#000000') < 4.5 ? 'Trop foncée : l\'accent doit rester lumineux sur les fonds sombres. Choisissez une teinte plus claire.' : null;
}
