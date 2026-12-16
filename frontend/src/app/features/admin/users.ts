import { Component, inject, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { Api } from '../../core/api';
import { FORMAT_PIPES } from '../../core/format';
import { AppUser, PermissionDef, Role, StoreLocation } from '../../core/models';
import { Notify } from '../../core/notify';
import { RefData } from '../../core/refdata';

interface UserForm {
  id?: string;
  username: string;
  password: string;
  firstName: string | null;
  lastName: string | null;
  phone: string | null;
  email: string | null;
  active: boolean;
  roleIds: string[];
  storeLocationIds: string[];
}

interface RoleForm {
  id?: string;
  code: string;
  name: string;
  description: string | null;
  permissions: string[];
  systemRole: boolean;
}

@Component({
  selector: 'fg-users',
  imports: [FormsModule, ...FORMAT_PIPES],
  template: `
    <div class="page-head">
      <h1>Utilisateurs et rôles</h1>
      <div class="actions-row">
        <button type="button" class="btn" (click)="newRole()">Nouveau rôle</button>
        <button type="button" class="btn primary" (click)="newUser()">Nouvel utilisateur</button>
      </div>
    </div>

    @if (uf(); as f) {
      <form class="card form-grid" (ngSubmit)="saveUser()" #ufm="ngForm">
        <h3 class="full">{{ f.id ? 'Modifier ' + f.username : 'Nouvel utilisateur' }}</h3>
        @if (!f.id) {
          <label>Identifiant * <input name="u" [(ngModel)]="f.username" required pattern="[A-Za-z0-9._-]+" maxlength="80" autocapitalize="none" /></label>
          <label>Mot de passe * (8 caractères au moins) <input name="p" type="password" [(ngModel)]="f.password" required minlength="8" autocomplete="new-password" /></label>
        }
        <label>Prénom <input name="fn" [(ngModel)]="f.firstName" maxlength="100" /></label>
        <label>Nom <input name="ln" [(ngModel)]="f.lastName" maxlength="100" /></label>
        <label>Téléphone <input name="ph" type="tel" [(ngModel)]="f.phone" maxlength="30" /></label>
        <label>E-mail <input name="em" type="email" [(ngModel)]="f.email" maxlength="160" /></label>
        @if (f.id) { <label class="check"><input type="checkbox" name="act" [(ngModel)]="f.active" /> Compte actif</label> }
        <fieldset class="full">
          <legend>Rôles</legend>
          @for (r of roles(); track r.id) {
            <label class="check"><input type="checkbox" [checked]="f.roleIds.includes(r.id)" (change)="toggle(f.roleIds, r.id)" /> {{ r.name }}</label>
          }
        </fieldset>
        @if (stores().length > 1) {
          <fieldset class="full">
            <legend>Boutiques autorisées (aucune cochée = toutes)</legend>
            @for (s of stores(); track s.id) {
              <label class="check"><input type="checkbox" [checked]="f.storeLocationIds.includes(s.id)" (change)="toggle(f.storeLocationIds, s.id)" /> {{ s.name }}</label>
            }
          </fieldset>
        }
        <div class="full actions-row">
          <button type="submit" class="btn primary" [disabled]="ufm.invalid">Enregistrer</button>
          @if (f.id) { <button type="button" class="btn" (click)="resetPassword(f.id, f.username)">Nouveau mot de passe</button> }
          <button type="button" class="btn ghost" (click)="uf.set(null)">Fermer</button>
        </div>
      </form>
    }

    @if (rf(); as f) {
      <form class="card form-grid" (ngSubmit)="saveRole()" #rfm="ngForm">
        <h3 class="full">{{ f.id ? 'Modifier le rôle ' + f.name : 'Nouveau rôle' }}</h3>
        <label>Code * <input name="c" [(ngModel)]="f.code" required pattern="[A-Za-z0-9_-]+" maxlength="40" [disabled]="f.systemRole" /></label>
        <label>Nom * <input name="n" [(ngModel)]="f.name" required maxlength="100" /></label>
        <label class="full">Description <input name="d" [(ngModel)]="f.description" maxlength="500" /></label>
        <fieldset class="full perms">
          <legend>Permissions</legend>
          @for (p of permissions(); track p.code) {
            <label class="check"><input type="checkbox" [checked]="f.permissions.includes(p.code)" (change)="toggle(f.permissions, p.code)" /> {{ p.name }}</label>
          }
        </fieldset>
        <div class="full actions-row">
          <button type="submit" class="btn primary" [disabled]="rfm.invalid">Enregistrer</button>
          <button type="button" class="btn ghost" (click)="rf.set(null)">Fermer</button>
        </div>
      </form>
    }

    <h3>Utilisateurs</h3>
    <div class="table-wrap card">
      <table class="table">
        <thead><tr><th>Identifiant</th><th>Nom</th><th>Rôles</th><th class="hide-sm">Dernière connexion</th><th></th></tr></thead>
        <tbody>
          @for (u of users(); track u.id) {
            <tr [class.inactive]="!u.active">
              <td>{{ u.username }}@if (!u.active) { <span class="muted"> (désactivé)</span> }</td>
              <td>{{ u.firstName }} {{ u.lastName }}</td>
              <td>{{ roleNames(u) }}</td>
              <td class="hide-sm">{{ u.lastLoginAt | dt }}</td>
              <td class="num"><button type="button" class="btn small" (click)="editUser(u)">Modifier</button></td>
            </tr>
          }
        </tbody>
      </table>
    </div>

    <h3>Rôles</h3>
    <div class="table-wrap card">
      <table class="table">
        <thead><tr><th>Rôle</th><th class="num">Utilisateurs</th><th class="num">Permissions</th><th></th></tr></thead>
        <tbody>
          @for (r of roles(); track r.id) {
            <tr>
              <td>{{ r.name }} <span class="muted">({{ r.code }})</span></td>
              <td class="num">{{ r.userCount }}</td>
              <td class="num">{{ r.permissions.length }}</td>
              <td class="num"><button type="button" class="btn small" (click)="editRole(r)">Modifier</button></td>
            </tr>
          }
        </tbody>
      </table>
    </div>
  `,
})
export class UsersPage {
  private readonly api = inject(Api);
  private readonly notify = inject(Notify);
  readonly users = signal<AppUser[]>([]);
  readonly roles = signal<Role[]>([]);
  readonly permissions = signal<PermissionDef[]>([]);
  readonly stores = signal<StoreLocation[]>([]);
  readonly uf = signal<UserForm | null>(null);
  readonly rf = signal<RoleForm | null>(null);

  constructor() {
    inject(RefData).storeLocations().subscribe((s) => this.stores.set(s));
    this.api.get<PermissionDef[]>('/permissions').subscribe((p) => this.permissions.set(p));
    this.load();
  }

  load(): void {
    this.api.get<AppUser[]>('/users').subscribe({ next: (u) => this.users.set(u), error: (e) => this.notify.error(e) });
    this.api.get<Role[]>('/roles').subscribe({ next: (r) => this.roles.set(r), error: (e) => this.notify.error(e) });
  }

  roleNames(u: AppUser): string {
    return u.roles.map((r) => r.name).join(', ');
  }

  toggle(list: string[], v: string): void {
    const i = list.indexOf(v);
    if (i >= 0) list.splice(i, 1);
    else list.push(v);
  }

  newUser(): void {
    this.rf.set(null);
    const vendeur = this.roles().find((r) => r.code === 'VENDEUR');
    this.uf.set({ username: '', password: '', firstName: null, lastName: null, phone: null, email: null, active: true, roleIds: vendeur ? [vendeur.id] : [], storeLocationIds: [] });
  }

  editUser(u: AppUser): void {
    this.rf.set(null);
    this.uf.set({ ...u, password: '', roleIds: u.roles.map((r) => r.id), storeLocationIds: [...u.storeLocationIds] });
  }

  saveUser(): void {
    const f = this.uf();
    if (!f) return;
    const common = { firstName: f.firstName || null, lastName: f.lastName || null, phone: f.phone || null, email: f.email || null, roleIds: f.roleIds, storeLocationIds: f.storeLocationIds };
    const req = f.id
      ? this.api.put(`/users/${f.id}`, { ...common, active: f.active })
      : this.api.post('/users', { ...common, username: f.username.trim(), password: f.password });
    req.subscribe({
      next: () => {
        this.uf.set(null);
        this.notify.ok('Utilisateur enregistré.');
        this.load();
      },
      error: (e) => this.notify.error(e),
    });
  }

  resetPassword(id: string, username: string): void {
    const pw = prompt(`Nouveau mot de passe pour ${username} (8 caractères au moins) :`);
    if (!pw) return;
    if (pw.length < 8) {
      this.notify.error('Le mot de passe doit faire au moins 8 caractères.');
      return;
    }
    this.api.post(`/users/${id}/password`, { newPassword: pw }).subscribe({
      next: () => this.notify.ok('Mot de passe changé. Communiquez-le à l’utilisateur.'),
      error: (e) => this.notify.error(e),
    });
  }

  newRole(): void {
    this.uf.set(null);
    this.rf.set({ code: '', name: '', description: null, permissions: [], systemRole: false });
  }

  editRole(r: Role): void {
    this.uf.set(null);
    this.rf.set({ id: r.id, code: r.code, name: r.name, description: r.description, permissions: [...r.permissions], systemRole: r.systemRole });
  }

  saveRole(): void {
    const f = this.rf();
    if (!f) return;
    const body = { code: f.code, name: f.name, description: f.description || null, permissions: f.permissions };
    (f.id ? this.api.put(`/roles/${f.id}`, body) : this.api.post('/roles', body)).subscribe({
      next: () => {
        this.rf.set(null);
        this.notify.ok('Rôle enregistré.');
        this.load();
      },
      error: (e) => this.notify.error(e),
    });
  }
}
