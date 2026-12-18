import { Component, computed, inject, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { RouterLink } from '@angular/router';
import { Api } from '../../core/api';
import { Auth } from '../../core/auth';
import { FORMAT_PIPES } from '../../core/format';
import { StockLocation } from '../../core/models';
import { Notify } from '../../core/notify';
import { RefData } from '../../core/refdata';
import { Icon } from '../../shared/icon';

type Action = 'CREATE' | 'UPDATE' | 'SKIP' | 'ERROR';

interface ImportLine {
  line: number;
  action: Action;
  productId: string | null;
  name: string | null;
  reference: string | null;
  barcode: string | null;
  category: string | null;
  unit: string | null;
  purchasePrice: number | null;
  sellingPrice: number | null;
  minimumStock: number | null;
  initialStock: number | null;
  errors: string[];
  warnings: string[];
}

interface ImportReport {
  fileName: string;
  applied: boolean;
  rows: number;
  toCreate: number;
  toUpdate: number;
  skipped: number;
  errors: number;
  withStock: number;
  recognizedColumns: string[];
  ignoredColumns: string[];
  newCategories: string[];
  problems: string[];
  lines: ImportLine[];
}

type Filter = 'all' | Action;

const LABELS: Record<Action, string> = {
  CREATE: 'À créer',
  UPDATE: 'À mettre à jour',
  SKIP: 'Déjà présent',
  ERROR: 'Erreur',
};

/**
 * Import de produits depuis un fichier Excel (.xlsx) ou CSV : modele, apercu ligne par ligne, import.
 * L'apercu est recalcule a chaque changement de fichier ou d'option ; l'import renvoie le meme fichier.
 */
@Component({
  selector: 'fg-product-import',
  imports: [FormsModule, RouterLink, Icon, ...FORMAT_PIPES],
  template: `
    <div class="page-head">
      <div>
        <h1>Importer des produits</h1>
        <p class="page-sub">
          Ajoutez tout votre catalogue d'un coup à partir d'un fichier Excel ou CSV.
        </p>
      </div>
      <a class="btn ghost" routerLink="/produits">‹ Produits</a>
    </div>

    @if (done(); as d) {
      <div class="card result">
        <fg-icon name="check" />
        <div>
          <h2>Import terminé</h2>
          <p>
            {{ summary(d) }}
            @if (d.errors + d.skipped) {
              <br /><span class="muted"
                >{{ d.errors + d.skipped }} ligne(s) laissée(s) de côté.</span
              >
            }
          </p>
          <div class="actions-row">
            <a class="btn primary" routerLink="/produits">Voir les produits</a>
            <button type="button" class="btn" (click)="restart()">Importer un autre fichier</button>
          </div>
        </div>
      </div>
    } @else {
      <div class="steps">
        <section class="card step">
          <span class="step-n">1</span>
          <div>
            <h3>Préparez le fichier</h3>
            <p class="small-text muted">
              Une ligne par produit. Colonnes reconnues : <strong>Nom</strong> et
              <strong>Prix de vente</strong>
              (obligatoires), Référence, Code-barres, Catégorie, Unité, Prix d'achat, Stock minimum,
              Stock initial, Description. Le modèle contient un exemple et une page d'aide.
            </p>
            <button type="button" class="btn" (click)="template()" [disabled]="busy()">
              <fg-icon name="download" /> Télécharger le modèle Excel
            </button>
          </div>
        </section>

        <section class="card step">
          <span class="step-n">2</span>
          <div class="grow">
            <h3>Choisissez le fichier</h3>
            <label
              class="drop"
              [class.has-file]="file()"
              (dragover)="$event.preventDefault()"
              (drop)="dropped($event)"
            >
              <fg-icon name="upload" />
              @if (file(); as f) {
                <span
                  ><strong>{{ f.name }}</strong> · {{ size(f.size) }}</span
                >
                <span class="small-text muted">Cliquez pour changer de fichier</span>
              } @else {
                <span><strong>Cliquez pour choisir</strong> ou déposez le fichier ici</span>
                <span class="small-text muted"
                  >Excel (.xlsx) ou CSV · 5 000 produits et 5 Mo au plus</span
                >
              }
              <input
                type="file"
                accept=".xlsx,.csv,.txt"
                (change)="picked($event)"
                [disabled]="busy()"
              />
            </label>
            <div class="options">
              <label class="check">
                <input type="checkbox" [(ngModel)]="updateExisting" (change)="preview()" />
                Mettre à jour les produits déjà présents (nom, prix, catégorie, stock minimum)
              </label>
              <label class="check">
                <input type="checkbox" [(ngModel)]="createCategories" (change)="preview()" />
                Créer les catégories qui n'existent pas encore
              </label>
              @if (canStock) {
                <label class="depot">
                  Dépôt qui reçoit le « Stock initial »
                  <select [(ngModel)]="depot" (change)="preview()">
                    <option value="">— choisir —</option>
                    @for (d of depots(); track d.id) {
                      <option [value]="d.id">{{ d.name }}</option>
                    }
                  </select>
                </label>
              }
            </div>
          </div>
        </section>
      </div>

      @if (busy() === 'preview') {
        <p class="muted">Lecture du fichier…</p>
      }

      @if (report(); as r) {
        <section class="card">
          <h3 class="import-title">
            3. Vérifiez l'aperçu
            <span class="muted small-text">· rien n'est encore enregistré</span>
          </h3>
          @for (p of r.problems; track p) {
            <div class="banner error">
              <fg-icon name="alert" /> <span>{{ p }}</span>
            </div>
          }
          <div class="counts">
            <button
              type="button"
              class="count"
              [class.active]="filter() === 'all'"
              (click)="filter.set('all')"
            >
              <strong>{{ r.rows }}</strong><span>lignes lues</span>
            </button>
            <button
              type="button"
              class="count c-create"
              [class.active]="filter() === 'CREATE'"
              (click)="filter.set('CREATE')"
            >
              <strong>{{ r.toCreate }}</strong><span>à créer</span>
            </button>
            @if (r.toUpdate || updateExisting) {
              <button
                type="button"
                class="count c-update"
                [class.active]="filter() === 'UPDATE'"
                (click)="filter.set('UPDATE')"
              >
                <strong>{{ r.toUpdate }}</strong><span>à mettre à jour</span>
              </button>
            }
            <button
              type="button"
              class="count c-skip"
              [class.active]="filter() === 'SKIP'"
              (click)="filter.set('SKIP')"
            >
              <strong>{{ r.skipped }}</strong><span>déjà présents</span>
            </button>
            <button
              type="button"
              class="count c-error"
              [class.active]="filter() === 'ERROR'"
              (click)="filter.set('ERROR')"
            >
              <strong>{{ r.errors }}</strong><span>en erreur</span>
            </button>
          </div>
          <p class="small-text muted info">
            Colonnes reconnues : {{ r.recognizedColumns.join(', ') }}.
            @if (r.ignoredColumns.length) {
              Colonnes ignorées : {{ r.ignoredColumns.join(', ') }}.
            }
            @if (r.newCategories.length) {
              Catégories qui seront créées : {{ r.newCategories.join(', ') }}.
            }
            @if (r.withStock) {
              Stock initial pour {{ r.withStock }} produit(s), au prix d'achat.
            }
          </p>

          <div class="table-wrap">
            <table class="table">
              <thead>
                <tr>
                  <th class="num">Ligne</th>
                  <th>Produit</th>
                  <th class="hide-sm">Catégorie</th>
                  <th class="hide-sm">Unité</th>
                  <th class="num hide-sm">Prix d'achat</th>
                  <th class="num">Prix de vente</th>
                  <th class="num hide-sm">Stock initial</th>
                  <th>État</th>
                </tr>
              </thead>
              <tbody>
                @for (l of shown(); track l.line) {
                  <tr [class.row-error]="l.action === 'ERROR'">
                    <td class="num muted">{{ l.line }}</td>
                    <td>
                      <strong>{{ l.name || '—' }}</strong>
                      @if (l.reference || l.barcode) {
                        <div class="small-text muted">
                          {{ l.reference }}{{ l.reference && l.barcode ? ' · ' : ''
                          }}{{ l.barcode }}
                        </div>
                      }
                      @for (e of l.errors; track e) {
                        <div class="msg err">{{ e }}</div>
                      }
                      @for (w of l.warnings; track w) {
                        <div class="msg warn">{{ w }}</div>
                      }
                    </td>
                    <td class="hide-sm">{{ l.category }}</td>
                    <td class="hide-sm">{{ l.unit }}</td>
                    <td class="num hide-sm">
                      {{ l.purchasePrice === null ? '' : (l.purchasePrice | fcfa) }}
                    </td>
                    <td class="num">
                      {{ l.sellingPrice === null ? '' : (l.sellingPrice | fcfa) }}
                    </td>
                    <td class="num hide-sm">
                      {{ l.initialStock === null ? '' : (l.initialStock | qty) }}
                    </td>
                    <td>
                      <span class="badge" [class]="'badge a-' + l.action">{{
                        label(l.action)
                      }}</span>
                    </td>
                  </tr>
                } @empty {
                  <tr>
                    <td colspan="8" class="empty">Aucune ligne dans cette catégorie.</td>
                  </tr>
                }
              </tbody>
            </table>
          </div>
          @if (hidden() > 0) {
            <p class="small-text muted">
              {{ hidden() }} autre(s) ligne(s) non affichée(s).
              <button type="button" class="link-btn" (click)="limit.set(limit() + 200)">
                Afficher plus
              </button>
            </p>
          }

          <div class="import-bar">
            <p class="small-text">
              @if (r.errors) {
                Les {{ r.errors }} ligne(s) en erreur seront ignorées : corrigez le fichier puis
                rechoisissez-le pour les inclure.
              }
              L'import est fait en une fois : en cas de problème, rien n'est enregistré.
            </p>
            <button
              type="button"
              class="btn primary"
              (click)="apply()"
              [disabled]="busy() || !canApply()"
            >
              @if (busy() === 'apply') {
                Import en cours…
              } @else {
                Importer {{ count() }} produit{{ count() > 1 ? 's' : '' }}
              }
            </button>
          </div>
        </section>
      }
    }
  `,
  styles: [
    `
      .page-sub {
        margin: 0.2rem 0 0;
        color: var(--muted);
      }
      .steps {
        display: grid;
        grid-template-columns: minmax(0, 1fr) minmax(0, 1.4fr);
        gap: 1.1rem;
        margin-bottom: 1.1rem;
      }
      @media (max-width: 900px) {
        .steps {
          grid-template-columns: 1fr;
        }
      }
      .step {
        display: flex;
        gap: 1rem;
        align-items: flex-start;
        margin: 0;
      }
      .step h3 {
        margin: 0.15rem 0 0.4rem;
      }
      .step-n {
        flex: none;
        width: 2rem;
        height: 2rem;
        border-radius: 50%;
        display: grid;
        place-items: center;
        background: var(--primary-50);
        color: var(--primary);
        font-weight: 800;
      }
      .drop {
        position: relative;
        display: flex;
        flex-direction: column;
        align-items: center;
        justify-content: center;
        gap: 0.3rem;
        padding: 1.3rem 1rem;
        border: 2px dashed var(--border);
        border-radius: var(--radius-sm);
        text-align: center;
        cursor: pointer;
        background: var(--surface-2);
        color: var(--text-2);
        transition:
          border-color 0.15s,
          background 0.15s;
      }
      .drop:hover,
      .drop.has-file {
        border-color: var(--primary);
        background: var(--primary-50);
      }
      .drop fg-icon {
        color: var(--primary);
      }
      .drop input {
        position: absolute;
        inset: 0;
        opacity: 0;
        cursor: pointer;
      }
      .options {
        display: flex;
        flex-direction: column;
        gap: 0.45rem;
        margin-top: 0.9rem;
      }
      .depot {
        display: flex;
        flex-direction: column;
        gap: 0.25rem;
        max-width: 340px;
        margin-top: 0.3rem;
      }
      .import-title {
        margin-top: 0;
      }
      .counts {
        display: flex;
        flex-wrap: wrap;
        gap: 0.6rem;
        margin-bottom: 0.6rem;
      }
      .count {
        display: flex;
        flex-direction: column;
        align-items: flex-start;
        min-width: 110px;
        padding: 0.55rem 0.9rem;
        border-radius: var(--radius-sm);
        border: 1px solid var(--line);
        background: var(--surface-2);
        color: var(--text-2);
        cursor: pointer;
        font: inherit;
        text-align: left;
      }
      .count strong {
        font-size: 1.35rem;
        color: var(--text);
      }
      .count span {
        font-size: 0.8rem;
      }
      .count.active {
        border-color: var(--primary);
        box-shadow: 0 0 0 2px rgba(var(--brand-rgb), 0.18);
      }
      .c-create strong {
        color: var(--primary-600);
      }
      .c-update strong {
        color: var(--c-blue);
      }
      .c-error strong {
        color: var(--danger);
      }
      .info {
        margin: 0 0 0.8rem;
      }
      .msg {
        font-size: 0.8rem;
        margin-top: 0.15rem;
      }
      .msg.err {
        color: var(--danger);
      }
      .msg.warn {
        color: var(--warn);
      }
      tr.row-error td {
        background: var(--danger-50);
      }
      .badge.a-CREATE {
        background: var(--primary-100);
        color: var(--primary-600);
      }
      .badge.a-UPDATE {
        background: color-mix(in srgb, var(--c-blue) 14%, transparent);
        color: var(--c-blue);
      }
      .badge.a-ERROR {
        background: var(--danger-100);
        color: var(--danger);
      }
      .import-bar {
        display: flex;
        flex-wrap: wrap;
        gap: 1rem;
        align-items: center;
        justify-content: space-between;
        margin-top: 1rem;
        padding-top: 1rem;
        border-top: 1px solid var(--line);
      }
      .import-bar p {
        margin: 0;
        flex: 1;
        min-width: 240px;
        color: var(--text-2);
      }
      .result {
        display: flex;
        gap: 1rem;
        align-items: flex-start;
      }
      .result > fg-icon {
        flex: none;
        padding: 0.6rem;
        border-radius: 50%;
        background: var(--primary-100);
        color: var(--primary-600);
      }
      .result h2 {
        margin: 0 0 0.3rem;
      }
    `,
  ],
})
export class ProductImportPage {
  readonly auth = inject(Auth);
  private readonly api = inject(Api);
  private readonly notify = inject(Notify);
  private readonly refData = inject(RefData);

  readonly canStock = this.auth.has('STOCK_ADJUST');
  readonly depots = signal<StockLocation[]>([]);
  readonly file = signal<File | null>(null);
  readonly report = signal<ImportReport | null>(null);
  readonly done = signal<ImportReport | null>(null);
  readonly busy = signal<'' | 'preview' | 'apply' | 'template'>('');
  readonly filter = signal<Filter>('all');
  readonly limit = signal(200);

  updateExisting = false;
  createCategories = true;
  depot = '';

  readonly filtered = computed(() => {
    const r = this.report();
    if (!r) return [];
    const f = this.filter();
    return f === 'all' ? r.lines : r.lines.filter((l) => l.action === f);
  });
  readonly shown = computed(() => this.filtered().slice(0, this.limit()));
  readonly hidden = computed(() => this.filtered().length - this.shown().length);
  readonly count = computed(() => {
    const r = this.report();
    return r ? r.toCreate + r.toUpdate : 0;
  });
  readonly canApply = computed(() => {
    const r = this.report();
    return !!r && r.problems.length === 0 && r.toCreate + r.toUpdate > 0;
  });

  constructor() {
    if (this.canStock) {
      this.refData.stockLocations().subscribe({
        next: (d) => {
          const active = d.filter((x) => x.active);
          this.depots.set(active);
          if (active.length === 1) this.depot = active[0].id;
        },
        error: () => undefined,
      });
    }
  }

  summary(d: ImportReport): string {
    const parts = [
      `${d.toCreate} produit${d.toCreate > 1 ? 's' : ''} créé${d.toCreate > 1 ? 's' : ''}`,
    ];
    if (d.toUpdate) parts.push(`${d.toUpdate} mis à jour`);
    if (d.withStock) parts.push(`stock initial enregistré pour ${d.withStock}`);
    if (d.newCategories.length) parts.push(`${d.newCategories.length} catégorie(s) ajoutée(s)`);
    return parts.join(', ') + '.';
  }

  label(a: Action): string {
    return LABELS[a];
  }

  size(n: number): string {
    return n < 1024 * 1024
      ? `${Math.max(1, Math.round(n / 1024))} Ko`
      : `${(n / 1024 / 1024).toFixed(1)} Mo`;
  }

  template(): void {
    this.busy.set('template');
    this.api.download('/products/import/template').subscribe({
      next: (blob) => {
        this.busy.set('');
        const url = URL.createObjectURL(blob);
        const a = document.createElement('a');
        a.href = url;
        a.download = 'modele-produits-fasogestion.xlsx';
        a.click();
        setTimeout(() => URL.revokeObjectURL(url), 10000);
      },
      error: (e) => {
        this.busy.set('');
        this.notify.error(e);
      },
    });
  }

  picked(ev: Event): void {
    const input = ev.target as HTMLInputElement;
    const f = input.files?.[0];
    input.value = ''; // permet de rechoisir le meme fichier apres l'avoir corrige
    if (f) this.choose(f);
  }

  dropped(ev: DragEvent): void {
    ev.preventDefault();
    const f = ev.dataTransfer?.files?.[0];
    if (f) this.choose(f);
  }

  private choose(f: File): void {
    this.file.set(f);
    this.filter.set('all');
    this.limit.set(200);
    this.preview();
  }

  preview(): void {
    const f = this.file();
    if (!f) return;
    this.busy.set('preview');
    this.api.upload<ImportReport>('/products/import/preview', f, this.params()).subscribe({
      next: (r) => {
        this.busy.set('');
        this.report.set(r);
        if (r.errors > 0 && r.toCreate + r.toUpdate === 0) this.filter.set('ERROR');
      },
      error: (e) => {
        this.busy.set('');
        this.report.set(null);
        this.notify.error(e);
      },
    });
  }

  apply(): void {
    const f = this.file();
    if (!f) return;
    this.busy.set('apply');
    this.api.upload<ImportReport>('/products/import', f, this.params()).subscribe({
      next: (r) => {
        this.busy.set('');
        this.refData.invalidate('/categories');
        this.done.set(r);
        this.notify.ok(`${r.toCreate + r.toUpdate} produit(s) importé(s)`);
      },
      error: (e) => {
        this.busy.set('');
        this.notify.error(e);
      },
    });
  }

  restart(): void {
    this.done.set(null);
    this.report.set(null);
    this.file.set(null);
  }

  private params() {
    return {
      updateExisting: this.updateExisting,
      createCategories: this.createCategories,
      stockLocationId: this.canStock ? this.depot : '',
    };
  }
}
