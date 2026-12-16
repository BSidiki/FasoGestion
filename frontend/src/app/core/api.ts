import { HttpClient, HttpParams } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';

type Params = Record<string, string | number | boolean | null | undefined>;

/**
 * Acces a l'API. Les adresses sont relatives (/api/...) : en developpement, le serveur Angular les
 * transmet au backend (proxy.conf.json) ; aucune adresse Internet n'est utilisee.
 */
@Injectable({ providedIn: 'root' })
export class Api {
  private readonly http = inject(HttpClient);

  get<T>(path: string, params?: Params): Observable<T> {
    return this.http.get<T>('/api' + path, { params: toParams(params) });
  }

  post<T>(path: string, body: unknown = {}): Observable<T> {
    return this.http.post<T>('/api' + path, body);
  }

  put<T>(path: string, body: unknown): Observable<T> {
    return this.http.put<T>('/api' + path, body);
  }
}

function toParams(params?: Params): HttpParams {
  let p = new HttpParams();
  for (const [k, v] of Object.entries(params ?? {})) {
    if (v !== null && v !== undefined && v !== '') p = p.set(k, String(v));
  }
  return p;
}
