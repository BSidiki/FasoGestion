import { HttpClient, HttpParams } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';

export type Params = Record<string, string | number | boolean | null | undefined>;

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

  delete<T = void>(path: string): Observable<T> {
    return this.http.delete<T>('/api' + path);
  }

  /** Envoi d'un fichier (multipart/form-data, champ "file"). */
  upload<T>(path: string, file: File, params?: Params): Observable<T> {
    const form = new FormData();
    form.append('file', file, file.name);
    return this.http.post<T>('/api' + path, form, { params: toParams(params) });
  }

  /** Telechargement d'un fichier avec le jeton (un simple lien n'enverrait pas l'en-tete Authorization). */
  download(path: string, params?: Params): Observable<Blob> {
    return this.http.get('/api' + path, { responseType: 'blob', params: toParams(params) });
  }
}

function toParams(params?: Params): HttpParams {
  let p = new HttpParams();
  for (const [k, v] of Object.entries(params ?? {})) {
    if (v !== null && v !== undefined && v !== '') p = p.set(k, String(v));
  }
  return p;
}
