import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';

/** Cercle en tracé SVG (pour n'utiliser que des <path>). */
function c(cx: number, cy: number, r: number): string {
  return `M${cx - r} ${cy}a${r} ${r} 0 1 0 ${2 * r} 0a${r} ${r} 0 1 0 ${-2 * r} 0`;
}
/** Rectangle à coins arrondis en tracé SVG. */
function rr(x: number, y: number, w: number, h: number, r: number): string {
  return `M${x + r} ${y}h${w - 2 * r}a${r} ${r} 0 0 1 ${r} ${r}v${h - 2 * r}a${r} ${r} 0 0 1 ${-r} ${r}h${-(w - 2 * r)}a${r} ${r} 0 0 1 ${-r} ${-r}v${-(h - 2 * r)}a${r} ${r} 0 0 1 ${r} ${-r}z`;
}

/** Jeu d'icônes dessinées pour FasoGestion (trait de 24 px, aucune ressource Internet). */
const ICONS: Record<string, string[]> = {
  palette: ['M12 3a9 9 0 0 0 0 18c1.1 0 1.7-.8 1.7-1.6 0-.5-.2-.8-.5-1.2-.3-.3-.5-.7-.5-1.2 0-.9.7-1.6 1.6-1.6H16a5 5 0 0 0 5-5c0-4-4-7.4-9-7.4z', c(7.5, 11, 1.2), c(10.5, 7, 1.2), c(15.5, 7.5, 1.2)],
  image: [rr(3, 4, 18, 16, 2), c(9, 9.5, 1.8), 'M21 16l-5-5-9 9'],
  upload: ['M12 15V3', 'M7 8l5-5 5 5', 'M4 15v4a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2v-4'],
  download: ['M12 3v12', 'M7 10l5 5 5-5', 'M4 15v4a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2v-4'],
  home: ['M3 10.5 12 3l9 7.5V20a1 1 0 0 1-1 1h-5v-6H9v6H4a1 1 0 0 1-1-1z'],
  cart: [c(9, 20, 1.4), c(18, 20, 1.4), 'M2 3h3l2.6 12.2a1 1 0 0 0 1 .8h9.3a1 1 0 0 0 1-.8L21 7H5.9'],
  receipt: ['M5 3h14v18l-3-2-2 2-2-2-2 2-2-2-3 2z', 'M9 8h6M9 12h6M9 16h3'],
  undo: ['M9 14 4 9l5-5', 'M4 9h11a5 5 0 0 1 0 10h-4'],
  users: [c(9, 8, 4), 'M2 21v-1a6 6 0 0 1 12 0v1', 'M16 4.2a4 4 0 0 1 0 7.6', 'M22 21v-1a6 6 0 0 0-4-5.6'],
  wallet: ['M19 7V5a2 2 0 0 0-2-2H5a2 2 0 0 0-2 2v14a2 2 0 0 0 2 2h14a2 2 0 0 0 2-2v-3', 'M3 7h16a2 2 0 0 1 2 2v2', 'M21 11h-4a2.5 2.5 0 0 0 0 5h4z'],
  banknote: [rr(2, 6, 20, 12, 2), c(12, 12, 2.5), 'M6 9.5v.01M18 14.5v.01'],
  card: [rr(2, 5, 20, 14, 2), 'M2 10h20', 'M6 15h4'],
  truck: ['M2 5h11v11H2z', 'M13 9h4l4 4v3h-8', c(6.5, 18, 2), c(17, 18, 2)],
  factory: ['M3 21V9l6 4V9l6 4V4h6v17z', 'M7 17h2M12 17h2M17 17h1'],
  package: ['M12 2 3 7v10l9 5 9-5V7z', 'M3 7l9 5 9-5', 'M12 12v10', 'M7.5 4.5l9 5'],
  layers: ['M12 2 2 7l10 5 10-5z', 'M2 17l10 5 10-5', 'M2 12l10 5 10-5'],
  swap: ['M7 7h13l-4-4', 'M17 17H4l4 4'],
  clipboard: [rr(5, 4, 14, 18, 2), 'M9 2h6v4H9z', 'M9 14l2 2 4-4'],
  chart: ['M3 3v18h18', 'M8 16v-4', 'M13 16V8', 'M18 16v-7'],
  shield: ['M12 3 4 6v6c0 5 3.5 8 8 9 4.5-1 8-4 8-9V6z', 'M9 12l2 2 4-4'],
  database: ['M4 5c0 1.7 3.6 3 8 3s8-1.3 8-3-3.6-3-8-3-8 1.3-8 3z', 'M4 5v14c0 1.7 3.6 3 8 3s8-1.3 8-3V5', 'M4 12c0 1.7 3.6 3 8 3s8-1.3 8-3'],
  key: [c(8, 15, 4), 'M11 12l9-9', 'M17 6l3 3', 'M14 9l2 2'],
  user: [c(12, 8, 4), 'M4 21a8 8 0 0 1 16 0'],
  logout: ['M9 21H5a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2h4', 'M16 17l5-5-5-5', 'M21 12H9'],
  menu: ['M4 6h16M4 12h16M4 18h16'],
  grid: [rr(3, 3, 7, 7, 1.5), rr(14, 3, 7, 7, 1.5), rr(3, 14, 7, 7, 1.5), rr(14, 14, 7, 7, 1.5)],
  plus: ['M12 5v14M5 12h14'],
  refresh: ['M21 12a9 9 0 1 1-2.6-6.4L21 8', 'M21 3v5h-5'],
  sun: [c(12, 12, 4), 'M12 2v2M12 20v2M4.9 4.9l1.4 1.4M17.7 17.7l1.4 1.4M2 12h2M20 12h2M4.9 19.1l1.4-1.4M17.7 6.3l1.4-1.4'],
  moon: ['M21 13A9 9 0 1 1 11 3a7 7 0 0 0 10 10z'],
  'trend-up': ['M3 17l6-6 4 4 8-8', 'M15 7h6v6'],
  'trend-down': ['M3 7l6 6 4-4 8 8', 'M15 17h6v-6'],
  alert: ['M10.3 3.9 1.8 18a2 2 0 0 0 1.7 3h17a2 2 0 0 0 1.7-3L13.7 3.9a2 2 0 0 0-3.4 0z', 'M12 9v4M12 17v.01'],
  store: ['M3 9l1.5-5h15L21 9', 'M3 9a3 3 0 0 0 6 0 3 3 0 0 0 6 0 3 3 0 0 0 6 0', 'M5 11.5V21h14v-9.5', 'M10 21v-5h4v5'],
  chevron: ['M9 6l6 6-6 6'],
  search: [c(11, 11, 7), 'M21 21l-4.3-4.3'],
  calendar: [rr(3, 5, 18, 16, 2), 'M3 10h18', 'M8 3v4M16 3v4'],
  check: ['M5 12l5 5 9-11'],
  lock: [rr(4, 11, 16, 10, 2), 'M8 11V7a4 4 0 0 1 8 0v4'],
  wifi: ['M5 12.6a10 10 0 0 1 14 0', 'M8.5 16a5 5 0 0 1 7 0', 'M12 19.5v.01', 'M2 8.8a15 15 0 0 1 20 0'],
  close: ['M6 6l12 12M18 6 6 18'],
};

