import { Component, computed, input, output } from '@angular/core';

/** Pagination simple : "Précédent / Suivant" et compteur. */
@Component({
  selector: 'fg-pager',
  template: `
    @if (total() > size()) {
      <div class="pager">
        <button type="button" class="btn small" [disabled]="page() === 0" (click)="go.emit(page() - 1)">‹ Précédent</button>
        <span>Page {{ page() + 1 }} / {{ pages() }} · {{ total() }} lignes</span>
        <button type="button" class="btn small" [disabled]="page() + 1 >= pages()" (click)="go.emit(page() + 1)">Suivant ›</button>
      </div>
    } @else if (total() > 0) {
      <div class="pager muted">{{ total() }} ligne{{ total() > 1 ? 's' : '' }}</div>
    }
  `,
})
export class Pager {
  readonly page = input(0);
  readonly size = input(50);
  readonly total = input(0);
  readonly go = output<number>();
  readonly pages = computed(() => Math.max(1, Math.ceil(this.total() / this.size())));
}
