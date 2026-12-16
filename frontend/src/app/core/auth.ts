import { Injectable, computed, inject, signal } from '@angular/core';
import { Router } from '@angular/router';
import { Observable, tap } from 'rxjs';
import { Api } from './api';
import { LoginResult, Me } from './models';
import { RefData } from './refdata';

export interface Session {
  token: string;
  expiresAt: string;
  userId: string;
  storeId: string;
  username: string;
  storeCode: string;
  permissions: string[];
}

const KEY = 'fasogestion.session';
const LAST_STORE = 'fasogestion.storeCode';

/**
 * Session de l'utilisateur : jeton JWT garde dans le navigateur de ce poste. Les permissions servent
 * seulement a masquer les menus ; le serveur les verifie a chaque requete.
 */
@Injectable({ providedIn: 'root' })
export class Auth {
  private readonly api = inject(Api);
  private readonly router = inject(Router);
  private readonly refData = inject(RefData);
  private readonly state = signal<Session | null>(read());

  readonly session = this.state.asReadonly();
  readonly loggedIn = computed(() => this.state() !== null);
  readonly username = computed(() => this.state()?.username ?? '');
  /** Message a afficher sur l'ecran de connexion (session expiree...). */
  readonly notice = signal<string | null>(null);

  get token(): string | null {
    const s = this.state();
    if (!s) return null;
    if (new Date(s.expiresAt).getTime() <= Date.now()) {
      this.clear('Votre session a expiré. Reconnectez-vous.');
      return null;
    }
    return s.token;
  }

  lastStoreCode(): string {
    return localStorage.getItem(LAST_STORE) ?? '';
  }

  login(storeCode: string, username: string, password: string): Observable<LoginResult> {
    return this.api.post<LoginResult>('/auth/login', { storeCode, username, password }).pipe(
      tap((r) => {
        const s: Session = { ...r, storeCode: storeCode.trim().toUpperCase() };
        localStorage.setItem(KEY, JSON.stringify(s));
        localStorage.setItem(LAST_STORE, s.storeCode);
        this.notice.set(null);
        this.refData.invalidate();
        this.state.set(s);
      }),
    );
  }

  /** Relit les permissions (un administrateur a pu les changer depuis la connexion). */
  refresh(): void {
    if (!this.token) return;
    this.api.get<Me>('/auth/me').subscribe({
      next: (me) => {
        const s = this.state();
        if (!s) return;
        const updated = { ...s, permissions: me.permissions };
        localStorage.setItem(KEY, JSON.stringify(updated));
        this.state.set(updated);
      },
      error: () => undefined,
    });
  }

  has(...permissions: string[]): boolean {
    const mine = this.state()?.permissions ?? [];
    return permissions.length === 0 || permissions.some((p) => mine.includes(p));
  }

  logout(): void {
    this.clear(null);
  }

  /** Jeton refuse par le serveur (expire, compte desactive...). */
  expired(): void {
    this.clear('Votre session a expiré ou votre compte a été modifié. Reconnectez-vous.');
  }

  private clear(message: string | null): void {
    localStorage.removeItem(KEY);
    this.refData.invalidate();
    this.refData.license.set(null);
    this.state.set(null);
    this.notice.set(message);
    this.router.navigateByUrl('/connexion');
  }
}

function read(): Session | null {
  try {
    const raw = localStorage.getItem(KEY);
    if (!raw) return null;
    const s = JSON.parse(raw) as Session;
    return new Date(s.expiresAt).getTime() > Date.now() ? s : null;
  } catch {
    return null;
  }
}
