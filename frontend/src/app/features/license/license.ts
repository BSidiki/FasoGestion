import { Component, inject, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { Api } from '../../core/api';
import { Auth } from '../../core/auth';
import { FORMAT_PIPES } from '../../core/format';
import { LicenseStatus } from '../../core/models';
import { Notify } from '../../core/notify';
import { RefData } from '../../core/refdata';

/**
 * Écran « Licence » : état de l'abonnement, code d'installation à envoyer au fournisseur, et saisie de la clé
 * reçue en retour (réservée aux administrateurs, permission SETTINGS_MANAGE).
 */
@Component({
  selector: 'fg-license',
  imports: [FormsModule, ...FORMAT_PIPES],
  template: `
    <h1>Licence</h1>
    @if (refData.license(); as l) {
      @if (l.testKey) {
        <div class="banner warn">
          Clés de TEST : ce serveur accepte les clés fabriquées avec la clé de test du dépôt. À
          remplacer par la clé publique de l'éditeur avant une installation chez un client
          (docs/LICENCE.md).
        </div>
      }
      <div class="two-cols">
        <div class="card">
          <h3>Mon abonnement</h3>
          <div class="kv">
            <div>
              <span>Entreprise</span><strong>{{ l.storeName }} ({{ l.storeCode }})</strong>
            </div>
            <div>
              <span>État</span><strong [class.danger]="!l.canSell">{{ l.state | label }}</strong>
            </div>
            @if (l.planCode) {
              <div>
                <span>Formule</span
                ><strong
                  >{{ l.planName ?? l.planCode
                  }}{{
                    l.billingPeriod === 'YEARLY'
                      ? ' · annuelle'
                      : l.billingPeriod === 'MONTHLY'
                        ? ' · mensuelle'
                        : ''
                  }}</strong
                >
              </div>
            }
            @if (l.endsAt) {
              <div>
                <span>Valable jusqu'au</span><strong>{{ lastDay(l) | dt: true }}</strong>
              </div>
            }
            @if (l.restrictedFrom && l.state !== 'ACTIVE') {
              <div>
                <span>Ventes bloquées à partir du</span
                ><strong>{{ l.restrictedFrom | dt: true }}</strong>
              </div>
            }
            @if (l.planCode) {
              <div>
                <span>Utilisateurs max.</span><strong>{{ l.maxUsers ?? 'illimité' }}</strong>
              </div>
              <div>
                <span>Boutiques max.</span><strong>{{ l.maxLocations ?? 'illimité' }}</strong>
              </div>
            }
            @if (l.licenseSerial) {
              <div>
                <span>Numéro de clé</span><strong>{{ l.licenseSerial }}</strong>
              </div>
            }
          </div>
          @if (l.state === 'NONE') {
            <p class="muted">
              Aucune licence : le catalogue, les ventes et les achats sont bloqués. Demandez une clé
              à votre fournisseur.
            </p>
          }
        </div>

        <div class="card">
          <h3>Obtenir une clé</h3>
          <p>
            Envoyez ce <strong>code d'installation</strong> à votre fournisseur FasoGestion, avec la
            formule voulue. Il vous renverra une clé faite pour votre entreprise seulement.
          </p>
          <p class="install-code">{{ l.installationCode }}</p>
          <button type="button" class="btn small" (click)="copy(l.installationCode)">
            Copier le code
          </button>
        </div>
      </div>

      @if (auth.has('SETTINGS_MANAGE')) {
        <form class="card" (ngSubmit)="activate()" #f="ngForm">
          <h3>Enregistrer une clé</h3>
          <label
            >Collez la clé reçue (elle commence par FG1.)
            <textarea
              name="key"
              rows="4"
              [(ngModel)]="key"
              required
              spellcheck="false"
              autocomplete="off"
              placeholder="FG1.eyJ2Ijox…"
            ></textarea>
          </label>
          <button type="submit" class="btn primary" [disabled]="f.invalid || busy()">
            Enregistrer la clé
          </button>
          <p class="muted small-text">
            Fonctionne sans Internet : la clé est vérifiée sur cet ordinateur.
          </p>
        </form>
      } @else {
        <p class="muted">Seul un administrateur peut enregistrer une clé de licence.</p>
      }
    } @else {
      <p class="muted">Chargement…</p>
    }
  `,
  styles: `
    .install-code {
      font-family: ui-monospace, Consolas, monospace;
      font-size: 1.05rem;
      font-weight: 600;
      background: var(--bg, #f4f6f4);
      border: 1px dashed var(--border);
      border-radius: 6px;
      padding: 0.6rem;
      word-break: break-all;
      user-select: all;
    }
    textarea {
      font-family: ui-monospace, Consolas, monospace;
      font-size: 0.85rem;
      width: 100%;
    }
  `,
})
export class LicensePage {
  readonly auth = inject(Auth);
  readonly refData = inject(RefData);
  private readonly api = inject(Api);
  private readonly notify = inject(Notify);
  readonly busy = signal(false);
  key = '';

  constructor() {
    this.refData.loadLicense().subscribe({ error: (e) => this.notify.error(e) });
  }

  /** endsAt est exclusif (lendemain 00:00) : on affiche le dernier jour inclus. */
  lastDay(l: LicenseStatus): string | null {
    if (!l.endsAt) return null;
    return new Date(new Date(l.endsAt).getTime() - 1000).toISOString();
  }

  copy(text: string): void {
    navigator.clipboard?.writeText(text).then(
      () => this.notify.ok('Code copié.'),
      () => this.notify.ok('Sélectionnez le code et copiez-le (Ctrl+C).'),
    );
  }

  activate(): void {
    this.busy.set(true);
    this.api.post<LicenseStatus>('/license/activate', { key: this.key }).subscribe({
      next: (l) => {
        this.busy.set(false);
        this.key = '';
        this.refData.license.set(l);
        this.notify.ok(`Licence enregistrée : formule ${l.planName ?? l.planCode}.`);
      },
      error: (e) => {
        this.busy.set(false);
        this.notify.error(e);
      },
    });
  }
}
