import { Component, inject, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { Api } from '../../core/api';
import { Auth } from '../../core/auth';
import { FORMAT_PIPES } from '../../core/format';
import {
  BackupDrive,
  BackupOverview,
  BackupRestoreResult,
  BackupVerifyResult,
  BackupView,
  ExternalBackup,
} from '../../core/models';
import { Notify } from '../../core/notify';

const KIND_LABELS: Record<string, string> = {
  MANUAL: 'Manuelle',
  AUTO: 'Automatique',
  SAFETY: 'Avant restauration',
  IMPORTED: 'Importée',
};

/**
 * Écran « Sauvegardes » (permission BACKUP_MANAGE) : sauvegarde manuelle, liste, vérification par essai de
 * restauration, copie sur clé USB, import, et restauration guidée (SETTINGS_MANAGE, mot RESTAURER et mot de passe).
 * Les sauvegardes sont faites et gardées sur l'ordinateur principal (le serveur), pas sur ce poste.
 */
@Component({
  selector: 'fg-backups',
  imports: [FormsModule, ...FORMAT_PIPES],
  template: `
    <div class="page-head">
      <h1>Sauvegardes</h1>
      <button type="button" class="btn" (click)="load()" [disabled]="busy()">Actualiser</button>
    </div>

    @if (ov(); as o) {
      @if (!o.tools.ok) {
        <div class="banner error">Sauvegarde impossible sur ce serveur : {{ o.tools.message }}</div>
      }
      @if (o.lastAutomatic && !o.lastAutomatic.ok) {
        <div class="banner error">
          La dernière sauvegarde automatique ({{ o.lastAutomatic.at | dt }}) a échoué :
          {{ o.lastAutomatic.message }}
        </div>
      }

      <div class="two-cols">
        <div class="card">
          <h3>Sauvegarder maintenant</h3>
          <p class="muted small-text">
            Toute la base (ventes, stock, clients, caisse…) est enregistrée dans un seul fichier sur
            l'ordinateur principal. Les autres postes peuvent continuer à travailler.
          </p>
          <label
            >Note (facultatif)
            <input
              name="label"
              [(ngModel)]="label"
              maxlength="200"
              placeholder="ex. avant inventaire de fin de mois"
          /></label>
          <div class="actions-row">
            <button
              type="button"
              class="btn primary"
              (click)="create()"
              [disabled]="busy() || !o.tools.ok"
            >
              {{ working() === 'create' ? 'Sauvegarde en cours…' : 'Sauvegarder maintenant' }}
            </button>
          </div>
        </div>

        <div class="card">
          <h3>Sauvegarde automatique</h3>
          <div class="kv">
            <div>
              <span>Quand</span><strong>{{ scheduleText(o.scheduleText) }}</strong>
            </div>
            <div>
              <span>Conservées</span><strong>{{ o.keepAutomatic }} dernières</strong>
            </div>
            <div>
              <span>Dernière</span><strong>{{ lastAuto() ? (lastAuto()! | dt) : 'aucune' }}</strong>
            </div>
            <div>
              <span>Copie automatique</span><strong>{{ o.mirrorDirectory ?? 'non' }}</strong>
            </div>
          </div>
          <p class="muted small-text">
            Dossier : <code>{{ o.directory }}</code><br />
            Si l'ordinateur est éteint à l'heure prévue, la sauvegarde est faite au démarrage
            suivant. Réglages : fichier application-local.yml (voir le guide des sauvegardes).
          </p>
        </div>
      </div>

      <div class="card table-wrap">
        <table class="table">
          <thead>
            <tr>
              <th>Date</th>
              <th>Type</th>
              <th>Contenu</th>
              <th>Taille</th>
              <th></th>
            </tr>
          </thead>
          <tbody>
            @for (b of o.backups; track b.name) {
              <tr>
                <td>
                  <strong>{{ b.createdAt ? (b.createdAt | dt) : '?' }}</strong>
                  @if (b.label) {
                    <div class="small-text">{{ b.label }}</div>
                  }
                  <div class="muted small-text file-name">{{ b.name }}</div>
                </td>
                <td>
                  <span class="badge" [class]="'badge k-' + b.kind">{{ kind(b.kind) }}</span>
                  @if (b.createdBy) {
                    <div class="muted small-text">par {{ b.createdBy }}</div>
                  }
                </td>
                <td class="small-text">
                  @if (b.problem) {
                    <span class="danger">{{ b.problem }}</span>
                  } @else {
                    {{ b.tables }} tables, {{ b.rows }} lignes
                    @if (verified()[b.name]; as v) {
                      <div [class.ok]="v.ok" [class.danger]="!v.ok">
                        {{ v.ok ? '✔ Vérifiée' : '✘ ' + v.message }}
                      </div>
                    }
                  }
                </td>
                <td class="nowrap">{{ size(b.size) }}</td>
                <td class="row-actions">
                  <button
                    type="button"
                    class="btn small"
                    (click)="verify(b)"
                    [disabled]="busy() || !!b.problem"
                    title="Rejoue entièrement la sauvegarde puis annule : prouve qu'elle se restaure"
                  >
                    {{ working() === 'verify:' + b.name ? 'Vérification…' : 'Vérifier' }}
                  </button>
                  <button type="button" class="btn small" (click)="openCopy(b)" [disabled]="busy()">
                    Copier sur clé USB
                  </button>
                  <button type="button" class="btn small" (click)="download(b)" [disabled]="busy()">
                    Télécharger
                  </button>
                  @if (canRestore) {
                    <button
                      type="button"
                      class="btn small danger-btn"
                      (click)="openRestore(b)"
                      [disabled]="busy() || !b.restorable"
                    >
                      Restaurer…
                    </button>
                  }
                  <button
                    type="button"
                    class="btn small ghost"
                    (click)="remove(b)"
                    [disabled]="busy()"
                    title="Supprimer"
                  >
                    Supprimer
                  </button>
                </td>
              </tr>
            } @empty {
              <tr>
                <td colspan="5" class="empty">
                  Aucune sauvegarde pour l'instant. Faites-en une maintenant.
                </td>
              </tr>
            }
          </tbody>
        </table>
      </div>

      <div class="card">
        <h3>Récupérer une sauvegarde (clé USB, autre ordinateur)</h3>
        <p class="muted small-text">
          Branchez la clé sur l'ordinateur principal, choisissez-la, puis importez la sauvegarde.
          Vous pourrez ensuite la vérifier et la restaurer.
        </p>
        <div class="inline-fields">
          <select name="srcDrive" [(ngModel)]="sourcePath" (focus)="loadDrives()">
            <option value="">— Choisir un lecteur —</option>
            @for (d of drives(); track d.path) {
              <option [value]="d.path">{{ driveLabel(d) }}</option>
            }
          </select>
          <input
            class="grow"
            name="srcPath"
            [(ngModel)]="sourcePath"
            placeholder="ou un dossier, ex. E:\\ ou D:\\Sauvegardes"
          />
          <button
            type="button"
            class="btn"
            (click)="findExternal()"
            [disabled]="!sourcePath || busy()"
          >
            Chercher
          </button>
        </div>
        @if (external(); as list) {
          @for (e of list; track e.path) {
            <div class="ext-line">
              <div class="grow">
                <strong>{{ e.createdAt ? (e.createdAt | dt) : e.name }}</strong>
                <span class="muted small-text"> · {{ e.name }} · {{ size(e.size) }}</span>
                @if (e.problem) {
                  <div class="danger small-text">{{ e.problem }}</div>
                } @else if (!e.sameCompany) {
                  <div class="danger small-text">Sauvegarde d'une autre entreprise.</div>
                }
              </div>
              <button
                type="button"
                class="btn small"
                (click)="importExternal(e)"
                [disabled]="busy() || !!e.problem || !e.sameCompany"
              >
                Importer
              </button>
            </div>
          } @empty {
            <p class="muted">Aucune sauvegarde FasoGestion (.fgbak) trouvée à cet endroit.</p>
          }
        }
        <p class="small-text upload">
          Ou envoyer un fichier .fgbak depuis cet appareil :
          <input type="file" accept=".fgbak" (change)="upload($event)" [disabled]="busy()" />
        </p>
      </div>
    } @else {
      <p class="muted">Chargement…</p>
    }

    @if (copyOf(); as b) {
      <div class="modal-back">
        <div class="modal" role="dialog" aria-label="Copier sur clé USB">
          <h3>Copier sur une clé USB</h3>
          <p class="small-text">
            {{ b.createdAt | dt }} · {{ size(b.size) }}<br />
            <span class="muted"
              >La clé doit être branchée sur l'ordinateur principal (le serveur FasoGestion). La
              copie est relue pour vérifier qu'elle est identique.</span
            >
          </p>
          @for (d of drives(); track d.path) {
            <label class="radio">
              <input type="radio" name="dest" [value]="d.path" [(ngModel)]="destination" />
              {{ driveLabel(d) }}
            </label>
          } @empty {
            <p class="muted small-text">Aucune clé USB détectée. Indiquez un dossier :</p>
          }
          <label
            >Dossier de destination
            <input name="destPath" [(ngModel)]="destination" placeholder="ex. E:\\" />
          </label>
          <div class="modal-actions">
            <button type="button" class="btn ghost" (click)="copyOf.set(null)">Annuler</button>
            <button type="button" class="btn" (click)="loadDrives()">
              Actualiser les lecteurs
            </button>
            <button
              type="button"
              class="btn primary"
              (click)="copy(b)"
              [disabled]="!destination || busy()"
            >
              {{ working() === 'copy' ? 'Copie…' : 'Copier' }}
            </button>
          </div>
        </div>
      </div>
    }

    @if (restoreOf(); as b) {
      <div class="modal-back">
        <div class="modal" role="dialog" aria-label="Restaurer une sauvegarde">
          <h3>Restaurer une sauvegarde</h3>
          @if (step() === 1) {
            <div class="banner warn">
              Toutes les données actuelles seront remplacées par celles du
              <strong>{{ b.createdAt | dt }}</strong>. Ce qui a été saisi depuis (ventes, achats,
              paiements, utilisateurs…) disparaîtra.
            </div>
            <ul class="small-text">
              <li>Une sauvegarde « avant restauration » de l'état actuel est faite d'abord.</li>
              <li>
                Les autres postes sont bloqués pendant l'opération (quelques secondes à minutes).
              </li>
              <li>Si quoi que ce soit échoue, rien n'est modifié.</li>
              <li>Après la restauration, tout le monde doit se reconnecter.</li>
            </ul>
            <p class="small-text">
              {{ b.tables }} tables, {{ b.rows }} lignes
              @if (b.label) {
                · {{ b.label }}
              }
            </p>
            <div class="modal-actions">
              <button type="button" class="btn ghost" (click)="restoreOf.set(null)">Annuler</button>
              <button type="button" class="btn primary" (click)="step.set(2)">Continuer</button>
            </div>
          } @else {
            <form (ngSubmit)="restore(b)" #rf="ngForm">
              <label
                >Tapez <strong>RESTAURER</strong> pour confirmer
                <input name="confirm" [(ngModel)]="confirmWord" required autocomplete="off" />
              </label>
              <label
                >Votre mot de passe
                <input
                  name="pw"
                  type="password"
                  [(ngModel)]="password"
                  required
                  autocomplete="current-password"
                />
              </label>
              <div class="modal-actions">
                <button
                  type="button"
                  class="btn ghost"
                  (click)="restoreOf.set(null)"
                  [disabled]="busy()"
                >
                  Annuler
                </button>
                <button
                  type="submit"
                  class="btn primary danger-bg"
                  [disabled]="
                    rf.invalid || confirmWord.trim().toUpperCase() !== 'RESTAURER' || busy()
                  "
                >
                  {{ working() === 'restore' ? 'Restauration en cours…' : 'Restaurer maintenant' }}
                </button>
              </div>
            </form>
          }
        </div>
      </div>
    }
  `,
  styles: `
    .row-actions {
      display: flex;
      flex-wrap: wrap;
      gap: 0.3rem;
      justify-content: flex-end;
    }
    .file-name {
      word-break: break-all;
    }
    .nowrap {
      white-space: nowrap;
    }
    .badge.k-AUTO {
      background: var(--green-light);
      color: var(--green);
    }
    .badge.k-SAFETY {
      background: var(--amber-light);
      color: var(--amber);
    }
    .ext-line {
      display: flex;
      align-items: center;
      gap: 0.5rem;
      padding: 0.5rem 0;
      border-bottom: 1px solid var(--line);
    }
    .radio {
      display: flex;
      align-items: center;
      gap: 0.5rem;
      margin: 0.3rem 0;
    }
    .upload {
      margin-top: 1rem;
    }
    .danger-bg {
      background: var(--red);
      border-color: var(--red);
    }
    label {
      display: flex;
      flex-direction: column;
      gap: 0.25rem;
      margin-bottom: 0.6rem;
    }
    .radio {
      flex-direction: row;
    }
  `,
})
export class BackupsPage {
  private readonly api = inject(Api);
  private readonly auth = inject(Auth);
  private readonly notify = inject(Notify);

  readonly canRestore = this.auth.has('SETTINGS_MANAGE');
  readonly ov = signal<BackupOverview | null>(null);
  readonly working = signal<string | null>(null);
  readonly busy = () => this.working() !== null;
  readonly verified = signal<Record<string, BackupVerifyResult>>({});
  readonly drives = signal<BackupDrive[]>([]);
  readonly external = signal<ExternalBackup[] | null>(null);
  readonly copyOf = signal<BackupView | null>(null);
  readonly restoreOf = signal<BackupView | null>(null);
  readonly step = signal(1);

  label = '';
  destination = '';
  sourcePath = '';
  confirmWord = '';
  password = '';

  constructor() {
    this.load();
  }

  load(): void {
    this.api.get<BackupOverview>('/backups').subscribe({
      next: (o) => this.ov.set(o),
      error: (e) => this.notify.error(e),
    });
  }

  lastAuto(): string | null {
    return this.ov()?.backups.find((b) => b.kind === 'AUTO')?.createdAt ?? null;
  }

  kind(k: string): string {
    return KIND_LABELS[k] ?? k;
  }

  scheduleText(t: string): string {
    return t.replace(' a ', ' à ').replace('desactivee', 'désactivée');
  }

  size(bytes: number): string {
    if (bytes < 1024 * 1024) return `${Math.max(1, Math.round(bytes / 1024))} Ko`;
    if (bytes < 1024 * 1024 * 1024)
      return `${(bytes / 1024 / 1024).toFixed(1).replace('.', ',')} Mo`;
    return `${(bytes / 1024 / 1024 / 1024).toFixed(2).replace('.', ',')} Go`;
  }

  driveLabel(d: BackupDrive): string {
    const name = d.label ? `${d.label} ` : '';
    const kind = d.removable ? 'clé USB' : 'disque';
    return `${d.path} ${name}(${kind}, ${this.size(d.freeBytes)} libres)`;
  }

  create(): void {
    this.run('create', this.api.post<BackupView>('/backups', { label: this.label }), (b) => {
      this.label = '';
      this.notify.ok(`Sauvegarde faite : ${b.tables} tables, ${this.size(b.size)}.`);
      this.load();
    });
  }

  verify(b: BackupView): void {
    this.notify.info('Vérification : les autres postes attendent quelques secondes.');
    this.run(
      'verify:' + b.name,
      this.api.post<BackupVerifyResult>(`/backups/${enc(b.name)}/verify`),
      (v) => {
        this.verified.update((m) => ({ ...m, [b.name]: v }));
        if (v.ok) this.notify.ok('Sauvegarde vérifiée : elle se restaure correctement.');
        else this.notify.error(v.message);
      },
    );
  }

  loadDrives(): void {
    this.api.get<BackupDrive[]>('/backups/drives').subscribe({
      next: (d) => {
        this.drives.set(d);
        if (!this.destination && d.length)
          this.destination = (d.find((x) => x.removable) ?? d[0]).path;
      },
      error: (e) => this.notify.error(e),
    });
  }

  openCopy(b: BackupView): void {
    this.destination = '';
    this.copyOf.set(b);
    this.loadDrives();
  }

  copy(b: BackupView): void {
    this.run(
      'copy',
      this.api.post<{ path: string; size: number }>(`/backups/${enc(b.name)}/copy`, {
        destination: this.destination,
      }),
      (r) => {
        this.copyOf.set(null);
        this.notify.ok(`Copiée et relue : ${r.path}`);
      },
    );
  }

  download(b: BackupView): void {
    this.run('download', this.api.download(`/backups/${enc(b.name)}/download`), (blob) => {
      const url = URL.createObjectURL(blob);
      const a = document.createElement('a');
      a.href = url;
      a.download = b.name;
      a.click();
      setTimeout(() => URL.revokeObjectURL(url), 10000);
    });
  }

  findExternal(): void {
    this.external.set(null);
    this.api.get<ExternalBackup[]>('/backups/external', { path: this.sourcePath }).subscribe({
      next: (l) => this.external.set(l),
      error: (e) => this.notify.error(e),
    });
  }

  importExternal(e: ExternalBackup): void {
    this.run('import', this.api.post<BackupView>('/backups/import', { path: e.path }), (b) => {
      this.notify.ok(`Sauvegarde importée : ${b.name}. Vérifiez-la avant de la restaurer.`);
      this.load();
    });
  }

  upload(ev: Event): void {
    const input = ev.target as HTMLInputElement;
    const file = input.files?.[0];
    if (!file) return;
    this.run(
      'upload',
      this.api.upload<BackupView>('/backups/upload', file),
      (b) => {
        input.value = '';
        this.notify.ok(`Sauvegarde reçue : ${b.name}. Vérifiez-la avant de la restaurer.`);
        this.load();
      },
      () => (input.value = ''),
    );
  }

  openRestore(b: BackupView): void {
    this.step.set(1);
    this.confirmWord = '';
    this.password = '';
    this.restoreOf.set(b);
  }

  restore(b: BackupView): void {
    const body = { confirmation: this.confirmWord, password: this.password };
    this.run(
      'restore',
      this.api.post<BackupRestoreResult>(`/backups/${enc(b.name)}/restore`, body),
      (r) => {
        this.password = '';
        this.restoreOf.set(null);
        this.auth.logout();
        this.auth.notice.set(
          `Base restaurée (sauvegarde du ${new Date(b.createdAt ?? '').toLocaleString('fr-FR')}). ` +
            `L'état d'avant est gardé dans « ${r.safetyBackup} ». Reconnectez-vous.`,
        );
      },
      () => (this.password = ''),
    );
  }

  remove(b: BackupView): void {
    const when = b.createdAt ? new Date(b.createdAt).toLocaleString('fr-FR') : b.name;
    if (!confirm(`Supprimer définitivement la sauvegarde du ${when} ?`)) return;
    this.run('delete', this.api.delete(`/backups/${enc(b.name)}`), () => {
      this.notify.ok('Sauvegarde supprimée.');
      this.load();
    });
  }

  private run<T>(
    what: string,
    obs: import('rxjs').Observable<T>,
    ok: (v: T) => void,
    failed?: () => void,
  ): void {
    this.working.set(what);
    obs.subscribe({
      next: (v) => {
        this.working.set(null);
        ok(v);
      },
      error: (e) => {
        this.working.set(null);
        failed?.();
        this.notify.error(e);
      },
    });
  }
}

function enc(name: string): string {
  return encodeURIComponent(name);
}
