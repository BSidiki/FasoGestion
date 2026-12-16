import { Injectable, signal } from '@angular/core';

const KEY = 'fasogestion.theme';

/** Thème clair / sombre, gardé sur ce poste. Par défaut : celui du système. */
@Injectable({ providedIn: 'root' })
export class Theme {
  readonly dark = signal(initial());

  constructor() {
    apply(this.dark());
  }

  toggle(): void {
    const d = !this.dark();
    this.dark.set(d);
    localStorage.setItem(KEY, d ? 'dark' : 'light');
    apply(d);
  }
}

function initial(): boolean {
  const saved = localStorage.getItem(KEY);
  if (saved) return saved === 'dark';
  return typeof matchMedia === 'function' && matchMedia('(prefers-color-scheme: dark)').matches;
}

function apply(dark: boolean): void {
  document.documentElement.dataset['theme'] = dark ? 'dark' : 'light';
  document.querySelector('meta[name="theme-color"]')?.setAttribute('content', dark ? '#0b1410' : '#065f46');
}