/** <fg-icon name="cart" /> : icône au trait, prend la couleur du texte. */
@Component({
  selector: 'fg-icon',
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: { class: 'fg-icon', 'aria-hidden': 'true' },
  template: `
    <svg viewBox="0 0 24 24" [attr.width]="size()" [attr.height]="size()" fill="none" stroke="currentColor"
         [attr.stroke-width]="stroke()" stroke-linecap="round" stroke-linejoin="round">
      @for (d of paths(); track $index) { <path [attr.d]="d" /> }
    </svg>
  `,
})
export class Icon {
  readonly name = input.required<string>();
  readonly size = input<number>(20);
  readonly stroke = input<number>(1.9);
  readonly paths = computed(() => ICONS[this.name()] ?? []);
}

let logoCount = 0;

/** Logo FasoGestion : étoile dorée du Faso au-dessus de barres de croissance (suit les couleurs choisies). */
@Component({
  selector: 'fg-logo',
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: { class: 'fg-logo', 'aria-hidden': 'true' },
  template: `
    <svg viewBox="0 0 48 48" [attr.width]="size()" [attr.height]="size()">
      <defs>
        <linearGradient [attr.id]="gid" x1="0" y1="0" x2="1" y2="1">
          <stop offset="0" style="stop-color: var(--brand-500)" />
          <stop offset="1" style="stop-color: var(--brand-800)" />
        </linearGradient>
      </defs>
      <rect width="48" height="48" rx="13" [attr.fill]="'url(#' + gid + ')'" />
      <rect x="11" y="27" width="6" height="11" rx="2" style="fill: var(--brand-50)" opacity=".75" />
      <rect x="21" y="22" width="6" height="16" rx="2" style="fill: var(--brand-50)" opacity=".88" />
      <rect x="31" y="17" width="6" height="21" rx="2" style="fill: var(--brand-50)" />
      <path d="M17 7.5l1.9 3.9 4.3.6-3.1 3 .7 4.3-3.8-2-3.8 2 .7-4.3-3.1-3 4.3-.6z" style="fill: var(--gold-soft)" />
    </svg>
  `,
})
export class Logo {
  readonly size = input<number>(36);
  /** Identifiant unique : un dégradé dans un bloc masqué (display:none) ne s'afficherait pas ailleurs. */
  readonly gid = 'fgLogo' + ++logoCount;
}
