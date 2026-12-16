import { Injectable, signal } from '@angular/core';
import { errorMessage } from './errors';

export interface Toast {
  id: number;
  kind: 'ok' | 'error' | 'info';
  text: string;
}

/** Messages courts en bas de l'ecran. */
@Injectable({ providedIn: 'root' })
export class Notify {
  private seq = 0;
  readonly toasts = signal<Toast[]>([]);

  ok(text: string): void {
    this.push('ok', text, 3500);
  }

  info(text: string): void {
    this.push('info', text, 5000);
  }

  error(errOrText: unknown): void {
    this.push('error', typeof errOrText === 'string' ? errOrText : errorMessage(errOrText), 8000);
  }

  dismiss(id: number): void {
    this.toasts.update((list) => list.filter((t) => t.id !== id));
  }

  private push(kind: Toast['kind'], text: string, ms: number): void {
    const id = ++this.seq;
    this.toasts.update((list) => [...list.slice(-3), { id, kind, text }]);
    setTimeout(() => this.dismiss(id), ms);
  }
}
