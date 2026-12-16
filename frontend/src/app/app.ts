import { Component, inject } from '@angular/core';
import { RouterOutlet } from '@angular/router';
import { Theme } from './core/theme';

@Component({
  selector: 'app-root',
  imports: [RouterOutlet],
  template: '<router-outlet />',
})
export class App {
  // applique le thème (clair/sombre) dès le démarrage, écran de connexion compris
  private readonly theme = inject(Theme);
}
